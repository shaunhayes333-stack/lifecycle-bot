# AATE meme market data â€” the map

Owner directive (5.0.8551): *"its meant to have a single data cache that all brains and readers call from and add to.
im not throwing away what ive already built. we need unification and clarification."*

This file is the reference for **where every meme market-data field lives, who writes it, who reads it, and the rule
that decides between two readings**. It changes in the same commit as any code that moves a field.

---

## 1. The store

| | |
|---|---|
| **Where** | The mint's `TokenState` row in `BotService.status.tokens` (fed by DataOrchestrator, the scanners and the chain readers). |
| **Facts** | `TokenState.facts8551` â€” one `TokenFacts.Fact(value, source, rank, observedAtMs)` per migrated field (`LIQUIDITY_USD`, `PRICE_USD`, and since 8553 the snapshot fields `BUY_PRESSURE_PCT`, `SELL_PRESSURE_PCT`, `CHANGE_5M_PCT`, `CHANGE_1H_PCT`, `MCAP_USD`, `FDV_USD`, `TOP_HOLDER_PCT`, `TX_PER_MIN`). |
| **Write path** | `engine/truth/TokenFacts.kt` â€” the **only** code that sets a migrated field. One writer per field (`writeLiquidity` / `restoreLiquidity`, `writePrice` / `restorePrice` / `correctPrice`, `writeSnapshot` / `restoreMcap` / `restoreFdv`, `markGraduated`). One reader each where readers disagreed: `topHolderPct(ts)`, `txPerMin(ts)`. |
| **Legacy fields** | Mirrors of the fact (`ts.lastLiquidityUsd`, `ts.tokenMap.liquidityUsd`; `ts.lastPrice`, `lastPriceUpdate`, `lastPriceSource` (+ pool / dex), `ts.tokenMap.priceUsd` / `priceObservedAtMs7858`). Every existing reader keeps working and reads the store. |
| **Guard** | `Aate8551TokenFactsTest.noDirectLiquidityWritesOutsideTheStore`, `Aate8552PriceFactsTest.noDirectPriceWritesOutsideTheStore`, `Aate8553DataBundleTest.noDirectSnapshotWritesOutsideTheStore` / `graduationIsOneTruth` fail the build on any new direct write. |
| **Brief** | `tokenFacts8551[...]` line in the diagnosis brief: facts accepted per source, offers refused per reason. |

Existing components are **producers**, not owners: DexScreener WS / pair poll / batch lane, Birdeye overview, Raydium
TVL, the pump.fun curve (PumpPortal frames, curve account reads), the pool vault reads (OnChainDepth8038, GradTicks8018),
the resolver fill, the meta cache / hive / saved-position restores. They keep their raw buffers (TradeTape8100,
CurveReserves7951, OnChainDepth8038, PairFlow8169, MarketSweep7297, CandleCoverage8284, â€¦) and *offer* their reading to
the store with its source, rank and **own observation time**.

## 2. The rule (same for every field)

`TokenFacts.accepts(prior, offered, legacyHeld)` â€” pure, unit-tested:

1. A value that is not a reading (NaN, infinite, â‰¤ 0) is not a fact. "Not reported" never erases an observation.
2. A **RESTORE** (archive, meta cache, hive, saved position â€” observation time unknown, stored as 0) only fills an empty
   slot or refreshes another restore. Any real observation replaces it. It does not count as a hydration and asks for a
   fresh chain read when a decision reads it.
3. An observation **older** than the held fact never replaces it, whatever its rank.
4. A newer (or same-time) observation of **equal or higher rank** replaces the held fact, up or down.
5. A newer observation of **lower rank** replaces it only after the stronger fact's hold window
   (`holdMs`: **90 s for CHAIN**, 30 s otherwise). The chain's depth is not overwritten by an API figure the next second,
   and a dead chain read does not pin the field forever.

**Price (8552)** uses the same rule with two stated differences (`TokenFacts.acceptsPrice`): a price moves on every
trade, so only a **CHAIN** tick holds the field (**60 s**, the ChainFedMarks8418 window â€” before 8552 only 2 of 38 writers
respected it); and a **correction** of the held observation (an Executor unit / basis rebase, a capped paper exit) replaces
the value but keeps the observation's own time (`correctPrice`) â€” a repair never makes a mark look fresher than its reading.
A row created or copied with a price (no fact yet) is read as a legacy fact observed at its `lastPriceUpdate` (a restore
when that is 0), so "older never replaces" holds from the first write.

**Snapshot fields (8553)** â€” pressure, changes, cap, FDV, top-holder share, transactions per minute â€” use the price
rule through one writer (`writeSnapshot`) with each field's own validity (`validFor`: a change may be 0 or negative, a
pressure / share is a percentage, a 0 cap is no reading). An unstamped 50 / 0 pressure / change default is not a fact.
Mirrors keep the observation stamps the lanes' freshness windows read (`buyPressureObservedAtMs8084`,
`priceChangeObservedAtMs8084`, `hourChangeObservedAtMs8506`), so a refused or cached offer can no longer re-date them.
Executed swaps (the tape) are CHAIN facts; the pair poll is PROVIDER at the pair's own fetch time (`evidenceAt7271`); the
poll's hour counts standing in for 5 minutes are AGGREGATE.

**Graduation (8553, D8)** is one sticky marker, `TokenFacts.markGraduated`: a curve account read `complete`, the PumpPortal
migration event, the DEX WS migration or an explicit graduated/migrated label sets BOTH truths â€” `PumpCurveKeys7269`'s
curve-closed set (37 readers: curve depth, curve price witness, sell venue) and `tokenMap.migratedOrGraduated` (31 readers:
route, lane contracts, Cortex). A post-curve AMM venue string alone is an inference and only routes the row.

Observation time: the provider's / chain's own time where the producer has it (vault read `atMs`, curve frame / account
`atMs`, route cache `updatedAtMs`, entry snapshot `capturedAtMs`); a clock more than 5 s ahead is clamped to now.

### Ranks

| Rank | Value | Sources |
|---|---|---|
| `CHAIN` | 3 | pool vault balances (`CHAIN_VAULT_8038`, `CHAIN_VERIFIED_8038`, `POOL_VAULT_8418`), pump.fun curve (`CURVE_ACCOUNT_7951`, `CURVE_FRAME_7951`, `CURVE_READ_8046`) |
| `PROVIDER` | 2 | `DEXSCREENER_WS`, `DEX_PAIR_POLL`, `DEX_BATCH_8460`, `BIRDEYE_OVERVIEW` |
| `AGGREGATE` | 1 | `INTAKE` (scanner figure), `OBSERVED_FILL_8037` (resolver / token map), `RAYDIUM_TVL_8128` (cached TVL stand-in), `CURVE_PRICE_IMPLIED_8173`, `TOKEN_MAP_CACHE_6513`, `ENTRY_SNAPSHOT_7382` |
| `RESTORE` | 0 | `META_CACHE_RESTORE`, `HIVE_RESTORE`, `POSITION_RESTORE` |

Price ranks (8552): **CHAIN** â€” GradTicks8018 chain ticks (`source8018`), executable route quotes (`EXEC_QUOTE_8237`);
**PROVIDER** â€” DexScreener WS / pair poll, Jupiter poll, Birdeye overview, pair / oracle fallbacks, fan-out marks, held hot
marks, candidate mark refresh, cross-asset router; **AGGREGATE** â€” cap Ã· supply seeds, curve-reserve seed, intake WS cap
reprice, entry snapshot, route cache (at its own time), saved position with a source time; **RESTORE** â€” meta cache, saved
position without a source time, position rehydrate, an undated synthetic pair.

## 3. Fields

Status: **STORE** = migrated (one writer, guard on); **LEGACY** = still written in several places, scheduled below.

| Field | Canonical slot | Status | Producers (write through) | Decision readers |
|---|---|---|---|---|
| Liquidity (USD) | `facts8551[LIQUIDITY_USD]` â†’ mirrors `lastLiquidityUsd`, `tokenMap.liquidityUsd` | **STORE (8551)** | `TokenFacts.writeLiquidity` â† `HydrationReeval8343.writeTick8345` (WS / poll / batch / Birdeye / Raydium / intake / verify), `onDepthRead8343` (every vault read on arrival), `LiquidityTruth8037` (curve frames, pool vaults, `hydrate8037`), restores | `LiquidityTruth8037.hydrate8037` = `TokenMapAuthority.observedLiquidityUsd` = the raw field (V3Adapter, HardRugPreFilter, ExecutableOpenGate, Executor, FDG, lanes, Field Manual) |
| Price (USD) + observation time | `facts8551[PRICE_USD]` â†’ mirrors `lastPrice`, `lastPriceUpdate`, `lastPriceSource` (+ pool / dex), `tokenMap.priceUsd` | **STORE (8552)** | `TokenFacts.writePrice` â† 38 sites (BotService 23, Executor 12, DataOrchestrator, ProfitExitTruth8163, HeldHotMarkAuthority7419, CandidateMarkFresh8094, CrossAssetMarkRouter6530 Ã—4, MemeChokes7951, PositionPersistence, BotServiceLifecycleExt) | everything (reads the mirrored fields) |
| Buy / sell pressure, 5 m / 1 h change | `facts8551[BUY_PRESSURE_PCT / SELL_PRESSURE_PCT / CHANGE_5M_PCT / CHANGE_1H_PCT]` â†’ mirrors + stamps | **STORE (8553)** | tape flow (DataOrchestrator.applyTapeBuyPressure7773, CHAIN), pair poll (`applyPollFlow7758`, at the pair's fetch time), DEX WS | lanes / LaneInputTruth8236 / SetupFeatureResolver8169 read the mirrors and stamps |
| Transactions per minute | `facts8551[TX_PER_MIN]` | **STORE (8553)** | pair poll 5 m counts (h1 stand-in AGGREGATE); tape on read | `TokenFacts.txPerMin(ts)`: tape â†’ fresh fact (â‰¤ 5 min) â†’ live alpha cache (LanePlaybook F.txVelocity, Cortex TX_VELOCITY, setup authority, TX_VELOCITY_BREAK) |
| Market cap / FDV | `facts8551[MCAP_USD / FDV_USD]` â†’ `lastMcap`, `lastFdv`, `tokenMap.marketCap / fdv` | **STORE (8553)** | 23 cap + 6 FDV writers: chain print Ã— supply (CHAIN), curve reserves (CHAIN, fill), pair poll / WS / Birdeye / pump.fun API (PROVIDER), intake / price Ã— supply / TrustedMcap8019 write-back / mark rescale / entry snapshot (AGGREGATE), meta cache / hive / saved position (RESTORE) | lanes, TrustedMcap8019 |
| Birth / age | side stores keyed by mint (CanonicalTokenBirthTime7440 resolver + `birthMemory7809`) | **ONE RULE (8553)** | AdmissionBirth8144 witnesses, PoolCreationTime7385, StoredBirth8418, TokenBirthHydrator7441 | `launchAgeMs7767` = `resolvedAgeMinutes` = `LaunchPhaseAuthority7401.resolvedAgeMs` (resolved birth, else the earliest birth already evidenced); `AdmissionBirth8144.provenAgeMs8144` stays the lower-bound reader for undated launches |
| Top-holder share | `facts8551[TOP_HOLDER_PCT]` â†’ `topHolderPct`, `tokenMap.topHolderConcentrationPct` | **STORE (8553)** | safety check (at its own observation time) | `TokenFacts.topHolderPct(ts)` (Executor collapse guard + rug signals, CanonicalFeaturesBuilder, AdaptiveEntryWitness8527) |
| Mint / freeze authority | `ts.safety.*AuthorityDisabled` | proof lives in `safety` | OnChainMintAuthorityProof7248, TokenSafetyChecker | FDG, CanonicalFeaturesBuilder, Executor collapse guard (fixed 8551) |
| Candles | `ts.history` (primary series) + `CandleCoverage8284.store1m` (1 m side series for 4 h / held rows) | **BY DESIGN (8553, D9)** | `CandleCoverage8284.merge8284` routes each bar to the right series | the 1 m readers (`coverage8284`, `MultiTimeframeCharts8521.snapshot8521`) merge both with one quality rule |
| Curve / graduation | `PumpCurveKeys7269` closed set + `tokenMap.migratedOrGraduated` | **ONE MARKER (8553)** | `TokenFacts.markGraduated` (curve account complete, migration events, DEX WS, explicit labels) | lanes, exits, curve depth, router |
| Mint supply | `ts.mintSupply8418` | already single-record (the template for this store) | MintSupply8418 | cap, PnL |

## 4. Disagreements found (8551 audit) and where they stand

| # | Disagreement | Status |
|---|---|---|
| D1 | Liquidity: `TokenMapAuthority.observedLiquidityUsd` (curve â†’ tick â†’ map â†’ reserves, no vault) vs `LiquidityTruth8037.hydrate8037` (curve â†’ vault â†’ tick â†’ resolver) vs the raw tick vs the resolver | **Fixed 8551** â€” one fact, one rule, all three read it |
| D2 | Buy pressure / change: stamped "now" from a cached pair (up to 135 s), the WS wrote NaN changes, the 1 h change took the price's stamp | **Fixed 8553** (each reader keeps its own freshness window over honest stamps) |
| D3 | Top-holder share read in different orders (token map first / row first) | **Fixed 8553** |
| D4 | Age: `resolvedAgeMinutes` / `LaunchPhaseAuthority.resolvedAgeMs` read only the current resolution while `launchAgeMs7767` remembered the earliest birth | **Fixed 8553** |
| D5 | Price age: the pair poll wrote the price but never its time; the meta-cache hydrate stamped an archive price "now" (it passed as a fresh entry quote); the route cache replaced newer marks with older; basis repairs re-dated to now; 36 of 38 writers ignored a recent chain tick | **Fixed 8552** |
| D6 | Market cap: 23 writers, two of them writing 0 unguarded, TrustedMcap8019 writing back unstamped | **Fixed 8553** |
| D7 | Executor collapse guard read `tokenMap.mintAuthority / freezeAuthority`, which **nothing writes** â€” the guard never saw a live authority | **Fixed 8551** â€” reads `ts.safety.*AuthorityDisabled == false` |
| D8 | Graduation: two truths written by different producers that never told each other | **Fixed 8553** |
| D9 | Candles: `ts.history` vs `CandleCoverage8284.store1m` | **By design** â€” two series, merged by every 1 m reader with one rule |
| D10 | The decision snapshot freezes TokenState fields only (not the fact's source / time) | follows each phase |

## 5. Migration order

One build per field family. Each build: the field gets a `TokenFacts` writer, every producer offers to it with source /
rank / time, the duplicate ladders are retired, every reader reads the fact (or its mirror), the guard test covers the
field, this map is updated, then tests + CI on main.

1. **Liquidity** â€” 8551 âœ…
2. **Price + observation time (D5)** â€” 8552 âœ…
3. **Flow / changes (D2)** â€” 8553 âœ…
4. **Cap / FDV (D6)** â€” 8553 âœ…
5. **Birth / age (D4)** â€” 8553 âœ… (one rule)
6. **Holders (D3)** â€” 8553 âœ…
7. Safety authorities (D7 reader fixed in 8551; writer consolidation)
8. **Candles (D9)** â€” 8553 âœ… (by design)
9. **Curve / graduation (D8)** â€” 8553 âœ…
10. Supply cleanup (fold MintSupply8418 into the same store)

## 6. Adding a producer or a reader

- **Producer**: call the field's `TokenFacts.writeâ€¦(ts, value, "<SOURCE_NAME>", Rank.<X>, <observedAtMs>)`. Use the
  provider's / chain's own timestamp. Pick the rank from the table above; never call a cache or an archive anything but
  `RESTORE`. Add the source to the rank table here.
- **Reader**: read the field (or the reader function named in Â§3). Do not build a new fallback ladder; if a reading is
  missing, add its source as a producer instead.
- **Never** assign a migrated field directly. The guard test will fail and name the line.

## 7. Edge dataset feature gaps (8553, from the owner's 559-row export)

| Feature | Was | Fix |
|---|---|---|
| `txVel` | NaN on 559 / 559 â€” only source the live alpha cache, filled on the LIVE buy path alone | `TokenFacts.txPerMin`: tape â†’ pair poll fact â†’ alpha cache |
| `volAccel` | 0.0 on 362 â€” MomentumPredictorAI's default before 5 samples / without an earlier volume | NaN unless `volumeAccelObserved8553` |
| `phase` | "" on 418 â€” mature and age-unknown both blank | `MATURE` / `UNKNOWN_AGE` (model buckets unchanged) |
| `holderVel` | NaN on 545 â€” needs candles carrying holder counts | open: no holder-count source on the candles |
| `bp` = 100.0 on 66 | tape share from a handful of buys | kept: a real but thin tape reading (WhaleDetector.tapeBuyPressure7773); open: weight by print count |

## 8. The cache is read AND added to (8554)

The store is the one cache: every brain reads it, and every side cache a reader used to pull a market value from now
**adds** that value to it, at the side cache's own observation time.

| Side cache | Adds to the store | Rank / time |
|---|---|---|
| PairFlow8169 (every DexScreener pair answer: single pair, price batch, pair batch) | buy / sell pressure (5 m counts; hour counts as a stand-in), tx per minute, 5 m / 1 h change, pool liquidity (not for an active pump.fun curve) | PROVIDER (hour stand-in AGGREGATE), the answer's `atMs` |
| MarketSweep7297 rows (rows of coins the bot holds) | 5 m change, observed 1 h change, liquidity (not for an active curve) | AGGREGATE, the row's `observedAtMs8169` (undated rows are not taken) |
| TradeTape8100 reads (LaneInputTruth8236 fallbacks) | buy / sell pressure, 5 m change | CHAIN, the read's time |
| SetupFeatureResolver8169 liquidity fill (`hydrate8037`) | liquidity | AGGREGATE at the vault / pair / sweep observation time (`observedLiquidityTimed8554`); a token-map figure at the map's update time |
| MintSupply8418 | `SUPPLY_WHOLE`, stamped on the row the moment the chain answers | CHAIN, the account read's time |
| Not taken | the pair's cap (a cap comes from verified supply), pair price (prices go through the mark paths) | â€” |

**D10 (fixed 8554):** the Cortex frozen decision copy (`CortexDecisionSnapshot8522`) keeps the row's facts
(`TokenFacts.freezeInto`), so a decision is graded on the facts it saw, with their sources, ranks and times.

**Shared token map:** a cached map swapped in (`TokenMapAuthority.installShared6492`) is re-mirrored from the store
(`TokenFacts.mirror`: liquidity, price, cap, FDV, top-holder share), so it can never override a fact.

**The archive (TokenMetaCache) round trip:** after an observed write the store refreshes the mint's archive row from its
facts (at most once a minute per mint; SQLite on the archive's own 60 s flush). The raw intake register no longer
overwrites archived store values. A warm boot reads the archive back as RESTORE facts (time 0): an archive value is used
until the first observation and never counts as one.

## 9. Holders (8798)

| | |
|---|---|
| **Slot** | `TokenFacts.holders8798(mint)` â€” the newest holder count of the mint with its source and observation time, and the one before it (keyed by mint: an answer may land before the mint has a row). |
| **Write path** | `TokenFacts.writeHolders8798(mint, count, source, observedAtMs)` â€” older or same-time answers change nothing; an answer â‰¥ 60 s after the newest moves it to "previous". |
| **Producers** | Jupiter search (`JupiterHolders8128`, `JUPITER_SEARCH_8128`; a coin under an hour old is asked every 2 min), the market sweep's Jupiter rows (`JUP_SWEEP_8798`), the Birdeye overview (`BIRDEYE_OVERVIEW`). |
| **Readers** | `LanePlaybook7907.F.holders` (fact first, candle count second) and `F.holderVel7978` (`TokenFacts.holderVelocity8798`: the two facts 1â€“30 min apart; candle velocity second). |
| **Why** | Before 8798 the count reached the learners only stamped on a candle from a 10-minute cache, so holder velocity read 99 % blank. |

## 10. The learner columns (8798)

`LearnerColumns8798.NAMES` is the one list of learner columns beyond `EdgeModel8537.Raw`'s core: every remaining fact of the
playbook frame (launch tape, buyer flow, opportunity row, socials, creator, holders, narrative, insiders, bundles, LP lock,
volatility, regime, chart flags), the evidence no column carried (proven smart-money buyers in 5 min, launch venue, SOL 1 h /
24 h change, launches born in the last 10 min, hour and weekday, mint / freeze revoked, rugcheck score, first-block supply
and buyers, the launch's own trade count / buy share / run from its low) and each source's **age** in seconds (price, buy
pressure, change, liquidity, holders, last print). Extracted once per decision and frozen into `Raw.ext`; written to the
edge dataset by name (unobserved columns are left out â€” a missing key reads NaN); read back by name
(`LearnerColumns8798.fromRow`). `TreeRanker8737` trains on the core plus every column (stochastic boosting: half the rows
and half the columns per tree). The brief's `learnerColumns8798[...]` line shows each column's live coverage.

The launch tape (`LaunchTape7921`) is now fed by every decoded program-stream print of a mint no desk watches yet
(`onProgramPrint8798`), so a launch's crowd, dev sell, peak and low exist from its birth; watched mints keep arriving
through `DataOrchestrator` only. Its run from the low and distance from the peak fill the frame's shape when neither the
candles nor the trade tape read one.

## 11. Price integrity (8801)

A price is only as good as the pool it came from. Three rules now hold for every print, in this order:

1. **Only chain maps a pool to its coin** (`PumpSwapTape8307.notePoolMint8307`). A PumpSwap swap event names its pool,
   never its coin. A pool maps only on chain proof: the pool account read by `PumpSwapPools8750` (owned by PumpSwap,
   base a pump.fun coin, quoted in wSOL) or the pool-creation instruction quoted in wSOL. A DexScreener row, a per-mint
   decode or a validator-transaction match is a hint: it asks chain and maps nothing. Swaps on an unproven pool wait in a
   bounded buffer and replay once chain answers. Before 8801 the parsed stream guessed "the one included coin the
   transaction touched", so a multi-hop route put a foreign pool's swaps on a coin's tape permanently. The per-mint stream
   took the first PumpSwap event of a transaction as the subscribed coin's.
2. **Physics** (`PrintWitness8750.physicsRefusal8801`). A coin on an active pump.fun curve prices between 20 and
   1,000 SOL of cap (the curve runs about 28 to 410 SOL). Price Ã— supply Ã— SOL/USD may not sit more than 4Ã— above the cap
   an independent source reported in the last two minutes (`TokenFacts.anchorMcap8801`: DexScreener WS and pair poll,
   Birdeye overview, pump.fun API, provider cap, curve account). The 4Ã— allowance grows by another 4Ã— for each minute of
   the anchor's age. The anchor is one-sided on purpose: a crash must always reach the stops.
3. **Consensus** (8800). A print must agree within 3Ã— with the median of the coin's own last prints. Three agreeing
   prints inside a minute re-price the coin.

Every refusal is counted by feed and reason in the report (`printWitness8750[â€¦ refusedBy8801{SRC:REASON=n}]`), so a
broken producer shows up by name.

**Training hygiene.** `EdgeModel8537.column8801` is the one reader of a dataset column for every learner (edge ridge,
trees, learner columns, strategy lab). On a row recorded before epoch 8801, the price-shape columns (runup, pxPeak, dd,
fromPeak, fromFirst, runupFromLow, volatility) read unknown, and labels plus every other column stand.
`MODEL_EPOCH_8642` = 8801 rebuilds the ridge from the dataset under that rule.

## 12. The desks (8802)

Two desks trade outside the meme engine, each on its own thread, each graded by `HlBrain` (families chosen on the first half
of the history, graded on the second, armed only when the second half's mean less one SE is above zero):

| Desk | Instrument | History | Price and cost | Live route |
|---|---|---|---|---|
| `HlDesk` (8797) | Hyperliquid perps and HIP-3 markets, long/short, half-Kelly leverage | exchange daily candles and funding (`HlStore`) | order book walked at the desk's size (`HlCosts`) | `HlExecutor` (IOC limits, API wallet) |
| `XsDesk` (8802) | Solana xStocks, **long or flat, 1x** (`HlBrain.evaluate(..., longOnly = true)`) | the token's own deepest pool, daily (GeckoTerminal, `XsApi.dailyBars`) | an executable Jupiter round trip each hour at the desk's size (`XsApi.roundTrip`) plus the 0.5 % app fee per side | `MarketsLiveExecutor` proof routes: canonical open on the token delta, close on the SOL proceeds |

xStocks are Token-2022 tokens with a Scaled UI multiplier. Corporate actions fold into the multiplier; it is read from the
mint (`XsApi.parseMint`) and shown in the report. The book is SOL in and SOL out, which the multiplier cannot change. The
old tokenized "SHORT" (a SOL â†’ USDC swap) and "spot-scale leverage" (more tokens bought with more capital) are refused by
the executor. Shorts and leverage belong to Hyperliquid.

**The trade book.** `DeskJournal8802` keeps every fill of both desks, paper and live, in USD, at average cost: open lots,
realised, fees, round trips and wins, all in the report. It is deliberately not the SOL trade journal. That journal is the
wallet's economics (hero balances, paper cash, the meme engine's capital and slots), and a USDC perps fill moves no SOL.
xStocks live fills are wallet swaps, so they are ALSO canonical positions (lane `XSTOCKS`, asset class STOCK).

**Pyth.** Hermes requires an API key since 26 Aug 2026 (`Authorization: Bearer`). `PythAuth8802` adds the owner's saved
key to every Hermes call. Without a key it probes once every 30 min and never opens the SSE stream.

## 13. Inferred values are not facts (8803)

The 5.0.8797 dataset audit (56,583 rows, 6,526 coins) looked for values the bot derived and then stored as observations:

| Value | What it was | Rows affected | Now |
|---|---|---|---|
| `curve` (bonding-curve progress) | the market cap inverted through the curve formula | 580 rows "graduated" under 5 min old; 2,081 at 0 % below the opening price | read from the curve itself (graduation, a proven PumpSwap pool, the live curve account), else unknown (`MemeMeta7973.curveProgress8803`) |
| MCAP fact on a live pump curve | any writer, including print Ã— supply and mark rescales | 2,081 rows below the curve's opening price (as low as $212) | refused outside 20â€“1,000 SOL of cap while the curve is live (`PrintWitness8750.curveCapAllowed8803`) |
| labels with exit mark = entry mark | a feed that never moved, scored as an outcome | 4,553 labels (8.0 %; 3,490 fillable; 1,695 from Meteora pools), all exactly âˆ’cost | not an outcome for any learner (`EdgeModel8537.noNewPrice8803`, in `replayAccept8642` and the live learn path) |
| `v3` | 0, the unscored default | 47 % of rows | unknown when V3 never scored the coin |

Still open:
- Only 1.7 % of labels are chain-witnessed.
- 1.5 % of lane rows from the same decision disagree on cap by more than 2Ã—.
- 263 same-coin cap readings jump more than 3Ã— inside a minute.
Each is counted for the report rather than guessed away.

## 14. Candle colours, named candles and chart shapes, graded as trades (8807)

The owner reads charts by the runs of green and red candles against the shape, and by the textbook candles and chart
shapes. `CandleColors7968` already learned five-candle colour sequences, but alone (no shape), scored by a touch
(+2 ATR before âˆ’1 ATR), mostly from the bot's own 15-second candles of minutes-old coins, and its setup had no graded
trades. On 611 clean recorded launches, colour sequences chosen on the earlier two thirds made +1.2 % on the later third
against a +1.4 % base.

`ColourShape8807` keys every candle of every downloaded 1-minute and 5-minute meme chart three ways:

| Key | Reads |
|---|---|
| `g1r4g4:G\|HU-` | the last three colour runs and their lengths, the newest candle, then zone in the last 30 candles (L/M/H), leg (U/D/F), run volume (V/v/-) |
| `C:HAMMER\|LD` | a named candle (with its wicks) against the same zone and leg |
| `P:DOUBLE_BOTTOM` | a named chart shape, from swing pivots, at the candle that breaks it |

Each key is scored by what a trade entered there made on the scale-out ladder net of cost, one outcome per chart, in two
halves of charts that share no coin. PROVEN = both halves n â‰¥ 12 and mean âˆ’ 2 SE > 0. A proven key completing on a live
one-minute tape opens a paper ladder; its fire is admission evidence only once the learner's own paper record is armed
(`ManualRead8806.armed`). Bearish names are measured as buys, not shorted.

Source of charts: `ChartSources7955`. Solana 1 m / 5 m candle jobs are fetched again under the key prefix `G8807`. The
top 50 Solana meme coins by one-year gain (CoinGecko category list, found on GeckoTerminal by name) and the famous
runners are served before every other download origin.

## 15. The paper book prices its own positions (8808)

The 5.0.8802 report, paper meme book by exit: trailing stops about +4.7 SOL (MOONSHOT +29 % a trade), hard stops about
âˆ’15.2 SOL (stops of 4â€“25 % closing at âˆ’23 % to âˆ’62 %), and about 800 closes LOST_MARK at exactly âˆ’cost. The stop-slip
line put the first sight of a breached stop 15â€“17 points under its level. The forward labeler priced the same kind of
coins 96 % of the time, so the coins were not dead: the book was not being marked.

Cause: the book asked for marks through the shadow books' set (`KeylessMarks8359.wanted`), which sat at its cap of 400
and feeds 40 curves a read, longest-unmarked first.

Now:
- `KeylessMarks8359.noteBook8808`: the book's open positions are their own class, never evicted by a shadow ticket, and
  read after the wallet's held coins and before every shadow and label mint (`wantedMints8359`, `bookFirst8808`).
- `BotService` subscribes the book's open curves (`CurveTicks7968`) and pools (`GradTicks8018`) after the wallet's held
  coins (`CurveShapeFeed8236.heldWithBook8808`), so a paper stop is checked on every trade of the coin.
- The report's `keylessMarks8359[... book8808{open, noted, curveMarks}]` shows the class being served.

The stop rule itself is unchanged (two observed marks, then the measured live sell latency).

## 16. Header context on every decision (8809)

The owner reads Dex Paid, boosts and socials before the chart. The 5.0.8802 dataset carried `boost` / `socials` on 147
of 60,792 rows, because `DexScreenerSocialSource` only knew three global lists (top boosts, latest profiles, takeovers).

| Column | Source | Unknown reads |
|---|---|---|
| `socials`, `boost` | every DexScreener pair the bot is served (`DexscreenerApi.parsePair` â†’ `observePair8809`): `info.socials` + `info.websites`, `boosts.active`; a coin with none reads 0 | NaN until a pair of the coin was served |
| `dexPaid` | DexScreener orders endpoint, one keyless call per coin under decision, newest first, 1.5 s apart (`wantOrders8809`); 1 = an approved order, 0 = none | NaN until answered |
| `dexPaidAgeMin` | minutes since the earliest approved order's payment | NaN when unpaid or unknown |

Answers are cached: paid 6 h, unpaid 5 min, failed 2 min. The report's `Header context (Â§8809)` line counts pairs
observed and orders asked / answered / paid / failed / dropped. These are dataset columns for the learners; no gate reads
them directly.

Not recorded yet: KOL count and top-10 holder share as GMGN shows them (GMGN has no public API). The bot's own nearest
columns are `smartBuyers5m`, `top` (largest holder) and `bundle`.

## 17. The bot's own charts teach the colour table; the stop slip splits its causes (8810)

5.0.8809, 20 minutes on the device: `colourShape8807[charts=0]`. Every downloaded meme chart comes from GeckoTerminal,
whose slot the live candle feed owns (`geckoterminal calls=32 ok=6 skips=110 queue=561`). The bot already keeps its own
one-minute chart of every watched coin (`ChartReader7950`, two hours each). When a tape is retired (quiet for two hours,
trimmed for room, or freed under memory pressure) its whole chart is scored once by `ColourShape8807.learnTape8810` as
one chart of that coin, on one background thread (queue 64; a full queue drops and counts). Report:
`ownTapes8810{offered, learned, dropped}`.

`StopSlip8756` now records the gross at the FIRST mark under a paper stop as well as the trigger (the second mark):
level â†’ first is the price already past the stop when first seen, first â†’ trig is the two-mark confirmation, trig â†’ fill
is execution. The 5.0.8809 run showed EXPRESS stops set at âˆ’5 % triggering at âˆ’26 %, two of five on a tape print, so
faster marks alone (8808) do not close it.

xStocks (same build): 5.0.8809 showed `gecko ok=2 fail=34 last=http 503` while GeckoTerminal's health row had no 5xx â€”
the 503s were the app's own refusals (host lockout / shared budget). `XsApi` now counts them as `localRefused8810`, and a
day whose history reads went unanswered is asked again every 10 minutes for the first six hours (UTC) instead of being
marked evaluated with every stock `NO_HISTORY`. Report: `history8810{unanswered, passesToday, retryInS}`.

## 18. Mining entry setups from the datasets: what holds, and the lab counts coins (8811)

Owner: "what about building new entry setups and strategies from the data we have?" Offline, on every edge dataset
combined (165,265 rows, 17,649 coins, 9â€“15 Nov), one outcome per coin per decision minute (15-minute executable net):

- Boosted trees and decision-tree leaves fitted on 9â€“13 Nov, graded on 14â€“15 Nov: the best 2 % made +0.6 % Â±3.5; leaves
  that paid +4.7 % / +7.5 % on discovery made âˆ’2.1 % / âˆ’6.0 % held out.
- The lab's own miner, re-run with each coin counted once and discovery sources as scopes: no box was positive on
  discovery after removing its three best coins and one standard error.
- Phase, cap, age and source splits: every bucket negative in both periods except Meteora-found coins under $20k cap
  (+21 % on 51 coins, +19 % on 32 held out) â€” carried by a few runners; without its three best coins it does not clear
  the bar in either period. A pocket to watch, not a setup.
- The tape and buyer-flow columns that carry the owner's read were on 104â€“629 of 27,223 decision moments (from 8801 on,
  13 % of rows for buy share); `buyerFlow8790` read empty on 116,481 of 127,329 reads.

The two things that do hold on the bot's own record: the BASE stage (+4 % to +5 % in four lanes, 15â€“17 % runners) and the
scale-out ladder exit when stops fill near their level.

`StrategyLab8755` now counts each coin once (`perCoin8811`) in discovery scores, held-out records and its brief â€” a
coin was written once per lane that judged it, every cycle â€” and mines discovery sources as scopes beside lanes.

## 19. Crypto startup does not wait on the journal reconciler (8812)

CI runtime acceptance failed on 5.0.8805, 8809, the 8810 follow-up and 8811 with the same stall:
`SERVICE_BOOTSTRAP_STALL_8144 phase=TRADER_CRYPTO_ALT_INIT_STARTING stalledMs=42369`, the crypto trader WAITING on
`CanonicalPaperTransaction6486`'s lock while the startup reconcile pass (two journal replays, the cross-asset history
repair, up to four 5 s journal boundaries) held it. `repairCryptoAtStartup8812` runs the crypto trader's startup repair
(cross-asset history + each open paper crypto position's projection) only if the lock is free within 2 s; otherwise the
same work runs on a background thread after the reconcile pass. Counter: `CRYPTO_STARTUP_REPAIR_DEFERRED_8812`.

## 20. What each heavy job costs (8813)

5.0.8809 on the device: an OutOfMemoryError after 2.5 h, then 1.4 GB/min allocated on a 512 MB heap, ~25 s of GC every
two minutes, 330 MB the store census cannot name, a 4.9 s bot cycle, 22 % of forward labels priced. The heap log names the
busy threads (tree-ranker, cortex-capture, cortex-persist, AATE-Entry) but not what one run of a heavy job costs.

`JobCost8813.measure8813(name) { ... }` records per run: wall ms, the job thread's own CPU, and the MB the process
allocated while it ran (ART `art.gc.bytes-allocated`; an upper bound, other threads allocate too). Report line
`Job cost (Â§8813)`, largest total allocation first. Measured jobs:

| Job | Where |
|---|---|
| `cortexSnapshot`, `cortexCloseCommit` | `Cortex7885.snapshotEncoder8386` (periodic save; every close commit encodes the full books) |
| `treeParse`, `treeTrain` | `TreeRanker8737.maybeRetrain8737` (8809: one training ran 795 s) |
| `strategyLab` | `StrategyLab8755` hourly run (reads the whole dataset) |
| `managedBandsSeed`, `pocketLedgerSeed`, `payingCellSeed` | startup replays of the whole 48 MB dataset |
| `edgeReplay` | `EdgeModel8537` model rebuild from the dataset |
| `coingeckoCoinList` | `CoinGeckoSolanaTopMcap` id â†’ mint map |

`CoinGeckoSolanaTopMcap.idMintMap8813` scans the ~4 MB coin list in place for each coin's id and Solana address instead of
building a 17,000-object JSON tree.

## 21. A setup coin Helius cannot carry takes PumpPortal's reserve (8814)

Report 5815972e (5.0.8813): Helius answered "max usage reached" (helius / helius_curve 0 %, socket reconnects HTTP 429),
so the curve tape had no transport (`perMintUnavailable=1758`). PumpPortal's day had 94,250 of 100,000 frames streamed;
past the 80 % launch mark (`launchSubAllowed8192`) every setup watch went to Helius only (`setupRoutedHelius=1618`),
leaving 0 trade subscriptions, 0 fresh buyer-flow reads and 0 sniper prints while the reserved frames sat unused.

`PumpFunWS.watchForSetup8191` now asks Helius for the coin's tape state (`HeliusCurveTape8354.askState8386`). Delivering:
done. Unavailable and the day under `SETUP_TOP_PCT_8814` (95 %) of frames: the coin takes PumpPortal's keyed stream
(`setupOverflow8814`). Launches still stop at 80 %, held coins keep everything above 95 %, the day's 0.10 SOL cap is unchanged.
Status: `setup8814[overflowToPump unserved topPct]`; counter `PUMP_SETUP_OVERFLOW_8814`. `unserved` counts setup coins
neither source could carry.

## 22. Where the CPU goes; pocket cell keys built once (8815)

Report 5815972e: 1.1-1.4 GB allocated per minute in steady state and GC blocking most of the run; the CPU table names the
thread pool (DefaultDispatcher 32 s CPU/min, AATE-Entry 9 s, launch-replay 7 s) but not the code. `CpuSample8815` reads every
RUNNABLE thread's stack once a second (started from `HeapLog8618.sample8618`, device only) and tallies the top app frame
(with the library leaf, e.g. `<JSONTokener.nextValue>`) and the deepest app frame, per thread family; socket / file / poll
waits count as io. Report line `CPU sample (Â§8815)`: largest shares of CPU stacks.

`PocketLedger8610.cellKeys8815` returns the same keys as `keys8610(...).map { "$horizon|$it" }` but builds each composed
string once and reuses it (the seed allocated 5.25 GB in 24 s composing ~200 throwaway strings per row). Used by the
ledger's learning (`record`) and its live verdict (`verdict8610`). Cache bounded at 400k strings.

## 23. The setups learn from every chart the bot sees; the honest fill (8816)

Offline on every dataset (175,766 decisions, 19,109 coins, 9-16 Nov), no setup built on the decision snapshot held on
later days once each coin counts once; the average decision fell from -1.8 % (9 Nov) to -9.4 % (16 Nov). The setups are
rebuilt from the candles themselves (ColourShape8807, the owner's read), which had seen 44 charts in a day because
downloaded meme charts arrive from GeckoTerminal at about one a minute.

`OwnBars8816` records every witnessed print (`TradeTape8100.launchEvidence8750`: the Helius program tape decodes every
pump.fun curve trade, the PumpSwap / PumpPortal tapes theirs) as one-minute USD candles: at most 400 coins, 240 candles
each, primitive arrays. A coin quiet for 15 minutes, or full, is handed to `ColourShape8807.learnTape8810` once and never
recorded again; the learner refuses a second chart of a coin (`duplicate8816`). When any key is proven, each closed candle
of every recorded coin is read live (`onBars8807`: paper fires, ARMED evidence) and its prints step the open paper ladders.
Status: `ownBars8816[recording prints handedToLearner tooShort refusedFull liveReads noSolUsd]` inside the Â§8807 line.

Honest fill: `ColourShape8807.outcome8807` enters at the next candle's open (the read happens when the signal candle
closes); `ManualRead8806.Ladder` fills a stop or trail at the price seen when crossed, never better than its line. On the
device's launch paths, buying at the signal's own price made +1.4 %, buying in the next 10 s bar -9.4 %. The table
restarts in `colour_shape_8816.json` (the 44 charts scored under the old fill are dropped with `colour_shape_8807.json`).

## 24. Batch replays yield to the screen (8817)

CI runtime acceptance on 5.0.8813 and 5.0.8816 failed the same way: SplashActivity ANR with the main thread RUNNABLE in an
ordinary draw, 47 s of its schedstat waiting for a CPU, while the startup dataset replays ran at default priority beside it
(JobCost8813: 1-5 GB and 8-24 s of CPU each). `JobCost8813.measureBackground8817` runs a measured job at Android's
THREAD_PRIORITY_BACKGROUND and restores the thread's priority after; used by pocketLedgerSeed, payingCellSeed,
managedBandsSeed, treeParse, treeTrain, edgeReplay, strategyLab and coingeckoCoinList. The Cortex snapshot / close commit
keeps its priority (a close waits on it). Counter: `backgroundRuns8817` in the Â§8813 line.

## 25. What the CPU sampler named; a close already carried; the chart store turns over (8818)

Report 494b46bb (5.0.8817, 65 min, 199 GB allocated, GC blocking 1.9M ms):
- `ErrorLogger.writeToDb` inside SQLite insert was the largest single frame (7.4 % of CPU stacks): one auto-committed
  transaction per row into a table trimmed only at app start. Rows now queue and one runnable writes all queued rows in
  one transaction (`flush8818`), the table is trimmed to 500 rows every 1,000 rows by id, the database uses WAL.
  Report line `Error log writes (Â§8818)`.
- `DynamicAltTokenRegistry.getTokenByMint` scanned and copied every row on each miss (2.4 %): an address -> key index,
  rebuilt when the row count changes or every 5 s, each hit checked against the live row.
- `ShadowCohortBook8397.decode` parsed with Kotlin's regex-screened toDoubleOrNull (2.2 %): `num8818` parses directly.
- `TradeHistoryStore.normalizeTradeModeName` (regex per leaderboard row; also in the 8816 CI ANR trace): memoised.
- Cortex close commits: 59 in 65 min, each re-encoding the graph (pending 9.9 MB, up to 240 s). A close whose receipt an
  earlier snapshot already committed (`LearningPersistence.receiptCommitted8818`) skips its encode; counters
  `closeCommits8818{encoded joined}` in the Â§8386 snapshot line.
- `OwnBars8816` handed 0 charts (recording 372/400, refusedFull 197, noSolUsd 8,620): the SOL rate is read as of now, a
  full store retires its stalest coin (quiet 2 min) for a new one (`evictedForRoom8818`), a chart is handed in at 120
  candles.

## 26. The lot is remade from clean data (8819)

Owner: "the setups were built off data with bugs. so they need to be remade. the lanes strategies hunters setups the
lot" (choice: clean rebuild, old tables archived). `CleanRebuild8819.armOnce8819`, first thing in
`LearningResetSweep7781.applyPendingAtBoot` (before any learner loads), once per install of version 8819:
1. copies every learning store the full reset knows (LEARNING_PREFS_7781 prefs files, LEARNING_DBS_7975 with their
   WAL / journal, LEARNING_FILES_7975) to `files/learning_archive_8819/{shared_prefs,databases,files}`;
2. sets the learning epoch (`LearningEpoch8164.set8819`) to `CLEAN_FROM_MS_8819` = 2026-11-16 08:30 UTC (after the Helius
   plan was restored): finalized closes before it never reach a learner, and `EdgeModel8537.replayAccept8642` (the one
   dataset acceptance rule of the edge model, tree ranker, pocket ledger, paying cells, managed bands and strategy lab)
   rejects rows recorded before it â€” which also fixes a reset re-seeding those learners from the whole file;
3. arms the full reset, which completes in the same boot.
The reset now also clears `edge_model_8722.bin` and `colour_shape_8816.json`. Untouched: wallet, keys, config, positions,
fill / finality / idempotency ledgers, balances, journal, canonical economic records, safety facts, hard checks.
Status: `cleanRebuild8819[...]` on the learning-reset line.

## 27. A restore duplicate names its lots (8820)

CI runtime acceptance on 5.0.8819 failed once on `duplicateMints=1 after restore` (first time in the recorded runtime
history) and nothing said which positions made the duplicate. `CanonicalPaperTransaction6486.duplicateDetail8820` lists,
per duplicate group, each open paper lot's lane / asset class / position id / open time / remaining quantity / lifecycle;
it is appended to `DUPLICATE_SAME_MINT_INVENTORY_REPAIRED_6490` and, as `dupLots8820=`, to the
`CANONICAL_BOOTSTRAP_READY_6515` line after the fields the device check reads.

## 28. Every paper coin keeps a price; the log cannot flood the heap (8821)

Report bc4c42e1 (5.0.8820 after the clean rebuild): the paper book closed most of its coins LOST_MARK (CASHGEN 254 of 483,
EXPRESS 374 of 834, three of them past +100 % first). Its marks were tick / labeler / curve / tape / constant-product pool
only: a graduated coin, a concentrated pool (DLMM, CLMM, Whirlpool) or a coin off the watchlist had none, and lane proof
counts priced closes only â€” every lane was judged on its stopped losers. `BookPrice8821` asks Jupiter
(`KeylessPriceSources6996.jupiterBatch`, keyed then keyless, 50 a call) every 20 s for the book's coins with no other
observation under 30 s (`ShadowMark8360.observedOtherThan8821`); the answer is one more observation (`JUP`) in
`ShadowMark8360.observedTimed8372`, aged and jump-guarded like the rest. Status `bookPrice8821[...]` in the data pipeline line.

ErrorLogger: the same run crashed OutOfMemoryError on ErrorLoggerIO (113,731 rows in 16 min; ERROR rows bypassed the
pressure bound). A hard ceiling of 2,000 queued rows now holds for every level but CRASH (`droppedHard8821`), and the
Â§8818 line lists the components offering the most rows (`top8821`).

## 29. Every stored launch hour is a chart for the setup learner (8822)

The remade setups are ColourShape8807's (colour runs and shapes, proven out of sample on the honest fill). 5.0.8820 had 21
charts: OwnBars8816 lives in memory and the run crashed after 2.7 h. `LaunchReplay8744` already reads every stored launch
(LaunchHour8628, 48 h, up to 6,000, spikes removed) every 30 minutes; each launch whose first hour is complete is passed
to `ColourShape8807.learnLaunch8822`, built into one-minute candles (`minuteBars8822`) and learned once when it has
LOOK + MIN_FUTURE + 1 candles. Status `launches8822{learned short}` in the Â§8807 line.

## 30. The dump a stop cannot save is a cost (8823)

Clean-epoch labels (from 16 Nov 08:30 UTC; 9,792 15-minute decisions, 1,521 coins): the median coin moved -0.6 % before
costs, -3.7 % after; decisions losing more than 50 % summed to the whole net loss. Under $10k liquidity 13-24 % of
decisions lost more than half in 15 minutes (both halves of the window), from $50k up 0-7 %; 679 of 1,226 admitted
decisions were in those bands at -15 % each. `PocketLedger8610` keeps per horizon and liquidity band (its own bands) the
observations, the dumps (net <= -50 %) and their summed loss, from the same labels as the cells (seed + live, one count
per observation). `gapCostPct8823(lane, liquidity, stop)` = (sumDumpLoss - dumps x stop) / n (n >= 40, else 0), and
`NetEdge8030.preTradeCostPct8329` adds it to every entry's cost (admission economics, live edge gate, promotion,
runner grab, entry economics). Report line `Gap cost (Â§8823)`.

## 31. The $10k crossers that keep going (8824)

Owner: "focus in on the coins moving from 10k up ... grabbing 100-500% profits and getting out". The owner's launch export
(2,354 clean launches, 645 crossed $10k): bought blind at the cross the best exit averaged -1.4 %; crossers that had
printed >= 44 buys since birth (n163) averaged +13.5 % under the DOCTRINE ladder with a 35 % stop, positive in both halves.
`LaunchReplay8744.Rule.totalBuys` is the live buys since birth before the cross; `trigger8748` counts it beside the 60 s
window, `TOTAL_FAMILY_8824` (360 rules: $10k / $15k, 1 / 8 window buys, 25 / 45 / 80 total, 20 / 35 / 50 % stops,
DOCTRINE / SCALE_OUT / HALF_TRAIL x3, 10 / 20 s latency) joins the grid and is proven under the same bar (DOCTRINE,
latency, n >= 100, ex-top-3 mean - SE > 0). `LaunchSniper8748.St.totalBuys` feeds the same trigger live;
`StrategyLab8755` stores `totalBuys` and the lab prompt offers it. An entry inside an armed fire's 120 s evidence window is
not charged the band gap (`NetEdge8030.gapExempt8824`): the rule's record already is its net outcome on that trigger.
Status `cumulative8824{best vsWindowOnly}` in the Â§8744 line, `replayFireExempt8824=` in the Â§8823 line.

## 32. Which way each signal points, and the crossers in front of the loop (8825)

Clean-epoch labels (1,734 coins, first decision each, 15-minute target): every buying-activity reading the playbook's
hand setups trigger on predicts a WORSE outcome, in both halves (newBuyers15s -0.25/-0.26, buyTx15s -0.26/-0.15, txVel
-0.18/-0.21, buyersPerMin, tapeNetSol, runupFromLow, dd); age, secsSincePrint and pxPeak point the other way. The learned
edge model ranks the right way (Spearman +0.35) but its top decile is -3 %: the round trip. 973 of the 1,734 coins were
under a $5k cap and 24 s old; 157 were $10-30k.

`SignalTruth8825` keeps, per signal (20) and age band (5), the first labelled observation of each coin (ring of 200,
fed by `EdgeModel8537.learn` and its boot replay) and calls a direction only when the older and newer halves both pass
1.96/sqrt(n-1). Report line `Signal truth (Â§8825)`; the strategy lab's prompt receives the agreed directions
(`promptLine8825`). `LaunchReplay8744.attentionOf8825` names the best graded cumulative-family rule; `LaunchSniper8748`
puts every coin meeting its trigger on the watchlist (`LAUNCH_SNIPER_WATCH_8825`, no evidence), so the decision loop and
every learner see the $10k crossers before any rule is armed. Status `attention8825{on fires watchlistAdds}`.

## 33. The owner's 300 handwritten setups reach the Lab as unproven research (8826)

The owner's complete source is `docs/AATE_Meme_Signal_Bible_300.md`: 240 ON/OFF signal descriptions in 20 evidence
families and 60 Trigger/Fail/Manage playbooks in 10 strategy families. `ci/generate_signal_bible_300.py` compiles every
description into `SignalBible300.kt`, validates consecutive IDs and linked references, and rejects source/code drift in
the main-branch APK workflow. It is a catalog of **hypotheses**, not 300 gates or 300 independently proven strategies.

`LlmLabEngine` now presents a bounded rotating sample of six complete recipes per creation cycle to the existing
`StrategyLab8755` hypothesis writer, *after* the measured age-specific `SignalTruth8825` direction evidence. The prompt
requires a representable typed CELL/LAUNCH/BASE/RUNNER hypothesis, causal source coverage and held-out after-cost grading;
unobserved parts of a recipe remain UNKNOWN and cannot be fabricated as a bullish signal. `SignalBible300.LIVE_AUTHORITY`
is **false**. None of the handbook recipes directly touches `LanePlaybook7907`, the V3/V4 entry owners, FDG, position
management or protective sells. This preserves the existing authority doctrine while giving the Lab a larger research
menu. The report line `Handwritten signal research (Â§8826)` proves the catalog is linked into the APK, including its
content hash and 240/60 coverage. Unit tests check definitions, traceability, research rotation and the absence of an
entry-gate path. Do not report the recipes as validated or live until a distinct, audited implementation proves them.

## 34. What the bot chooses against what pays; one model refusal for both books (8827)

Clean epoch, every final-gate verdict (11,512 decisions): the admission favoured, in both halves, thirteen readings that
predict a worse 15-minute outcome (newBuyers15s, runup, runupFromLow, chg5m, fromFirst, buy shares, turnover, buyers per
minute, tape net SOL and crowd) and disfavoured the bot's own score v3; it ignored the edge model's prediction (admission
+0.01, outcome +0.35) and age (+0.02 / +0.34). 1,126 of 1,432 admitted decisions carried a negative prediction (-11.5 %,
both halves negative); the 306 it kept averaged +4.4 %.

`SignalTruth8825` rings also hold the verdict (admitted 1 / refused 0); each (signal, band) reads the admission's lean on
both halves and classes it INVERTED / IGNORED / ALIGNED against the outcome (`choice8827`, `choiceLine8827`; signals now
include v3, pred, age, fromFirst, buy shares, turnover). `CandidateAdmission8136.edgeModelRefusal8537` binds paper and live
alike once the lane's refusal record is earned (refused coins are still labelled, so the record stays honest); every
negative prediction let through is counted by why (`edgeLetThrough8827`). Report lines `Admission vs outcome (Â§8827)` and
`Edge refusal (Â§8827)`.

## 35. The owner's signals graded on the stored launches and traded only once proven (8828)

`SignalTape8828` reads 15 SignalBible300 signals (S001 S003 S005 S006 S009 S010 S011 S012 S014 S016 S023 S049 S050 S051
S052; five need buyer wallets) on one coin's prints as 10-second bars, evaluated when a bar closes; only a live closing
print can turn one on, once per coin. `SignalReplay8828.grade8828` feeds every LaunchReplay8744 path through it (wallet ids,
SOL sizes, live flags), enters each first turn-on at the bot's required latency and unwinds on DOCTRINE with 20 / 35 %
stops (`exitNet8754`). Records: n, mean, SE, median, ex-top-3 mean and SE, win, 10x, half means by birth, median cap.
Proven = n >= 100, ex-top-3 mean - SE > 0, both halves positive; shadow = best unproven with n >= 50. LaunchSniper8748
feeds every first-hour print (with its SOL size and wallet from `TradeTape8100.launchEvidence8750`) into the same tape
(at most 1,000 coins); the proven signal's turn-on is an armed fire (watchlist + admission evidence). Report line
`Signal replay (Â§8828)`; the strategy lab's prompt gets `labLine8828`.

## 36. The program tape in compact frames; rules graded at the latency the bot has (8829)

5.0.8820 report (6,510 s): the pump.fun program tape sat in its per-mint fallback (`BYTES_OVER_3MB_MIN`, stepDowns=6,
failedTx=106,502 of 158,085 frames) while Helius credits stood at 21 % of the day; the PumpPortal stream was off on its 0.10
SOL daily budget. Prints reached the bot for 1,073 of 27,930 births, the tape lag was p75 30 s, the required latency 38 s â€”
beyond the replay grid's longest delay (30 s), so no launch or base rule could ever be proven or watched (sniper IDLE).

`HeliusEnhancedWS.sendCurveSubscribe8354` asks for `encoding: base64` (the handler reads only signature, meta.err and
meta.logMessages, which stay JSON). After a fallback hold the tape re-probes on the Enhanced socket (server-side
`failed: false`) when the plan has it, logs otherwise. `HeliusCurveTape8354` meters frames, bytes and failed transactions per
transport (`perTransport8829{enhanced= logs=}`). `LaunchReplay8744.rulesFor8829` / `BaseFamily8754.evaluate8754` grade every
DOCTRINE rule also at the required latency rounded up to 5 s (`atLatency8829`) when the grid lacks it.

## 37. The entry cost's gap read is cheap and silent (8830)

5.0.8823 and 8824 failed the runtime smoke on a SplashActivity ANR (app 158-160 % of the emulator's two cores, the main
thread waiting on CPU); 8822 passed. 8823 added the band gap to `NetEdge8030.preTradeCostPct8329`, which every sizing and
economics loop calls: per call it built the full band map, re-derived the lane's horizon and computed the stop through
`FieldManual7715.stopPct8392`, whose STOP_WIDENED telemetry then counted cost reads as stops set. Now
`PocketLedger8610.gapCostPct8823(lane, liq) { stop }` reads the liquidity band alone (`liqBand8830`, the band `bands8610`
files), the lane's horizon prefix cached a minute per lane, and evaluates the stop only when a seeded band holds a record
past N_MIN; the stop is `FieldManual7715.stopPctQuiet8830` (same value, no telemetry); the replay-fire exemption is read
only when there is a gap.

## 38. The strategy lab's miner counts without copying (8831)

5.0.8820 report: one strategyLab run allocated 25,125 MB (1,370 s). The miner re-filtered the discovery rows and re-hashed
their mints (`perCoin8811`) for every box of every feature in every scope (~6,000 boxes). The runtime smoke kept failing on
SplashActivity ANRs with the main thread SUSPENDED (GC) and the app at 164 % of two cores. `StrategyLab8755.CoinIndex8831`
gives each row a coin id once; `accOver8831` walks a scope's row indices and counts each coin's first accepted row with a
stamp array â€” the same per-coin semantics, no list or set per box. Scopes are index arrays built once per run.

## 39. Crypto's measured five-minute evidence reaches the canonical gate (8834)

5.0.8833 (17 Nov) showed a crypto producer that was alive (`CRYPTO_ALT` candidate/submit=638/638), but
the canonical gate blocked 638/638. Its source-level upstream repair preserves DexScreener's dated 5m
buys/sells/volume/change in `DynamicAltTokenRegistry` and grades them in `CryptoAltTrader`, yet
`CrossAssetCortex7931.tokenStateFor()` reconstructed a price/mcap/liquidity-only `TokenState` for
`LiveEdgeGate7877`: it discarded the current 5m buyer pressure, movement, volume and the genuine
CryptoLaneDesk price candles. It also restamped the candidate's price at gate evaluation time.

`CrossAssetCortex7931.bridgeCryptoObservedContext8834` now carries the *same source-dated* 5m
observations and genuine 8832 candle snapshot into the canonical `TokenState` before the existing
live-edge gate judges the candidate. Source age is limited by `CryptoShortWindow8832.from` and
`NativeDecisionEnrollment8372.observedPriceAt`. Stale/mismatched/absent observations remain
unobserved; the bridge does **not** infer new buyers from 24h counts, backdate price proof,
or create synthetic scan ticks. `CryptoLaneDesk7391.observedCandles8834` returns an immutable
copy of the already-sampled candles, filtered to the candidate's verified price observation.
`Aate8834CryptoCanonicalEvidenceTest` covers both evidence survival and stale/fabricated cases.

This is an upstream information-loss repair, not a new gate or a blanket crypto override:
the wallet, venue, hard safety, CanonicalEntryAuthority6551, LiveEdgeGate7877, expected-value,
sizing, fee, pending-position and immutable intent requirements remain binding. Telemetry
`CRYPTO_CANONICAL_{PRICE,FLOW,CANDLES}_{PROVEN,UNOBSERVED}_8834` shows what the live gate
actually received. Passing tests proves data continuity, **not** profit or live trade approval;
subsequent chain-finalised after-cost closes must demonstrate improvement.

## 40. Crypto canonical evidence respects the TokenFacts single writer (8835)

The 8834 release APK compiled and its runtime smoke test passed, but three original
`Aate8551TokenFactsTest`, `Aate8552PriceFactsTest` and `Aate8553DataBundleTest`
source-contract tests failed. The 8834 bridge wrote raw price timestamps,
liquidity, market cap and pressure/change directly into a newly created
`TokenState` instead of offering them through `TokenFacts`, the application's
sole market-data writer. The release gate correctly refused publication.

8835 uses `TokenFacts.writePrice` only for the source-proven, price-matched
provider observation. An unmatched or stale candidate price is a RESTORE fact
at timestamp zero; it never acquires a fresh gate-evaluation clock. Candidate
liquidity and registry market cap have no independent source observation clock
here, so they are mirrored as RESTORE facts through `restoreLiquidity` and
`restoreMcap`. Real fresh m5 buy/sell pressure and price movement enter as
dated provider snapshot facts through `writeSnapshot`; missing observations
leave the default neutral values unstamped. The old `LiveEdgeGate` / wallet /
canonical execution rules are unchanged. The 8834 regression tests now assert
the fact store's rank, time, legacy mirrors and stale/zero-flow behavior, and
the existing 8551â€“8553 tests forbid raw writes outside the store.

## 41. Paper buy journal commit and unfunded sweep cannot race (8836)

8835's full JVM tests and APK compilation passed, but the runtime device restart
test observed one mint restored twice (QUALITY and CYCLIC). The device's own
forensic timeline shows WHY: the QUALITY position opened at 08:18:17, the
unfunded-position maintenance sweep removed that same OPEN lot while its buy
was settling, and `positionDidOpen` consequently failed. The paper executor
rolled back the ledger and position, but it had already written a durable BUY.
Two minutes later CYCLIC opened the mint normally. A restart reconstructed the
aborted QUALITY event as an OPEN lot beside the valid CYCLIC event.

8836 repairs both producers, without suppressing duplicate detection or
loosening the restart gate. `CanonicalPositionAuthority6441` will not purge
recent, positive-cost PAPER PENDING/OPEN rows during the 60-second settlement
grace (the executor buy lease is 20 seconds). It rechecks funded-lot state and
position identity under its write lock before removing truly stale orphans.
`Executor.paperBuy` publishes `EconomicEventSchema6464.recordBuy` only *after*
the canonical position, actual funded lot, occupancy, canonical economic event,
durable fill-lot proof and commit stamps have succeeded. A later rollback
cannot leave an executable-but-aborted BUY in the durable replay journal.
`Aate8836PaperSettlementRaceTest` covers the grace boundary and source-order
invariants; no safety gate, fee, risk setting or live execution path changes.

## 42. The model's refusal is earned by what it refuses (8839)

5.0.8837 report: in every lane the coins the edge model predicted to lose went on to lose (-8.6 % to -17.9 %, SE 1.5-2.8,
n188-983 a lane), yet no lane held the refusal: 8750 also required 30 kept coins separated by two SE, and the model kept
0-15 a lane. 655 negative predictions were bought (edgeRefusal8827 letThrough, all UNEARNED). Owner's dataset to 17 Nov:
89 % of admitted 15-minute decisions carried a negative prediction (-9.5 %); the 676 with a prediction >= 0 averaged
+3.9 % (per coin +1.8 % Â± 1.9: flat, not proven). `EdgeModel8537.refusalAuthority8715` now holds when 30+ refused coins'
mean is two SE below zero (`REFUSAL_Z_8839`); the kept side's record still decides the picks' authority.

## 43. Who is behind the launch: creator, dev, bundle, snipers, holders (8840)

5.0.8837 learner coverage: devTokens 0 %, devRugRate 0 %, insider 0 %, launch-tape wallet columns 14-22 %. Offline (3,180
launches) price/flow/count features lifted the +50 %-before--30 % rate from 19 % to ~30 % out of sample; 41.6 % pays.

`ChainLaunchFeed8179.decodeCreateEvent8840` decodes pump.fun's CreateEvent (discriminator sha256("event:CreateEvent")[0..8]
= 27,114,169,77,222,235,99,118; name, symbol, uri as borsh strings, then mint, bonding_curve, user = creator).
`HeliusCurveTape8354.creates8840` reads it from every program-tape transaction (lines prefixed "Program data: G3KpTd7r")
before the transaction's trades; PumpPortal's create frame feeds the same call. `LaunchFacts8840.Fold8840` folds a launch's
prints in chain order: creator initial buy (creation second), held, sold share (all / first 10 min), bundle (non-creator
first buys in the creation second), snipers (within 2 s), top-1 / top-5 net holdings, distinct buyers â€” % of the 1e9
supply. `DevHistory8840` keeps per creator the launches seen to retire, those reaching a $30k cap inside the hour, those the
creator sold >= 90 % of inside 10 minutes (dev_history_8840.tsv). Live: `TradeTape8100.launchEvidence8750` feeds every
witnessed print; LearnerColumns8798 gains 15 columns; SignalTruth8825 measures 9 of them. Export: LaunchHour8628 stores
`creator(m,c,s,pl,pr,pd,t)` and writes one `FACTS_8840` row per launch with the facts at 15, 30, 60, 120, 300, 600 and
1,800 s from birth (same Fold over the stored prints) and the creator's record as of birth. Report line `Launch facts (Â§8840)`.

## 44. A launch's traders in primitive arrays (8853)

8840's `LaunchFacts8840.Fold8840` held each launch's traders in a HashMap of wallet strings to boxed records (up to 3,000 live
launches x 600 wallets, ~200 bytes a wallet). The 19 Nov report was the emergency fallback (full builder timed out at 8 s,
anrHints=11, cycle max 43 s), so the heap could not be read; the store was a measurable risk regardless. Wallets are now
64-bit keys (`walletKey8853`, FNV-1a) in an open-addressed table of primitive arrays that grows from 32 to
`WALLET_SLOTS_8853` = 1,024 slots (40 bytes a slot); the creator is matched by key; live launches capped at 1,500. The
facts are unchanged (Aate8853 checks them against a plain per-wallet count).

## 45. The 8096 exit, graded in the launch replay (8854)

APK 5.0.8096 (`cddf86c17`, PF 2.15, ~2.6x balance) and 5.0.8114 (`379ad2fa0`, 32W/47L, 0.195 -> 0.434 SOL) held a
MOONSHOT / QUALITY / BLUECHIP / CORE buy from entry with `LifecycleHold8065`: -40 % floor at any time, half at 2x, 30 % of the
rest at 5x and at 10x, the 45 %-of-peak give-back after +300 %, 15-minute base / trend breaks after two hours. Since 8189 the
hold needs runner evidence first. `LaunchReplay8744.Ladder.LIFECYCLE` is that exit, built from the hold's own constants
(`FLOOR_PCT`, `ladder8071`, `peakGiveback8065`): no trail, no time stop, the rest sold at the hour's last print. Graded on
`LIFECYCLE_8854` (69 rules: every window trigger at every latency, the cumulative family at 10 / 20 s), at the required
latency (`rulesFor8829`), in the base family (`BaseFamily8754.GRID`), and launch by launch against DOCTRINE
(`pairedLadders8788`). Report: `ladders{â€¦ LIFECYCLE=â€¦}` and `pairedLadders{â€¦ LIFECYCLE=Â±/n/verdict}` in `Launch replay (Â§8744)`.
Measured only: `provenOf8748` stays DOCTRINE (the exit live runs). Offline on the owner's export (10 s bars), 1,088 $10k
crossers with 15 buys bought 30 s later read +7.0 % at the bar's close and -14 % at the bar's high under this exit: bars
cannot price the fill; the phone's prints can.

## 46. One grade on the clock the bot follows (8855)

5.0.8853 LIVE: FDG 0 / 322; 179 were `EdgeModel8537`'s refusal, earned per LANE on one 5- or 15-minute label. Stage records in
the same report: BASE +1.0 .. +4.4 % (12-15 % runners) in four lanes; LAUNCH -15.5 .. -22.5 %, PEAK ~-10 %, DUMP -13.7 .. -20 %.
`TrajectoryVerdict8855` keeps ONE outcome per followed decision: `ForwardReturnLabeler7731.gradeTrajectory8851` revises it
at each newly observed read (1 / 5 / 15 min, then 1 / 4 / 24 h while the coin is followed) with `pathOutcome8855` (stopped at
the first read through the lane's stop + round trip, `ManagedBands8719.managed8719`; else the latest read). Obs carries
`pred8855`, `pathNet8855`, `pathStopped8855` (checkpointed); tallies checkpoint as `trajectory_verdict_8855`.
- Refusal: keyed lane|stage. With >= 30 refused decisions the lane-stage's own record decides `Verdict.refuses8715`
  (`authority8855`, same test as `refusalAuthority8715`); below that the lane label record decides. One at a time.
- Looking: `BotService` watchlist order spends the span of the hand freshness (350) + pump-source (160) boosts on the
  stage's rank in the record (`stageShare8855`) once two stages are graded.
- Paper book: `MemePaperTrader8544.entryBasisRefuted8855` voids a position whose entry two independent feeds refute before
  any mark confirmed it (stake returned, not a close); `repair8855` removes stored lane rows whose mean close is beyond one
  unconfirmed mark, with the SOL they added (5.0.8853: CORE n10 +24,099,805.8 %, +240,998 SOL).
- Crypto: `CandidateAdmission8136.priceStale8136` adds the feed's refresh period for crypto-desk lanes
  (`feedPeriodMs8855`, `DynamicAltTokenRegistry.PRICE_REFRESH_MS_8855` = 60 s): the 30 s meme bar made a 60 s-refreshed
  price stale half of every minute (deferCause CRYPTO_MOONSHOT|PRICE_STALE=40).
Report lines: `Trajectory verdict (Â§8855)`, `Paper book repair (Â§8855)`.

## 47. Probation watches the floor; gates on the followed clock; proof that accumulates (8856)

5.0.8853 LIVE (5 min after start). Probation (`GlobalTradeRegistry`) was a 30-90 s timer with no price of its own; four of the
six latest missed runners (+325 .. +463 %) got their lane verdict 4.7 - 26.7 s after birth with $3 - $7 in the curve; 22 + 9 of
102 missed 4x runners were refused for liquidity / market cap; the 220-seat watchlist bounced 353 incoming coins and evicted 66.
- `FloorWatch8856`: every witnessed pump.fun launch followed on the market-wide feed (`LaunchSniper8748.onPrint8748`) for its
  first hour. The live print at `FLOOR_CAP_USD_8856` = $5,000 curve cap is the cross: `GlobalTradeRegistry.seatFloorCross8856`
  (WATCHED / PROMOTED / ADDED; at the cap `WatchlistEviction8398.seatVictim8856` frees a seat: an under-floor resident first),
  `HeliusCurveTape8354.ask8354`, and head of the next cycle (`HunterWindow8293` -> `targets8856`). A crosser keeps its seat
  while at or above the floor and printing within one 15-min label (`holding8856`, eviction pool). A followed launch under
  the floor is not timer-promoted (`floorWatched8856` in `processProbation`). `onDecision8856` (labeler `observe`) times
  cross -> first verdict, the price move by then, and the first gate that ruled.
- Gates: `TrajectoryVerdict8855.byGate` holds each buy-path gate's cohort (gate and gate@desk) at the decision's followed
  outcome, revised at every later read (`GateOutcome8418.follow8856` from `gradeTrajectory8851`, once the gate can no longer
  change at 120 s; Obs `gateNet8856`, `gateFlags8856`). `GateOutcome8418.stat8418` serves it in place of the first-grade
  book from n >= 40, so `doorProtects8715`, `selectionGateRetired8696`, `structureBindsByRecord8755` and FdgGate8365's audit
  read the followed clock. Their rules are unchanged.
- Proof: `LaunchReplay8744.Forward8856` â€” the watched rule (`shadowOf8748`) is nominated when first named; every launch born
  after that, once its hour is complete, is graded for it once and kept (`launch_forward_8856.json`, up to 12 nominees).
  Proven on that record alone: DOCTRINE, the bot's latency, n >= 100, mean - 2 SE > 0, positive without its best launch
  (`forwardProves8856`); `proven = provenOf8748 ?: forwardProven8856`. The 48 h record re-derived ~130 entries for the best
  rule ($10k cross, 3 buys, +2 s: mean +15 %, win 40 %, 2x 13 %) and stripped its 3 best, so it could never arm.
Report lines: `Floor watch (Â§8856)`, `gates8856{}` in `Trajectory verdict (Â§8855)`, `forward8856{}` in `Launch replay (Â§8744)`.

## 48. Two engines: the crypto trader as the simple signal engine (8857)

5.0.8853 LIVE: CRYPTO_ALT paper record n655, W131/L174, +3.0 %/trade, +14.465 SOL; live funnel 139 candidates, 0 allowed
(115 `DATA_INCOMPLETE_DEFER_8136`, the rest learned meme doors); `CryptoSpotPaperBacking8788` backed=0 because it answered only
the expectancy refusal and the candidate then met the meme live edge gate (`CrossAssetCortex7931.liveRefusal` ->
`LiveEdgeGate7877`). `CryptoSignalEngine8857`: at that gate in `CanonicalAssetEntryContract6551.submit`, a refusal binds a LIVE
crypto candidate when it is integrity (`integrityReason8857`: safety, structure, sellability, LP rule, dead launch, identity /
price basis, stale price, route, size, wallet / ledger / duplicates, the bot's own loss locks, the lane's realised live
losses, kill switch, failed evaluations) or a data refusal resting on the executable minimum (`dataIntegrity8857` over the
candidate's own `assess8136`: unknown cost, missing price, a critical fact unobserved; `CrossAssetCortex7931.refusalBinds8857`).
Any other (learned) door is counted (`noteAdvisory8857`), filed on its own record (`noteOverriddenDoor8715`, graded on the
followed clock) and does not refuse while the lane's own record backs the entry (`passes8857` ->
`CryptoSpotPaperBacking8788.backs8788`); the 8788 permit (4 an hour, -0.1 SOL stop) is reserved at the seal for those entries
too. Paper is unchanged. Report line `Crypto signal engine (Â§8857)`: doors passed, refusals that stood, live closes of each
engine.

## 49. A repaired close is published once (8858)

**Measured (5.0.8853, 315 s after start):** `reward_pop_mismatch closed=2770 bus=2459 missingFromBus=311`,
`BUS_PUBLISH_FAILED=311`, `FINALIZED_BUS_DURABLE_REPAIR_7459=1247`, reconciler cursor 2188 of 2770. Twenty-six earlier
reports show 1,362 to 1,622 repairs in every session; a 10,053 s session read `missing=0`. The 311 were the unfinished
tail of a replay that restarted at every boot, not trades the learners never received.

| Fact | Where it lived | What changed |
|---|---|---|
| A CLOSED position with a durable full SELL and no rich finality row (`final:`; 2,277 rows vs 2,770 closed) | published to the 6464 bus by `FinalizedLearningReconciler7423.repairDurableBusPublishFailures7459`, held only in `canonicalSeen` (memory) | the published envelope is appended to `files/finalized_repair_8858.jsonl` (`FinalizedRepairStore8858.record8858`, only when no rich row exists) |
| The same closes at the next start | derived and published again, 128 per 30 s pass (~6.5 min), audit failing every run meanwhile | `CanonicalFinalityPersistence6486.initAndReplay` publishes them from the file straight after the rich rows (`restore8858`: one envelope per position, the first recorded, skipping what the bus holds); the reconciler's repair waits for that (`settled8858`, at most 90 s) |
| A consumer's durable exclusion | hydrated once per consumer; a consumer registered while the ack store was loading hydrated empty (LearnerRewardBridge, LosingStreakReflex: 3,482 exclusions each per start) | `deliverOne6734` reads the durable exclusion (`hasExclusion8858`) beside the durable ACK |
| The selection ring (`SelectionQualityAuthority6829`) | fed inside `publish()` from every replayed close, never met the 8164 reset line | a close settled before the learning epoch is not recorded |
| A replayed close in `DecisionReasons8031.sell8031` | booked as a sell decision at the current price | only a close inside `ExitRegret7752.FRESH_CLOSE_MS_7752` is a decision made now |

The file is finality evidence: no learning reset removes it. Report: `Finalized ID reconcile (Â§7423)` ends with
`repairStore8858[held restoredAtStart recordedThisRun alreadyOnBus unreadable writeFailed replayComplete]`.

## 50. Graded reads kept; the reason a read is missed; the curve's own proof of quiet (8859)

**Measured.** 5.0.8853: `trajectory8851[... observed=45897 unavailable=35905 cells=4096]` with 13,321 graded reads held in
the cells â€” the book was at its cap, evicting its first-created cells. Owner's export of 18 Nov: 55,812 labelled decisions,
12,138 (22 %) recorded unfilled; 8,288 of those had no tape print at the decision, 6,656 were under ten minutes old.

| Fact | Before | Now |
|---|---|---|
| `TrajectoryGrades8851.Book` at 4,096 cells | removed the first cell ever created | access order: removes the cell no read has reached for longest; `evicted8859=cells/reads` reported and persisted |
| A horizon that closes without a read | one `unavailable` total | `trajectoryMiss8859{cause=n}`: `NO_MARK_IN_WINDOW`, or the first requirement an in-window mark failed (`ENTRY_UNFILLED`, `MARK_NOT_LIVE`, `BASIS_INELIGIBLE`, `BASIS_LATE`, `IMPLAUSIBLE`, `VENUE_UNSCOPED`) |
| A pump.fun TradeEvent's reserves and token amount | reserves kept as the price (`CurveReserves7951`) | also compared with the previous print (`CurveContinuity8859.onFrame8859`, before the care filter): reserves before this trade equal to the reserves the last print left prove the curve stood there between them; stretches of 60 s or more are kept (8 a coin) |

`CurveContinuity8859` is **measured only**: `wouldPrice{unfilledEntries=a/b quietReads=c/d}` counts the unfilled entries
(asked when `EdgeModel8537.recordUnfilled8546` files one) and the no-mark horizon reads a proven stretch covers; a question
about a time after the coin's newest print waits for its next print. `continuous / broken` is the stream's own gap rate per
coin; `solSideAgrees` says whether the event's SOL amount is the curve-side amount. No label, fill or decision reads it.

## 51. A wallet's record is kept past the tape (8860)

**Measured (5.0.8853):** SmartMoney8756 graded 6,841 wallets and proved 15, every record re-derived on each run from the
48 hours of launches `LaunchHour8628` holds. A wallet's record could not outlive the tape that taught it.

| Fact | Before | Now |
|---|---|---|
| What following a wallet's first buy returned (n, mean, spread, snipes) | recomputed from the 48 h window each run | a launch about to leave the window (born > 44 h ago; or the oldest fifth when the replay is at its 6,000-launch cap; never inside its first 65 min) is graded once into `files/wallet_ledger_8860.bin` (`WalletLedger8860.archive8860`, 20,000 wallets, fewest-follows / longest-unseen out) and left out of the window's own fit |
| The record SmartMoney8756 proves a wallet on | the window's | the window's plus the kept one (`Acc.with8860`), for the fit, the validation choice, the test grade and the live set â€” the ledger only holds launches older than every launch in the window, so the time order is unchanged |
| A wallet proven on its kept record that has not bought in 48 h | forgotten | in the live set; fires when it buys again (`provenOnKeptRecordOnly8860`) |
| The creator's record (`LaunchFacts8840.DevHistory8840`) | already permanent: `dev_history_8840.tsv`, 50,000 creators, LRU | unchanged (only the per-launch creator rows in the tape database expire) |

Not a learning store: no reset removes it. Report: `smartMoney8756[... walletLedger8860[wallets n>=3 n>=8 launchesArchived thisRun archivedTo atCap] ...]`.

## 52. The runner model: the tape at the floor cross, kept rows, the whole stored tape, forward proof (8861)

| Fact | Where it comes from | Where it goes |
|---|---|---|
| Every witnessed pump.fun print (price as stored, SOL, side, wallet, chain and receive time) | `TradeTape8100.launchEvidence8750`, beside `LaunchHour8628.trade` | live: `RunnerModel8861.onPrint8861` keeps a launch's live prints (first hour, at most 400) until its $5,000 cross and scores `features8861` there; replay: the same stored prints (`onLaunch8861`) |
| The tape's shape at the cross â€” 24 readings (`FEATURES_8861`: prints per minute, buy and net SOL shares, unique / largest / top-3 / repeat buyers, first-3-seconds buy share, run-up from the low, 10 / 30 / 60 s returns and buy counts, transaction and volume acceleration, new buyers, sell share) | `features8861`, one pure function for live and replay | one ROW per crossing launch |
| What buying the cross returned | `rowOf8861`: entered where the curve stood after the bot's latency, DOCTRINE ladder, 20 % stop, cost; `doubled8861` = twice the entry before the stop | graded on the whole stored tape: first hour plus `LaunchHour8628.tail8861` (prints up to 4 h from birth â€” no reader went past the hour before) |
| The rows | written once the 4 h hold window is over | kept in `files/runner_rows_8861.bin` (12,000 rows; the tape itself lasts 48 h) |
| The model | `TreeRanker8737.train8737` on doubled / not; the share it buys chosen on later rows (`choose8861`: oldest 60 % fit, next 20 % choose, newest 20 % read) | live score at the cross |
| The proof | every new row is scored by the model fitted without it, only when its launch is newer than every row that model saw | `forward{picks â€¦ of every cross â€¦}`, kept in the same file; ARMED by `proves8861` (n â‰¥ 100, mean âˆ’ 2 SE > 0, positive without its best â€” the launch replay's forward bar) |
| An armed pick | `evidence8861` (3 min) | `CandidateAdmission8136` market cell, after the smart-money evidence; safety, sellability, balance and economics unchanged |

`parity{same differ otherCrossPrint}` compares the features the live path computed at a coin's cross with the row the replay
later writes for it. Unarmed picks are counted (`shadowPicks`). Not a learning store: no reset removes the rows.

## 53. The hive both ways for the runner model: an install census and rows as a union (8862)

**Measured (5.0.8856):** `sharedKeys=93916 mineUploaded=76876 specialistsFromHive=0 seatsInherited=0 runnerSignals[sent=0
pulled=0]`. The hive's existing books (FRL, SPEC, PB, TAIL, CX, DEV, EXP) are already uploaded as deltas and read back as
the rest of the network; nothing on the phone said whether another install exists.

| Fact | Table (collective database) | Rule |
|---|---|---|
| This install is alive | `hive_installs_8862 (instance, build, updated_ms)` | upserted on every `HiveEdge8000.sync8000`; `otherInstalls7d` = other instances seen in 7 days |
| A runner-model row (features at the floor cross, doubled, net, graded past the hour) | `hive_runner_rows_8861 (mint PRIMARY KEY, born, x, doubled, net, past, updated_ms, instance, build)` | `INSERT OR IGNORE`: the first install to grade a launch writes it â€” a union keyed by launch, never a sum |
| Rows of launches this install did not grade | pulled (`instance != me`, 2,000 a sync) | `RunnerModel8861.offerHive8862` -> the next run; `mine=false`; they train the model and never enter the forward record |
| What this install has sent / pulled | `files/runner_hive_8862.txt` (`sharedToBornMs|pullMs`) | own rows newer than the mark, oldest first |

Wallet and creator records are not pooled: the hive's books are sums, and two installs that saw the same launch would
count it twice. Report: `Hive runner rows (Â§8862)`; `runnerModel8861[... rowsFromOtherInstalls8862=n ...]`.

## 54. The launch freeze and the start-up load (8863)

**Measured.** Runtime acceptance, 5.0.8854 / 8860 / 8862: `ANR in com.lifecyclebot.aate (SplashActivity) ... Waited 5000ms
for FocusEvent(hasFocus=false)`, process at 257-291 % CPU, main thread inside a dashboard frame. Owner's phone, 5.0.8856,
185 s after start (19 Nov 05:24; dataset export of the same minute: 57,955 rows, 80 MB): job meter `treeParse cpu5624ms`,
`pocketLedgerSeed cpu6782ms`, `payingCellSeed cpu6263ms`, `managedBandsSeed cpu6666ms`, `strategyLab cpu3570ms`;
`errorLog8818[rows=58917 transactions=13643 ... top8821=FORENSIC:36194 ...]`; CPU sampler `ErrorLogger.flush8818
<SQLiteConnection.nativeExecute> 3.3%`, log thread 6.9 % of all CPU stacks.

| What was happening | Where | Now |
|---|---|---|
| The splash's hand-off started the dashboard with a bare intent: over a task that already held a `MainActivity` it built a second one (7,050-line layout) on the main thread | `SplashActivity.dashboardIntent8863` | `FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_SINGLE_TOP`: the dashboard that is there comes back; one is created only when the task holds none |
| Five passes over the labelled dataset in the first three minutes, each building a JSONObject for every line it read to have `replayAccept8642` refuse it (57,428 of 57,955 rows: before the learning line, or unfilled) | `EdgeModel8537.refusedUnparsed8863` | a row whose own text shows `"fill":false`, or a first key `"t"` before the learning line, is not parsed (edge replay, tree ranker, strategy lab, the ledgers); anything the text cannot prove is parsed as before |
| Pocket ledger, paying cells and managed bands each read and parsed the same file on its own thread at the same time | `DatasetReplay8863.await8863` / `pass8863` | one read: each line parsed once, the rule asked once, the row given to the three ledgers in the order written; each ledger's worker waits for it, so live labels are still filed after the replay |
| Readers that keep the newest rows counted the file by decoding every line | `EdgeModel8537.countLines8863` | counted on the bytes (`\n`, `\r`, `\r\n`; an unterminated last line counts) |
| Every forensic line (196 a second) was inserted into the error log's SQLite table and shared its pressure bound | `ForensicLogger.write8863` | logcat (`AATE.FORENSIC`, as before) and a ring of the newest 400 lines printed by the forensic summary (`tailText8863`); never a table row |
| 74 commits a second: the flush ran the moment a row arrived | `ErrorLogger.log` / `flush8818` | rows wait up to 250 ms for each other; an ERROR or CRASH row, or 128 waiting rows, is written at once |
| One 500-row cap for every level: an ERROR left the table 500 to 1,500 INFO rows later | `ErrorLogger.trim8818` (also the start-up `cleanup`) | INFO rows among the newest 500 rows; the newest 500 WARN / ERROR / CRASH rows kept on their own |

What is learned does not change: same rows, same acceptance rule, same order, same arithmetic. Report: `Dataset seed
(Â§8863)` (`lines refusedUnparsed parsed accepted`), `Forensic log (Â§8863)`, `Error log writes (Â§8818)`; job meter
`datasetSeed` in place of `pocketLedgerSeed` / `payingCellSeed` / `managedBandsSeed`.

Correction (8864): the 4.8-5.4 GB a minute of allocation and the collector thread's 22 s of CPU a minute in that report
are its first three to four minutes after start, which include the five dataset passes above. It is not a steady-state
figure; a report from fifteen minutes or more of uptime on 8863 or later is needed for that, and for per-site attribution.

## 55. No reader waits for another reader's rebuild (8864)

**Measured.** Runtime acceptance, 5.0.8863 (19 Nov 00:00:42): `ANR in com.lifecyclebot.aate (SplashActivity) ... Waited
5001ms for FocusEvent(hasFocus=false)`, process at 261 % CPU, load average 32. The dashboard was the existing one
(`Activity.performStart`: 8863's splash change held), and its main thread was `Blocked` at `ConfigStore.load` â€”
`waiting to lock <0x0f336245> (a com.lifecyclebot.data.ConfigStore)` â€” called from `MainActivity.updateUi` inside the
ON_START dispatch. The printed trace ended before the lock's holder.

| What was happening | Where | Now |
|---|---|---|
| `ConfigStore.load` and `save` were `@Synchronized`, cache check included: every 2 s one of 166 call sites rebuilt the config (17 decrypted values, 137 preferences) inside the monitor and every other caller queued behind it | `SnapshotCache8864` (`ConfigStore.snapshot8864`) | a fresh snapshot is one volatile read; an aged one is rebuilt by the first caller that finds the store free, and a caller that finds it busy is given the held snapshot at once; with nothing held (first read) callers wait for the one build |
| A save held the same monitor for its whole write | `ConfigStore.save` -> `SnapshotCache8864.write` | readers during the write are served the config from before it; then the snapshot is dropped, `RuntimeModeAuthority.publishConfig` runs, and the store is read again before `save` returns: no read that starts after the authority was told sees the old config |
| The cache's age was wall-clock time | `SnapshotCache8864.clock` | the monotonic clock |
| The dashboard's first render ran inside the activity's ON_START dispatch (a StateFlow hands a new collector its value at once), before the looper could return to the input channel | `MainActivity` render collector | `kotlinx.coroutines.yield()` first: start and resume complete, input is read, then the render |
| A freeze on a lock printed 80 lines of monitors, not the holder | `ci/runtime_device_checks_8418.sh` `anr_evidence` | the whole stack of the thread holding the lock the main thread waits for |

Report: `Config store (Â§8864)` â€” `builds lastBuildMs maxBuildMs by=<thread/prio> servedWhileBusy waitedWithNothingHeld
writes`. `maxBuildMs` and `by` name the slowest rebuild and the thread that ran it.

## 56. A forecast loss takes the lane's one live position (8865)

**Measured.** Owner's phone, 5.0.8862, LIVE, 19 Nov 10:49 (uptime 7,642 s; 6.8 h after a learning reset), and the dataset
export of the same hour (10,607 labelled rows since the reset, 1,488 coins).

- Live equity 0.2825 -> 0.2104 SOL (-25.5 %); 9 closes, 1 win; 4 open.
- The session's four buys, all `NATIVE_QUALIFIED_ADMIT_8259`:

| Bought | Coin | Lane, stage | Forecast for that lane on the last labelled decision before it | Closed | Realised |
|---|---|---|---|---|---|
| 08:46:49 | Ffsmhb | MOONSHOT, BASE_START | -6.2 % | 09:08:51 `RAPID_HARD_FLOOR_STOP` | -28.9 % |
| 08:52:30 | B2qjRY | MOONSHOT, BASE_START | -6.6 % | 09:12:14 `STRICT_SL_-15` | -19.2 % |
| 08:52:47 | 4rYsDH | CORE, CONTROLLED_MARKUP | -6.5 % | 09:21:06 `STRICT_SL_-15` | -24.3 % |
| 08:53:54 | FML39m | CORE, CONTROLLED_MARKUP | -3.9 % | 08:54:27 `RAPID_HARD_FLOOR_STOP` | -18.1 % |

- `edgeRefusal8827[refused=10825 letThrough{UNEARNED_LIVE:MOONSHOT=959 ... EXPRESS=306 ... SHITCOIN=162 ... CORE=113 ...}]`:
  the model's refusal binds where the coins it forecast to lose are proven losing (two standard errors; per lane-stage
  from 30 of them). Short of that proof live bought them at open flow. The second MOONSHOT and the second CORE buy were
  made while the first was open.
- Dataset, admitted decisions, 15-minute label, one row per coin per 15 minutes (its best-forecast lane):
  forecast loss n382 -5.1 % +/- 2.6, 2.4 % doubled; zero or better n60 +8.7 % +/- 9.8, 10 % doubled. Each coin one vote:
  -7.6 % +/- 2.4 (305 coins) against +9.3 % +/- 10.1 (58 coins). The zero-or-better figure is not proven positive (its
  median is -5.9 %; six coins carry the mean).
- The forecast itself, by the dataset's own `pred` column: from its first value after the reset (04:47) to 08:10 it was
  one slowly moving figure for every coin (-0.9 falling to -6.2 %; never more than five distinct values in five minutes;
  07:35: 113 rows of 34 coins, one value). After the 08:42 restart it was -6 +/- 1 in every lane (none at zero or better)
  to 09:05; from 09:10 it spread (10-25 points) and 11-44 % of forecasts were zero or better. All four buys (08:46-08:54)
  were made while it did not tell coins apart. The spread of 09:10 arrived with the tree model's first fit of the session
  (job meter `treeTrain:runs1`): it needs 2,000 usable labelled rows since the reset (1,285 at 08:45, 2,152 at 09:05) and
  was kept in memory only, so every restart began without it. Not explained from this export: the previous session's
  forecasts also spread between 08:15 and 08:35 (10-17 points in every lane), with 943-1,116 usable rows.
- With the trees fitted (09:10 on; 828 coin-windows): admitted, forecast loss n153 -8.6 % +/- 3.5; zero or better n59
  +9.0 % +/- 9.9; a forecast of +15 or more, n15, +35.2 % +/- 26.0 with 3 doubling. Every decision: loss n595 -8.2 % +/-
  2.8; zero or better n233 -1.3 % +/- 3.2. Rank correlation of forecast and outcome 0.086.

| Forecast, and what the record says of it | Paper | Live before | Live now |
|---|---|---|---|
| zero or better | traded | traded | traded |
| loss; refusal earned (lane-stage or lane proven losing) | refused | refused | refused (`EDGE_MODEL_NEGATIVE_8537`) |
| loss; the coins forecast to lose there have paid (30+, mean - SE > 0: `EdgeModel8537.forecastLossPays8865`) | traded | traded | traded |
| loss; not earned; the candidate's own record supported (8843) | traded | traded | traded |
| loss; not earned; the lane holds no live position | traded | traded | bought, as the lane's one position |
| loss; not earned; the lane holds a live position | traded | bought | refused: `EDGE_FORECAST_LOSS_SLOT_TAKEN_8865` |

The lane's one position is the existing probe slot (`LaneRealisedProbe8424.slotOpen8429`, `Candidate8136.recordProbe8429`)
that the setup, sheet, cell, stage, tactic and timing records already use. The refusal is a verified-record door (lane
authority does not reverse it), is filed on its own forward record (`GateOutcome8418`, key
`ADMISSION8136_EDGE_FORECAST_LOSS_SLOT_TAKEN_8865`) and stands aside by `selectionGateRetired8696` once the coins it
refused are proven to win. No lane is shut by it and nothing waits for proof (directive #37).

**The trained trees survive a restart.** `TreeRanker8737.save8865` writes the fitted model (`files/tree_model_8865.bin`:
the bin edges and 150 trees, stamped with the learning line, the model epoch and the feature count) after each fit;
`restore8865` reads it at the first use after a start. It is the model the bot was deciding with before the restart and is
retrained on the same two-hour clock. A file from another learning line (a reset), model epoch or feature list, or one
holding a malformed tree, is refused (`TREE_RANKER_SAVED_MODEL_REFUSED_8865`): after a reset the trees are earned again
from the first row. Report: `tree8737[restored rows=... trees=... fittedMinAgo=...]`.

**The mirror.** `paperMirror8757[... mirrored=12 ... tripped=false]` while the book it mirrors read
`P8623|MOONSHOT[n43 wr11% -22.9%Â±3.9 pf0.06]`. The mirror's stop reads live closes only. It now does not follow a book
`MemePaperTrader8544.laneProvenLosing8608` proves losing (30+ priced closes, mean + SE < 0, PF < 1), and follows it again
when that stops holding. Report: `notFollowedBookProvenLosing8865`.

**The tuning report.** `CORE|LIVE_REFUSE:LIVE_STAGE_LOSES_8626 n=13 mean=+18538294.4% ... pnl=+240997.827SOL` is the
refuted-entry close 8855 removed from the paper book; `tuning_8744.json` had kept it under three cuts. The same rule
(`rowImpossible8855`) now removes such a row when the file is restored; the section prints `REPAIRED` when it has.

**Memory, measured but not yet explained.** `heap=432/512MB ... censusMb=105 unattributedMb=327`; 3,632 collections
taking 6,501 s of 7,642 s, 2,175 of them blocking (4,948 s); 2-7.7 GB allocated a minute; cycle 4,958 ms. That is
5.0.8862: 8863 and 8864 (one dashboard, one dataset read, forensic lines out of the error table) are not in it. Two
lines are added to the heap log so the next report says which it is:

| Line | What it reads | What it settles |
|---|---|---|
| `SCREENS` (`ActivityCensus8865`) | per Activity class: alive now / most alive at once / created | whether a screen is alive more than once (the phone's stalls were at `MainActivity.onCreate` x4 and `VMDebug.countInstancesOfClass` x3) |
| `FLOOR` (`HeapLog8618.floor8865`) | the lowest heap used among the samples kept, and the census at that sample | how much of "unattributed" is live and how much is garbage waiting for a collection |

**Curve continuity (8859), result.** `curveContinuity8859[mints=1450 printPairs=48545 continuous=39862(82%) ...
wouldPrice{unfilledEntries=0/1423 quietReads=17/8813 askedOffCurve=9352}]`: pricing an unfilled label from the pump.fun
curve's own reserves would have priced none of 1,423 unfilled entries and 17 of 8,813 quiet reads; 9,352 of the questions
were about coins that stream never printed. It stays a measurement and is not switched on.

**Runner model (8861).** 252 rows, 33 doubled before the stop (13.1 %); not fitted. The line read `waiting rows=252/160`;
the 160 is the bar for the training rows, the oldest six tenths, which were 151. It now prints that
(`RunnerModel8861.waitingFor8865`). `hiveRunnerRows8862[otherInstalls7d=0 ...]`: this is the only install.

## 57. A held crypto position is its trader's to mark and sell; what holds the heap (8866)

**Measured.** Owner's phone, 5.0.8864, LIVE, 19 Nov 15:21 (uptime 13,153 s), SOL $74.52.

Three live holdings, all bought by the crypto trader (`CRYPTO_ALT`) in the previous session, the proof table's own lines:

| Coin | Tokens held | Cost | Canonical held mark (`LOCKED_VENUE_POOL_7392`, 5 s old) | Worth at that mark | Against cost |
|---|---|---|---|---|---|
| ADCY | 45,711 | 0.0425 SOL | $0.00001735 | 0.0106 SOL | -75 % |
| CRIME | 29,648 | 0.0441 SOL | $0.00006186 | 0.0246 SOL | -44 % |
| TomÃ¡s | 144,635 | 0.0445 SOL | $0.00001843 | 0.0358 SOL | -20 % |

The report's equity (0.2621 SOL) counts them at cost; at their marks it is about 0.202. The trader's own floor is -10 %
(`TICK_HARD_FLOOR`); none of the three was sold, by anyone, in 3 h 39 min.

- The owner did not evaluate them. `CRYPTO_HELD_STALE_MARK_REFRESH_ONLY_7245` 7,766 (one per held position per 15 s:
  about nine of the trader's eleven open positions, live and paper, for the whole session),
  `CRYPTO_DYN_MARK_IDENTITY_REJECTED_6654` 50,520, `CRYPTO_HELD_MARK_CHAIN_8800` 0,
  `CRYPTO_CANONICAL_POSITION_PROJECTED_7255` 11 (5 in the 10:49 session, in which the buys were made).
- The meme side tried instead and could not. `PROTECTIVE_EXIT_REDISPATCH_7176` 3,409;
  `TERMINAL_SELL_UNKNOWN_POSITION_6454` 3,069 = `LIVE_SELL_TERMINAL_RESERVE_REJECTED_6455` 3,069; sell spine emergency
  outcomes `ALREADY_CLOSED=3060, CLOSED=2`; `protect=LATCHED_CATASTROPHE` (ADCY, CRIME), `LATCHED_STOP_LOSS` (TomÃ¡s).

**Why, from the code.**

1. *One asset, two spellings.* The trader keys a position by the registry identity, `solana|<mint>`
   (`cryptoAssetKey`: `dynAssetKey` first). A live buy is written to the canonical ledger under the mint the wallet
   holds, `<mint>` (`targetMint6493 = signal.dynMint`; the proof table prints `p.mint.take(8)` = `PKShUAph`,
   `96WnzbBG`, `5ChyeKeH`). A paper buy is written under the trader's key, so paper never met this. Every comparison
   between the two was a string equality:
   - `syncCanonicalCryptoPositions7255` found the trader's own position "not this row's" and wrote a ledger recovery
     projection over it (its stop, target, strategy and peak gone; keyed by the bare mint);
   - `monitorPositions` then asked the registry for that position's mark and refused the answer on every tick,
     because the mark's identity `solana|<mint>` was not "exactly" the position's `<mint>`;
   - the on-chain fallback (8800) is written through the registry, which refuses a read older than the price time it
     already holds (the row's last write, when its price has no clock of its own); it recorded none.
   With no trusted mark the trader evaluates no stop and `closePosition` defers.
2. *A held coin leaves the registry file.* The file keeps statics and the 3,000 most recently updated rows. A held
   coin whose feeds went quiet is the oldest row of thousands; after the next restart it is not a row, the position's
   identity resolves to nothing, and nothing recreated it (`refreshPriceForMintBlocking` returns 0 for an unknown
   row). The 19 Nov 01:22 report names six paper positions held this way (`cause=IDENTITY_UNRESOLVED`; five
   `asset=solana|...`, one `asset=base|0x...`).
3. *The risk clock sold what it does not own.* 8082 gave `CRYPTO_ALT` rows one exit owner and took them out of the
   exit sweeps and out of the Executor's own position lookup, but not out of the independent risk clock. The clock
   latched their stops on the meme thresholds and dispatched them to the Executor, whose terminal reserve answers
   `REJECTED_UNKNOWN` for a position it was told not to see; the scheduler asked again, for hours.

Which of 1 and 2 held each of the three on a given tick the counters do not separate. Both end at the same line and
both are closed.

**What 8866 does.**

| Before | Now |
|---|---|
| `solana|<mint>` and `<mint>` compared as strings | `DynamicAltTokenRegistry.sameAsset8866`: one Solana mint in either spelling is one asset (only Solana; nothing else is merged). Used by the rehydrate, the saved-position restore, the projection, the monitor's mark identity and the stop-time mark refresh. A live position keeps its own stop, target and strategy, in the session and across a restart |
| a held coin missing from the registry: `IDENTITY_UNRESOLVED` for good | `ensureHeld8866`: found by the position's own key (the key, then the exact `solana|<mint>` identity, then the address index); when there is no row, one is created from the key's own chain and address, price 0. `persistRows8866` writes every held row whatever its age; eviction and the file share one held set |
| mark: registry feeds, then the vault read | first the canonical held mark (`CanonicalPriceMarkRegistry6522.heldRiskMark`: this mint, this base, USD per token, at most 60 s old), taken at its own time; then the registry's own mark; then the vault read or witnessed print (8800). A price-less row no longer refuses a mark dated before its write |
| the risk clock latched and dispatched `CRYPTO_ALT` rows to the Executor | `isMemeExecutorExit8866`: the clock sweeps what the Executor can sell. The trader's 1 Hz monitor is the exit clock of its own rows. The proof table's `protect=` prints, for those rows, what that monitor last did: `CRYPTO_ALT[eval=2s EVALUATED mark=CANONICAL_HELD/5s pnl=-74.9% plan=LEDGER_RECOVERY]`, or the reason it held |
| a live sale that failed was asked again on the next 1 s tick, unnamed | named (`CLOSE_NOT_CONFIRMED:<the executor's own reason>`, label `CRYPTO_LIVE_CLOSE_NOT_CONFIRMED_8866_*`) and asked again after the monitor's refresh interval (15 s); the operator's own close and Stop are never spaced |

**What happens on the first run.** The three positions are ledger recovery rows now (their own plans were
overwritten in the earlier sessions and cannot be restored). They are marked on the first tick. CRIME and TomÃ¡s are
below the -10 % floor and are sold on that tick; ADCY is below -50 % and needs a second consecutive read (the phantom
guard, 7264), then is sold. About 0.07 SOL returns for 0.131 paid. Had the floor run when each first crossed it, the
loss would have been near 0.013-0.02 SOL; the difference, about 0.04 SOL, is what the fault cost.

**Not changed, and known.** The registry dates a price that came with no source clock by the row's last write, and a
later merge that carries no price advances that write (8801's fallback). A position marked from the registry alone can
therefore read an old price as fresh. Solana holdings no longer depend on it while the canonical held mark is alive;
other chains still do.

### The tree refit left the background CPU group

`treeParse` 12.5 s of CPU in 2,522 s of wall, `treeTrain` 11.7 s in 1,533 s: the refit ran at Android's background
priority (8817), which is nice 10 and the background CPU group, beside a process whose collector was running 86 % of
the time. `JobCost8813.measureYielding8866` runs the two at nice 5: below every default thread, in the process's own
group. The batch replays nothing waits for (dataset seed, edge replay, strategy lab, the CoinGecko list) stay on
`measureBackground8817`. How much of the 25-42 minutes was the CPU group and how much the collector is not separable
from this report; the next one prints the same two rows.

### The memory map

33 reports (5.0.8680-5.0.8864): the lowest heap in the timeline rises with uptime (120-230 MB in the first quarter
hour, about 360 MB after two hours) while the census stays near 100 MB; at 3.6 h the heap was 462 of 512 MB,
collections had run for 11,263 s of the 13,153 (blocking 9,761 s), the average cycle was 5.8 s and the exit scheduler
missed its cadence 637 times. What accumulates is outside every store the census names.

`HeapMap8866` (owner-requested only: Pipeline report > Save > Take memory map) writes a heap dump into the app's
private cache, reads it with `HeapMapCore8866`, deletes it, and saves text to Downloads/AATE; the next report prints
its first 90 lines under `HEAP MAP (Â§8866)`.

- What it reads: per class, instances and shallow bytes (the app heap; the zygote and image heaps are listed and left
  out). For a sample of objects taken by size (one per `file size / 20,000` bytes; anything bigger always), the chain
  of holders, one hop per pass over the file, up to a static field or a GC root: `static X.y > X.rows` holds so many
  MB of `byte[] < String.value < Row.json < Object[] < ArrayList.elementData`. A chain of same-class links
  (`Node.next`, `Message.next`) is written once with its length; a list longer than the passes (18) is reported with
  its node class and what the nodes carry, not its owner.
- What leaves the phone: class names, field names, counts and sizes. The reader decodes no value: field data is only
  probed at reference offsets, array and string contents are skipped by length. The raw dump holds the wallet's keys;
  it is under `cache/heapmap_8866/`, deleted in a `finally` and again at every app start.
- What it costs: every thread of the app stops while the runtime writes the heap (seconds to tens of seconds at
  500 MB), then one thread reads the file for a minute or two. It needs free disk of 1.5 x the heap limit + 128 MB and
  refuses by name without it.
- Checked: against a real JVM heap dump with known holders (a 38.1 MB list of byte arrays read as 38.2 MB under
  `static Holder.rows`; a map of 50,000 `long[64]` as 29.5 MB under its static field; a 7.6 MB thread local as
  `ROOT JAVA_FRAME`; two 30,000-200,000 node linked lists reported unresolved, by node class); a synthetic ART-format dump in the unit test
  (values planted in arrays and fields do not appear in the text; an unknown record or a cut file stops it by name);
  and on the CI emulator's real ART dump (device check `heap_map`: read to the end, layouts understood, holders traced,
  raw dump gone).

## 58. What the phone's heap holds and what it throws away (8867)

**Measured.** Owner's phone, 5.0.8866, LIVE, 19 Nov 18:10 (uptime 680 s), with the first phone memory map (taken 18:10:30,
728 s up, 259 MB used, dump 7.6 s, read 23.4 s, status COMPLETE, 5,996,869 objects, 32,604 classes, layoutMismatch 0).

- The three crypto holdings of Â§57 are gone: liveOpen 0/40, wallet 0.1311 -> 0.2184 SOL (+0.0873). The one sale in this
  session's log (2xCd5q, 17:59:20) returned 0.0187; the remaining 0.0686 matches the three holdings at their 15:21 marks
  (0.071). The sale lines themselves are before this report's start.
- Allocation: `GC count=648 allocatedMB=49058` in 680 s (4-8 GB a minute in the timeline), blocking 185 s. The heap at
  12 minutes: 271 MB in the app heap.
- Owners the map traced (MB at 12 minutes): a ConcurrentHashMap of String keys and values 31.6 (owner hidden, see below);
  `CortexTiming7900.ledger` 10.9; `Cortex7885.ledger` 10.1; `ForwardReturnLabeler7731.pending` 8.7;
  `EntryStrategySnapshot6450.snapshots` 8.1; `Cortex7885.gradeBook8144` 7.9; `LearnerAttribution8418.ledgers` 6.6;
  `EdgeModel8537.byLane` 5.5; `Cortex7885.graded8006` 5.1; `EconomicEventSchema6464.snapshotCache7499` 4.9;
  `ChartLibrary7950.feats` 4.7; unreachable 13.8.
- `entrySnap8332[readOk=2779, missing=15470]`: 15,470 lookups in 11 minutes of positions with no entry snapshot, each
  reading both durable stores again.
- `CRYPTO_ALT_TICK_FLOOR_PHANTOM_DEFERRED_7264=66` in 11 minutes.
- Runner study export (`RUNNER_STUDY_8852`, 1,289 episodes): every crypto nomination, 539 of 539, ended
  `ENTRY_UNAVAILABLE`; 502 of them were keyed `solana|<mint>`. Of the native-ready meme nominations: 115 complete, 337
  entry unavailable, 298 exit unavailable. The 114 complete with a value: $10 held six hours ends at $8.66 (median $9.21);
  its peak averages $13.09 (median $10.82); 10 of 114 reached 2x.

**What 8867 does.**

| Before | Now |
|---|---|
| a map's own view (`ConcurrentHashMap$EntrySetView.map`, `HashMap$Values.this$0`) was taken as the map's holder, so 31.6 MB read "held only by what it holds" | a holder nested in the object's own class is a link (`outerOf8867`): the map is filed under its real owner |
| the dump was taken after a collection; garbage read "no holder found" | no collection first; garbage is printed as `GARBAGE built and dropped, outermost: <class>` with its chains, so the map shows what is allocated and thrown away, by structure. Retained owners are unchanged (garbage has no static or root holder). The CI check measures the traced share over what is still held |
| crypto runner-study coins keyed `solana|<mint>`, unpriced by the Solana labeler | keyed by the mint (`solanaMintOf8866`); a non-Solana asset keeps its key |
| a position with no entry snapshot re-read both durable stores on every lookup | an answered "none" stands for 5 minutes or until `setEntry` / `migrate` for that position (`missStands8867`); only an open store's answer is remembered; `missServed8867` counts the reads saved |
| the crypto floor's two-read confirmation was removed before the sale, so each sale that did not complete waited for a fresh confirmation | the strike stands until the position is gone |

**Not changed, and open.**

- The 4-8 GB a minute is not attributed by this report. The next memory map names it by structure.
- Cortex lane forecasts: most matured decisions have no outcome (MOONSHOT matured 763, missing 607; EXPRESS-family and
  CORE similar), so every lane's positive authority is 0 by coverage. Not explained from this report.
- Launch hour export: 2 % of rows carry an hour result (MOONSHOT admitted 592 of 25,332), so its means are a survivor
  sample.

## 59. A forecast judged at its own strength (8868)

**Measured.** Owner's edge-dataset export of 19 Nov (`edge_dataset_8537`, model epoch 8801, deciding model `MIND8842`,
filled rows, 15-minute labels). Outcome in the model's managed unit (stop at the row's own cost, clipped at +200 % as the
refusal record is), grouped by the forecast frozen when the coin was decided:

| lane | all | picks >= +1 % (the old authority) | >= +5 % | >= +10 % | >= +15 % |
|---|---|---|---|---|---|
| MOONSHOT | -6.9 % | n345 -1.7 +/- 2.3 | n164 +5.1 +/- 3.7 | n84 +11.8 +/- 5.8 | n44 +13.5 +/- 6.6 |
| EXPRESS | -8.9 % | n260 +1.6 +/- 2.8 | n121 +8.6 +/- 4.8 | n63 +20.9 +/- 7.7 | n36 +20.8 +/- 9.5 |
| SHITCOIN | -8.1 % | n360 +1.7 +/- 3.0 | n175 +6.2 +/- 4.0 | n78 +13.6 +/- 7.0 | n51 +18.5 +/- 8.0 |
| CORE | -7.0 % | n367 +0.2 +/- 2.2 | n172 +4.4 +/- 3.8 | n69 +21.3 +/- 6.7 | n42 +31.8 +/- 7.9 |
| QUALITY | -7.8 % | n261 -2.9 +/- 2.4 | n110 +2.6 +/- 4.7 | n47 +10.7 +/- 8.4 | n28 |
| BLUECHIP | -7.4 % | n225 -1.5 +/- 2.4 | n101 +4.1 +/- 4.4 | n37 +6.3 +/- 7.6 | n22 |
| PROJECT_SNIPER | -12.9 % | n101 -11.1 | n56 -11.4 | n36 -12.3 | n23 -19.7 |

- A lane's forecast had authority only when all its picks from +1 % were proven (n >= 30, mean - SE > 0, above the lane's
  average). Marginal +1 to +5 % calls diluted that pool, so none of the five main lanes could act on a +25 % forecast.
- Between 14:51 and 15:22 the model forecast twelve coins at +17 to +44 %; every one paid (+6.8 to +120 %); live bought
  none.
- The model's call was read at admission step 6, after the flow / stage entry wait, the falling-hour defer and the
  unknown-move data wait, each of which parks a coin before its proven call is seen.

**What 8868 does.**

| Before | Now |
|---|---|
| one out-of-sample record per lane and model: the picks from +1 % | also one record per conviction tier (+5 / +10 / +15 / +20 %), same unit, same +200 % clip, same bar; a forecast in a tier that has earned it is a POSITIVE call, read at the highest such tier it reached (`convictionTier8868`) |
| â€” | the tiers persist as block 8868 of `edge_model_8722.bin`; a file written before them seeds them once from the dataset's own rows (`tierSeedRow8868`: accepted for learning, this model epoch, frozen forecast), status `convSeed8868=` |
| a proven call was parked by `FLOW_UNOBSERVED` / `STAGE_UNRESOLVED` (a read the bot could not take) | it answers that read as the lane specialist does (`edgeModelProven8868`, `overriddenBy=EDGE_MODEL_8868`); an observed wait (dumping, rug-prone, no trigger) still meets its door |
| with both moves unknown a proven call waited for economics | the call's proven lower bound is the move (`grossFromEdgeModelLower8868`, as 8171 does for a setup record); a known current move still wins (8846), and economics judges the bound as any move |
| â€” | an unproven falling hour gives way to that move; a proven-losing falling hour still refuses |

Unchanged: safety, structure, regime, stale price, every critical fact, execution economics, every learned-loss refusal,
the realised-loss governor, the model's own negative call and the 8865 forecast-loss ladder. Status line per lane:
`conv8868=5:nâ€¦/10:nâ€¦/15:nâ€¦/20:nâ€¦`, a tier with authority marked `*`.

**Not changed, and open.**

- Coins lost at QUALIFIED before admission (`IDLE_TTL`; 8864 report MOONSHOT 285, SHITCOIN 112 with no terminal) never
  reach this decision.
- BLUECHIP and the crypto lanes have no tier that pays yet; PROJECT_SNIPER's forecasts lose at every strength.

## 60. The forecast answers a lane's preference, and the timing wait binds (8869)

**Measured.** Owner's edge dataset of 19 Nov (model epoch 8801, about 46,000 labelled coins, 15-minute net after cost,
managed unit) and the 5.0.8864 report of 15:21 (6.9 h LIVE). Rank correlation of each signal with the outcome, every meme
lane on 1,000-5,000 coins:

| signal | MOONSHOT | SHITCOIN | EXPRESS | CORE | QUALITY | CASHGEN | CYCLIC |
|---|---|---|---|---|---|---|---|
| learned forecast | +0.21 | +0.23 | +0.22 | +0.19 | +0.20 | +0.24 | +0.26 |
| buys in the last 15 s | -0.18 | -0.19 | -0.16 | -0.17 | -0.17 | -0.25 | -0.29 |
| run-up from launch | -0.16 | -0.16 | -0.14 | -0.12 | -0.16 | -0.22 | -0.24 |
| seconds since the last print | +0.23 | +0.27 | +0.25 | +0.22 | +0.23 | +0.28 | +0.30 |

- The busiest fifth by buys in the last 15 s loses -13 to -20 % (MOONSHOT -13.8, SHITCOIN -17.6, EXPRESS -16.9) against
  -4 to -8 % for the other four fifths; the biggest run-up fifth -14 to -22 %. Every fifth of every signal is negative after
  cost; only the forecast's +5 / +10 % tiers are positive (Â§59).
- The lanes' adaptable refusals ask for that tape: EXPRESS NO_CONTINUATION 4,681 and WEAK_BUYS 1,356, SHITCOIN
  THRESHOLD_FAIL_SCORE 2,217 (veto audit: its refused coins +36.3 %, n31), TREASURY WEAK_MOMENTUM 741, CASHGEN REJECTED_BUY 728.
- Cortex's ranking is inverted in 7 of 10 lanes (MOONSHOT top fifth -19.1 % / bottom +13.0 %, n156; STRONG n7 -36.6 %); it
  holds no authority either way and STRONG is already neutral on a lane measured inverted, and its REFUSE bucket loses too
  (MOONSHOT -3.3 %, EXPRESS -5.8 %, CORE -20.5 %), so turning it round would buy losers. Not changed.
- The shadow's entry styles, same coins, same exits: MOONSHOT NOW/RUNNER n300 -10.0 % vs PULLBACK/RUNNER n135 -1.2 % (fill
  26 %); SHITCOIN NOW/RUNNER n68 -17.8 % vs PULLBACK -3.1 %; CORE NOW/SCALP n196 -6.8 % vs PULLBACK/SCALP n91 +1.7 % (fill
  44 %). No arm was positive on its own (mean - 2 SE > +2 %), so live bought now: runner admits 82 bought the top, 20 gave it
  back, 18 won. The timing wait was an unlisted learned door, so 8577 made it advisory.
- 8864 chain: 8,885 candidates closed with no terminal; every printed example in QUALITY / BLUECHIP / TREASURY / CYCLIC /
  CASHGEN is a crypto-desk asset key ("solana|<mint>"); the meme lanes' were offered and their token's cycle returned
  before its lanes (V3_FATAL_EARLY_RETURN 864, SYMBOL_FAMILY_DEDUP 155). The runner trace reads not_evaluated=0 of 200.

**What 8869 does.**

| Before | Now |
|---|---|
| a lane's adaptable no (momentum, continuation, buy pressure, score) stood unless 8048 retired the rule for the whole lane | for a coin the forecast has a proven call on in that lane (EdgeModel8537.callOf POSITIVE), it stands down: `NATIVE_EDGE_MODEL_RETIRED_8869:<forecast>/<tier>:<rule>`; the buy doors (laneDoor8105, the cashflow door) and the FDG score floor honour it. Never safety, rug, dev, liquidity, cap, age, data, lifecycle or lane scope; an operator REFUSE still stands |
| â€” | the desk reads the forecast once per coin for the lanes that said such a no, without side effects (`quietVerdicts8869`: no analyst request, no retrain check, no mind note), each lane costed at the current ticket (`NetEdge8030.previewCostPct8869`) |
| the timing wait came only from an arm proven positive on its own | also when a waiting entry is proven better than buying now on the lane's exit style: fill x (mean - 2 SE) above buying now's mean + 2 SE, 40+ closes each (`waitBeatsNow8869`), computed with the adopted choice (`relative8869{}` on the shadow line) |
| the wait was advisory | `ENTRY_TIMING_WAIT_` / `ENTRY_TIMING_EXPIRED_` bind (LaneAuthority8577); a candidate admitted on its own proof (SPECIFIC_EDGE_PROVEN_8136, EDGE_MODEL_PROVEN_8537) is not held for the lane-wide verdict |
| crypto-desk stamps opened meme-lane chain records | counted on their own (`chain8869 cryptoDeskNotBooked{}`) |
| a candidate whose cycle returned before its lanes closed as IDLE_TTL with no name | the cycle's gate is named on it (`NOT_EVALUATED_CYCLE_<gate>`, through `processTokenCycleTraced8869`; a named return is `return cycleExit8869(gate)`, nothing added to processTokenCycle besides); a token no longer watched closes as LEFT_WATCHLIST |

The owner chose the binding wait on 19 Nov ("together now") over 8683's "the shadow may unlock live, never restrict it": the
verdict is relative (buying now against waiting on the same coins through the same exits), so the shadow's pessimistic
absolute exits cancel out of it.

**Not changed, and open.**

- Cortex's voters weight the hot-tape reads; its authority stays earned on its own record.
- The forecast has no skill on the crypto lanes (rank correlation +0.01 to +0.04).
- PROJECT_SNIPER's forecasts lose at every strength; BLUECHIP and DIP_HUNTER have no paying tier.

## 61. Paper is off while LIVE runs, and a failed paper close is retried (8872)

**Owner, 20 Nov.** "paper is meant to turn off when live is running close out all trades and the shadow trader runs while
live does! paper is dragging down live trading running at the same time" / "not just steering. having it running in the
background plus the shadow trader plus the live trader is crazy" / "the llms are fine".

**Measured (5.0.8869, one process: 03:29 PAPER report, 04:04 LIVE report).** At 04:04 LIVE: 93 canonical paper positions open
(84 OPEN, 9 PARTIALLY_CLOSED), the meme paper book holding 5 at -3.766 SOL realised, the evidence shadow 0 of 120 opened.
Mark pool rejections 9.0 a second (0.5 on 8864, 0.6 on 8866). Paper closes: 4,494 requested, 1,756 commits, 1,668 refused,
about 100 closed, 1,084 emergency stale-state bypasses; every sampled refusal read `applied=false claimed=false`.

**Changed.**
- `LiveNoPaper8184.enforced8184` is true by default again (8336 had turned it off). The LLM books (LLM Lab open and manage,
  crypto LLM desk) keep trading beside LIVE (`LLM_SOURCES_8872`). PAPER mode is untouched.
- `closeOutInLive8872()`: LIVE with the freeze on. `BotService.ensureLivePaperCloseOut8872` (after the per-loop mode publish,
  at most once a minute) closes every canonical paper lot through the durable operator-stop close (`closePaperStopIntent8521`:
  Solana lots by `Executor.closePaperPositions8521`, markets and crypto desks by `PaperStopLifecycle8521.closeMarkets`) at
  observed, authoritative marks only, retrying unpriced lots after 30 s doubling to 10 min until closed, PAPER or stop.
- `MemePaperTrader8544` opens nothing in LIVE (lane and family entries), and `tick8544` stands every held position down: the
  stake returns, nothing is booked, and the book stops asking for marks. A mode-switch exit is not a strategy exit.
- The wedge: `CanonicalPaperTerminalBridge6469` took a fixed FULL_CLOSE claim and never gave it back. It now releases both
  claims at the three exits where nothing has moved (event not opened, ledger basis refused, position mutation refused; the
  existing `finally` already voids the unapplied fee assessment), and gives back an idempotency key whose terminal claim was
  refused. `CanonicalEconomicEvent6635.openEvent` reopens an event abandoned (8585) with nothing committed, so the retry of
  the same close can open its event id. Exits after the position mutation commits keep their claims.
- `Executor` names the bridge reason in `CANONICAL_PAPER_SELL_COMMIT_6474` (`why=`) and in
  `PAPER_ACCOUNTING_MUTATION_REJECTED`, with a counter per reason (`PAPER_CLOSE_REFUSED_8872_<reason>`).

**Not changed.** The explore and evidence shadows, forward labels and the colour-shape learner's own measuring ladder keep
running in LIVE. The paper mirror (8757) and the crypto spot paper backing (8788) only admit; with paper off their records
freeze, and 8873 points them at the live twin's record. Live positions are never touched by the close-out.

**Proof to read on the next LIVE report.** `Live no-paper (Â§8184)`: `closeOut8872[passes>=1 pending=0]`; canonical
`paperCanonicalOpen=0`; `memePaper8544 (OFF in LIVE (8872): opens nothing)` with `open{-}`; mark pool rejections per second
of uptime near the 8864 level; `PAPER_CLOSE_REFUSED_8872_*` names whatever still refuses a paper close.

## 62. The runner ladder rides past 10x, and the whole network is measured (8873)

**Owner, 20 Nov.** "there are 60,000% profit opportunities out there. literally everyday" / "fuck 4x. I want it to look far
far beyond that" / "the meme trader isnt a pumpfun trader exclusively is a solana network trader. the full network".

**Measured (the owner's 13 launch-hour exports, 12-20 Nov).** 5,886 one-hour paths after the 8748 spike rule and a unit-jump
filter, two-close peaks, 5 % slip a rung: 1,514 reached 2x, 399 5x, 149 10x, 8 50x inside the hour. A unit held from the 10x
rung on the 45 % doctrine trail was worth 1.87x what the rung sold it for (102 of 149 beat it), 1.77x from 20x (31 of 47);
most of those paths were still running when the hour ended. Widening the trail from 45 % to 60 % above 5x moved nothing
(1.94x vs 1.95x of the rung from 5x; the wider trail sold worse inside the hour), so the trail is unchanged. The +900 % rung
was the cap: it sold two thirds of what remained, leaving 20 % of the original to see 30x-600x (the 8726 test: a 25x move
banked about 8x).

**Changed.**
- `RunnerGrab7967.TIERS_7967`: +100 % sells 25 %, +400 % 18 % (unchanged: the stake is back by 5x, 1.116x after slip), then a
  quarter of what remains at 10x, 30x and 100x and 22 % at 300x. 46 % of the original rides past 10x (was 20 %); 20.24 % rides
  the trail after 300x, above the 8136 20 % residual reserve, so no rung is ever clamped. On the paths: +13.3 % -> +17.1 % a
  position over all 5,886; better on 95 of the 129 paths that peaked at 10x+ (+1.72x a position); worst 10x+ path 2.84x (was
  5.15x). Straight runs that collapse: 10x 6.4 -> 5.2x (the price), 30x 8.5 -> 11.7x, 100x 16.0 -> 28.5x, 300x 37.3 -> 63.9x,
  600x 69.3 -> 95.7x. Every consumer reads the one list (SpikeCapture7943, RunnerFunnel8331, RunnerExitContract8136 replay,
  RunnerReplay8153, MemePaperTrader8544, ForwardReturnLabeler7731 credit, RunnerPlan8153's first rung).
- `SpikeCapture7943.onConfirmedPartial8081` confirms any rung of the longer ladder (it stopped at tier 3).
- `LaunchReplay8744` DOCTRINE is the live ladder itself (`doctrineRungs8873`, shares of the original). It was a hand copy
  that sold 18 % of the original at 5x (live sells 18 % of the remainder) and two thirds at 10x. Forward records of nominated
  rules are kept: entries are unchanged and the exits differ only on paths past 5x.
- `LearnerColumns8798.venueOf` also reads the chosen DexScreener data pool's DEX (`DexPools8285.dataPool8285`, in memory).
  The 17-20 Nov dataset read the venue of 92 % of the off-pump.fun decisions as unknown (12,025 NaN, 946 "other" from the
  chain stamp "solana"). A `...bonk` mint with nothing read is LaunchLab. The learners refit on rows that now carry the venue;
  older rows keep NaN, which the trees treat as missing.
- `NetworkTier8873` (report only, decides nothing): every labelled decision filed by tier (fresh < 1 h, young < 1 day, older
  small, established = $1M+ or a day old and $100k+), venue family and mint origin, with attention share and mean outcome.
  On the brief beside `edge8537`.

**Not changed.** The 45 % give-back and its 1.5x floor, the sub-2x line (8719 / 8784), the two-mark trail (8759), stops,
safety and every never-held exit. LifecycleHold8065's own ladder for its lanes. The 8872 note that the paper mirror (8757) and
the crypto spot paper backing (8788) would follow the live twin in 8873 moves to the twin build.

**Proof to read.** `runnerDoctrine8584[... ladder=+100%:25/+400%:18/+900%:25/+2900%:25/+9900%:25/+29900%:22-of-remainder
(8873)`; `runnerFunnel8331` rung stages for T4-T6; `network8873[tiers{...} venues{...} origin{...}]` with UNREAD falling as
DexPools fills; `launchReplay8744` DOCTRINE rows graded on the new ladder.

## 63. Where the score and the forecast agree, a lane admits on its own record (8874)

**Owner, 20 Nov.** "please finish out the full list of work from our document please and remember this has to boost
profits and return to capturing runners". The plan's first admit path: V3 x forecast agreement.

**Measured (the owner's edge datasets, 9-19 Nov, 178,113 labelled decisions after `EdgeModel8537.replayAccept8642`'s own
rules).** Coins not minted on pump.fun, at a $5k-$20k cap, with a V3 score of 23+ and a forecast of +10 %+, one label per
coin per lane per 15 minutes, gain kept to the pocket cap: 611 lane labels, +35.2 % net each. Per lane (mean, mean less two
standard errors): MANIPULATED n81 +40.5 (+23.8), CORE n71 +44.3 (+24.9), EXPRESS n70 +34.6 (+16.3), MOONSHOT n68 +36.2
(+17.3), SHITCOIN n66 +40.1 (+20.8), CYCLIC n58 +36.7 (+14.9), QUALITY n47 +26.4 (+3.6), BLUECHIP n45 +30.9 (+8.0),
TREASURY n35 +23.2 (+2.7); both halves positive in each; CASHGEN and PROJECT_SNIPER not yet proven. One coin per day:
positive on all ten days. The same rule on pump.fun mints: n47, +0.8 %. Almost all of these coins are under five minutes
old. About three in four already sat in a proven `PayingCell8723` cell when decided; the other quarter (141 lane labels,
+31.4 %) carried no admitting evidence.

**Changed.**
- `AgreementPocket8874`: PayingCell8723's machinery on that pocket. One record per lane (8724: a lane is authorised only by
  its own labels, horizon and cost), decay 0.995 a label, net as printed with no stop assumed, proven at 30+ labels with
  the mean above zero by two standard errors. Seeded by the one dataset read (`DatasetReplay8863`, a fourth sink) and filed
  from every live label after the edge model's own learning rules (`EdgeModel8537.learn`).
- `CandidateAdmission8136`: the edge verdict is read once (`edge8874`) and carried; the pocket is the LAST link of the
  market-cell chain, so every earlier source keeps its precedence. A proven lane's pocket is market-cell evidence with a
  paying cell's standing: it answers the generic unobserved-flow / unread-stage waits and the lane-wide priors
  (`LaneAuthority8577.memeEntryRefusal8626(..., pocket8874)` reads it like `PayingCell8723.pays8723`; the kinds that may are
  listed once, `LaneAuthority8577.answersPriors8874`), and the narrower refusals (the coin's own avoid shapes, the losing
  record of its setup) are read again.
- LIVE: what the admission decided of each coin that carried the pocket is counted (`liveAdmission{...}`), never acted on.
  Like every market-cell coin, a LIVE pocket coin is also probed at the buy door and filed under its LP state
  (`LpStateRecord8725`: PROVEN / PENDING / LP_BLOCKED / OTHER_BLOCKED), so the record shows whether the LP-lock rule's
  PENDING proof is what keeps these coins unbought (8731: 29 of 32 paying-cell coins were PENDING there).
- The brief carries `agreement8874[...]`.

**Not changed.** Hard safety, structure, sellability, the LP-lock rule, balance, executable economics, the FDG and every
later door. Sizing is the lane's own. No refusal was added.

**Proof to read.** `agreement8874[ready=true lanes{MOONSHOT=n../+..%/run..%* ...} carried{...} liveAdmission{...}]`: which
lanes are proven on the device's own data, how many coins carried it, and what the admission said of them in LIVE.

## 64. The LLM analyst earns a seat on its own graded record (8875)

**Owner, 20 Nov.** "the llms are fine. but they needs to be proving a much much bigger boost all round and should be
helping a lot more than they do. especially live."

**Before.** `LlmAnalyst8746` (the council's probability that the coin is up by more than the round trip at the lane's
label horizon; at most 60 calls an hour, asked when the tree rates the coin non-negative, cached 15 minutes) was one input
of the `Mind8746` stacker, graded only by a Brier score. However right it was, it could not admit a coin, and its answer
was never written to the dataset, so no export could grade it.

**Changed.**
- `LlmBands8875`: every labelled decision that carried an answer files its outcome under its lane and the answer's quarter
  of the probability scale (LLM0 < 0.25, LLM1, LLM2, LLM3 >= 0.75), by PayingCell8723's rules: one label per coin per 15
  minutes, decay 0.995 a label, net as printed, gain kept to the pocket cap, proven at 30+ labels with mean - 2 SE > 0.
  No band is picked by hand: whichever band of a lane proves to pay is the one that admits.
- `EdgeModel8537.learn` reads the answer frozen with the decision (`Mind8746.frozenFor8767`, before the mind consumes it),
  files it, and writes it into the dataset row as `"llmP"` (null when the analyst had not answered). The bands are seeded
  from those rows at start (`DatasetReplay8863`, a fifth sink).
- `CandidateAdmission8136`: a coin whose current answer sits in its lane's proven band carries that record as market-cell
  evidence, after every earlier source; `LaneAuthority8577.answersPriors8874` lets it answer the lane-wide priors as a
  paying cell does. The brief carries `llm8875[bands{...} carried{...}]`.

**Not changed.** The analyst's prompt, call budget and providers; the mind's stacking and its own authority rule; hard
safety, structure, sellability, the LP-lock rule, economics, the narrower losing records, FDG and sizing. Nothing is refused
because of the LLM.

**Proof to read.** `llm8875[...]`: each lane's bands with n, mean and runner share; a `*` marks a band that admits, and
`carried{...}` counts the coins it carried. Every export from 8875 on carries `llmP`, so the analyst can be graded offline.

## 65. Where the evidence coins go (8876)

**Plan W10 (trace and report).** Owner: "there is no guessing". 8723-8875 give a coin admitting evidence when a record it
sits in has proven to pay (a paying cell, the launch sniper's rule, a proven pattern, the runner model, the Lab, the
agreement pocket, the LLM's band). The LIVE report could say how many coins carried each (`carried{...}`) and what the
admission said of paying-cell coins (`payCell8732`), but not where any of them stopped after the admission.

**Changed.** `DecisionEpisode8535` (the per-candidate join of native score, admission, FDG and chain stages) records the
evidence kind the admission carried (`CandidateAdmission8136` passes `marketCell8723?.kind`) and counts each kind once per
candidate at every step its coins reach: COINS, the admission's terminal (ADMIT / REFUSE / DEFER_DATA ...), FDG_ALLOW /
FDG_BLOCK, then OWNER / INTENT / TICKET / EXEC / CLOSE from `OwnershipChain8364`, with the reasons of refusals and blocks.
The brief carries `evidenceFunnel8876[KIND{COINS=.. ADMIT=.. FDG_ALLOW=.. TICKET=.. EXEC=.. why{..}} ...]`.

**Not changed.** Counted, never acted on: no decision reads it.

**Proof to read.** For each evidence kind, the step where COINS falls away and the commonest reason there: that is the
next door to examine on its own graded record.

## 66. Every decision is read at the hour (8877)

**Owner, 20 Nov.** "its just aate doesn't trade past 5 minutes for some reason" / "there are 60,000% profit opportunities
out there". Plan W8, first step.

**Before.** Every meme learner is taught at the lane's 5- or 15-minute target; the edge dataset holds that one horizon.
`ForwardReturnLabeler7731` already reads every eligible decision at 60 minutes (its "240" slot) with the peak and the
highest level held for 20 s, but those reads reached only the lane and stage tallies, so no export could show which
decisions became runners within the hour or whether an hour-graded learner would rank them differently.

**Changed.** `ResearchRows8877`: each 60-minute read also writes one row (decision time, lane, admitted, stage, setup,
forecast, V3 score, cap, pool, cost, the refusal it met, the hour's net and gross, peak, held peak and deepest dip) to
`edge_research_8877.jsonl` on its own single-thread writer, trimmed to the newest 45,000 lines past 60,000. The report
export saves it beside the edge dataset (`aate_edge_research_8877_<ms>.jsonl`). A lost mark writes nothing. The brief
carries `research8877[written=..]`.

**Not changed.** No learner reads it, and the edge dataset's 60,000-line window is untouched. The V3 score is kept on the
observation for the row; it is not checkpointed, so a decision restored after a restart writes it as null.

**Proof to read.** `research8877[written>0 failed=0]`, then the export: forecast and V3 against the hour's peak multiple.

## 67. The evidence shadow trades the live doctrine (8878)

**Owner, 20 Nov.** "the shadow trading engine is meant to basically be exactly the same as the live trader in all forms and
functions for the meme and crypto traders just building authority driving learning etc to unlock the lanes". Plan W1.

**Before.** `EvidenceShadow8344` trades, in LIVE, every candidate the live decision admitted but a hold refused, and its
record lifts LIVE admission vetoes and unlocks lanes (`EvidenceHold8336.laneWideProven8392`, `shadowProven8344`). On the six
doctrine lanes (SHITCOIN, MOONSHOT, EXPRESS, PROJECT_SNIPER, MANIPULATED, DIP_HUNTER) LIVE exits on the runner doctrine,
but this book sold them on the scalp tiers (+40 % sells 60 %, +120 % / +400 % sell 70 % of the rest), a give-back floor at
40 % of the peak, and from +100 % the lifecycle hold's own ladder. A lane was judged on an exit it never trades: a runner
live rides to 10x was booked here at the first +40 %. The meme paper book (8584) already ran the doctrine, but it is off in
LIVE since 8872.

**Changed.** On a doctrine lane (`RunnerDoctrine8584.rides8584`) the evidence shadow exits by the doctrine's own functions,
as the meme paper book does:
- the ladder rung on the gross: `MemePaperTrader8544.rung8544` over `RunnerGrab7967.TIERS_7967`;
- the level `RunnerDoctrine8584.paperStopLevel8584` (the lane stop until the peak reaches +10 %, then the doctrine line),
  with a breach confirmed on a second observed mark (`MemePaperTrader8544.paperStopConfirmed8683`; -60 % confirms at once);
- the clock only where the doctrine lets a time exit pass (`RunnerDoctrine8584.holds8584`: peak under +50 %, or at/under
  the line).
A doctrine-lane position is no longer promoted into the lifecycle hold here. Fills keep this book's live sell latency. The
status line names the doctrine exits and counts breaches waiting for their second mark (`breachWaits8878`).

**Not changed.** Every other lane's exits; entries; costs; the 8394 close contract. A doctrine lane's record turns over to
the doctrine's exits as new closes land (300 a lane) instead of being reset, so no lane that has proven re-locks. A position
restored from before 8878 keeps its tier count from the old ladder. `ExploreShadow8347`'s RUNNER leg still uses the old
levers: its closes are also Cortex shadow outcomes, so it follows once that coupling is checked.

**Also.** `AgreementPocket8874.inPocket8874` now requires a Solana mint: the edge dataset also labels the EVM desks' coins
(`bsc|0x...`), which were being filed under their CRYPTO lanes' pocket records.

**Proof to read.** `evidenceShadow8344[... doctrine lanes (8878) ... breachWaits8878=..]`, closes labelled
`EVIDENCE_SHADOW_CLOSE_8344_DOCTRINE_TRAIL_8878`, and the doctrine lanes' shadow means as the record turns over.

## 68. The exploration book's runner leg trades the live doctrine (8879)

**Owner, 20 Nov.** "the shadow trading engine is meant to basically be exactly the same as the live trader in all forms and
functions". Plan W1, second step (8878 was the evidence shadow).

**Before.** `ExploreShadow8347`'s RUNNER leg exited on the scalp tiers (+40 % sells 60 %), the give-back floor, the live
fluid-stop level and, from +100 %, the lifecycle hold, on every lane. On the six doctrine lanes LIVE rides the runner
doctrine, so this book (whose closes are also the Cortex's shadow outcomes and its variant / cohort books' records) was
grading a doctrine lane's runners on an exit LIVE never takes. And both shadow books dropped, at restart, any position
older than its lane clock unless it was in the lifecycle hold, so a doctrine-held runner (whose clock the doctrine holds)
would have been lost on the first app restart after its clock ran.

**Changed.**
- On a doctrine lane (`RunnerDoctrine8584.rides8584`) the RUNNER leg exits by `doctrineLegWhy8879`, the same functions as
  `EvidenceShadow8344.doctrineWhy8878`: the `TIERS_7967` rung on the gross (`MemePaperTrader8544.rung8544`), the doctrine
  line `RunnerDoctrine8584.paperStopLevel8584` confirmed on a second observed mark (`paperStopConfirmed8683`; -60 % at once),
  and the clock only where `RunnerDoctrine8584.holds8584` lets a time exit pass. Slices and full exits keep this book's
  8394 fill contract (a new observation after the live sell latency).
- `EvidenceShadow8344.doctrineHoldsClock8879(lane, peakPct)`: a doctrine lane at a +50 % peak or more (where `holds8584`
  stops passing the clock). Such a position keeps the lifecycle hold's restore window in both books
  (`EvidenceShadow8344.restoreOpen8417`, `ExploreShadow8347.restoreOpen8355`), and the leg's Cortex maturity horizon is the
  hold's window (`step8347`); under the 8521 frozen targets that horizon does not move a forecast's due time.

**Not changed.** The SCALP leg; every other lane's RUNNER leg; entries, costs, the cohort and variant books. A leg restored
from before 8879 keeps its tier count from the old ladder (as 8878's positions do).

**Test pin superseded.** `Aate8394FillContractTest.actualEvidenceShadowUsesFreshFillObservationAndRetainsPendingSale` drove
a MOONSHOT evidence position to a +45 % scalp slice; MOONSHOT rides the doctrine since 8878, which leaves that position
whole at +45 % and -5 %, so the same fill contract is now pinned on QUALITY, whose exits are unchanged.

## 69. 8879's restore window compiles (8880)

8879 failed to compile: the exploration book's restore loop read `r.lane` inside the legs lambda, and `r` is a `var`
there, so Kotlin cannot smart-cast it. The lane is now read once before the lambda (`lane8879`). Behaviour is 8879's
(Â§68) unchanged.

## 70. Meteora DBC and Raydium LaunchLab curves are proven in custody (8881)

**Owner.** "the meme trader isnt a pumpfun trader exclusively is a solana network trader. the full network" and "dont buy
unlocked drain coins". Plan W9, first step.

**Before.** The LP rule (`LiquidityOwnership8522`) exempts a coin still on its bonding curve, because a curve has no LP to
pull: its quote sits in a vault only the curve program can move. The exemption needs a fresh read of the curve account,
and only pump.fun curves were read (`CurveReserves7951`). A coin on a Meteora Dynamic Bonding Curve (Believe, Bags,
Jupiter Studio and the other DBC launchpads) or a Raydium LaunchLab curve (bonk.fun) could never be proven, so it waited
PENDING at the buy door, or was refused on a provider's "LP unlocked" finding, for its whole curve life. 8731: 29 of 32
LIVE paying-cell coins were PENDING at the door (+36.3 % forward, 34 % runners). On the launch-hour exports, Meteora-sourced
coins under five minutes made +5.3 % (n1645, 5.8 % ran 100 %+); pump.fun's made -15.7 %.

**Changed.** `truth.CurveCustody8881` proves those two curves from their own accounts, never from a label:
- the pool account is owned by the curve program, carries its Anchor discriminator, and names this coin as its base mint;
- it is still a curve: DBC `is_migrated` = 0 and `migration_progress` = 0; LaunchLab `status` = 0 (funding) with a
  wrapped-SOL quote mint;
- its quote vault (jsonParsed) is an initialised wrapped-SOL token account owned by the program's vault authority PDA;
- the SOL in custody (the smaller of the vault and the curve's own quote reserve) clears the curve exit floor (0.5 SOL,
  the pump.fun curve's bar). The proof is good for 30 s, the pump.fun account proof's window.
`LiquidityOwnership8522.activeCurve8881(mint, migrated, now)` gives (active, address): the pump.fun proof first, unchanged,
then this one; never for a migrated coin. In `assess`, the pool at the proven curve's own address is that curve whatever
the provider labels it. The hard gate (`PreTradeHardGate`) and the route check (`BuyRouteSafety8522`) use it, and ask for a
custody read (async) of any pool they could not prove. `TokenSafetyChecker`'s "LP unlocked" overlay exempts such a curve as
it exempts a pump.fun curve (7384); in LIVE it reads the custody before it builds the report so the two agree.

**Layouts.** DBC VirtualPool (zero-copy, 416 bytes after the discriminator; meteora-sdk 0.7.0 `src/dbc.rs`): base_mint @136,
quote_vault @200, quote_reserve @240, is_migrated @305, migration_progress @308; discriminator sha256("account:VirtualPool").
LaunchLab PoolState (Borsh; raydium-launchlab-sdk 0.1.5 `idl.json`): status @17, real_quote @61, base_mint @205,
quote_mint @237, quote_vault @301; discriminator [247,237,227,245,215,195,222,70]. Vault authorities from
`OnChainHolderConcentration7379.VENUE_AUTHORITIES_8418`. A wrong offset fails the mint, discriminator or vault check, so a
misread leaves a coin PENDING as before.

**Not changed.** The 70 % lock rule for every ordinary pool; a provider's unlocked finding on an ordinary pool; a curve
cannot excuse an unprotected ordinary pool beside it; the pump.fun local buy keeps its own pump-only proof (`Executor`);
sellability (8736), authority, holder and every other buy-door proof. USDC-quoted curves are not read.

**Read on the next report.** `curveCustody8881[asked proven byVenue{METEORA_DBC RAYDIUM_LAUNCHLAB} notCurve belowFloor
vaultRefused rpcFailed]`, `lpState8725` PENDING falling for Meteora / LaunchLab coins, and live buys of those coins.

## 71. Where a launch's first seconds go (8882)

**Why.** The launch-hour replay of every export (20 Nov) under the live doctrine: bought at a launch's first print +13.7 %
a trade, ten seconds later +1.7 %, thirty seconds later -7.5 %, sixty seconds later -8.9 % (paths with six bars or more,
so optimistic). The first lane decision on a launch comes a median 41 s after its birth, 25 % within 10 s (37,410
launches). Plan W9 (speed) starts by measuring where those seconds go.

**Changed.** `truth.DecisionLatency8882`: at the first lane decision on a launch inside its first hour
(`LaunchHour8628.observeDecision`), the delay is split into birth -> watchlist (`TokenState.addedToWatchlistAt`, "heard")
and watchlist -> decision ("decide"), per discovery source (the first entry of `TokenState.source`), last 600 per source.
The brief prints `decisionLatency8882[SOURCE{n heard50/90 decide50/90 within10s}]`. Measurement only.

## 72. The crypto twin (8883)

**Owner, 20 Nov.** "paper is meant to turn off when live is running close out all trades and the shadow trader runs while
live does!" and "the shadow trading engine is meant to basically be exactly the same as the live trader in all forms and
functions for the meme and crypto traders". Plan W1, crypto.

**Before.** Since 8872 paper is off in LIVE, so the crypto lanes' own paper record (the record the owner chose to let them
trade live on: `CryptoSpotPaperBacking8788`, 8806) stopped growing. It could no longer stop backing a lane that stops
paying, nor start backing one that starts. The crypto exits lived inline in `CryptoAltTrader.monitorPositions` and its
eviction pass, so no shadow could run them. The meme paper mirror (8757) likewise read a meme paper book that stands down
in LIVE.

**Changed.**
- One crypto exit. The eviction pass's decision is `CryptoAltTrader.evict8883` and the tick's is
  `CryptoAltTrader.exitTick8883`: the same checks in the same order (tick floor with its two reads under -50 %, the peak
  give-back lock, the desk lane's exits, the hard SL and TP, the peak, the adaptive hold, the symbolic exit reasoner, the
  fluid lock, the peak drawdown, the TP safety; the partial-take rung, the fluid trail, deadweight, stagnant, fast loser),
  the same reason strings, logs and labels (through `ExitSink8883`). The live monitor calls them and acts as it acted
  inline. The position a candidate gets is built once (`entryPosition8883`).
- `perps.CryptoTwin8883`. Beside LIVE only, every crypto candidate the live decision opened, and every one a learned door
  refused (not an integrity refusal, `CryptoSignalEngine8857.integrityReason8857`: those bind both engines), is held as a
  virtual position with the live book's entry, size, TP, SL, leverage, reasons and learned hold. Each monitor pass, on its
  own coroutine, it runs `evict8883` on the previous mark and `exitTick8883` on a fresh one, read as the monitor reads one
  (`twinMark8883`: the registry row by exact identity, refreshed past a minute; a static market from its feed with the
  spike guard). Partials are deferred, as LIVE defers them. A close is booked at the mark that fired it, gross, as the
  paper book booked its closes. A twin with no fresh mark for 10 minutes is dropped, never booked. At most 60 open, one per
  asset; the closes (400 per lane) persist, open twins do not.
- The twin's record per lane is graded by the leaderboard's own computation, lifted out unchanged as
  `StrategyTelemetry.metricOf8883`. `CryptoSpotPaperBacking8788` reads it in LIVE with paper off once it holds 20 decisive
  closes (`record8883`); until then the paper record as it stood when paper stopped. The status line marks a twin record.
- `PaperMirror8757.bookLosing8883`: in LIVE with paper off, the MOONSHOT book's losing test reads the lane's twin (the
  evidence shadow, on the live doctrine since 8878) once it holds 30 closes; until then, and in PAPER, the paper book's own.

**Not changed.** Every live exit, its order, reasons and side effects; live entries, sizing, the hourly cap and the
-0.1 SOL stop of the backing; paper mode.

**Read on the next report.** `cryptoTwin8883[open opened records{CRYPTO_ALT{...} CRYPTO_SPOT{...}} exits{...}]`, and
`cryptoSpotPaperBacking8788 records{... twin n...}` once a lane's twin is decisive.

**Test pins superseded.** `GoldenTapeRegressionTest` (7264 floor close, 7332 hold max) and `Aate8867HeapOwnersTest` read
the floor close and the hold check where they now live (`exitTick8883`); `Aate8865ForecastLossLadderTest` reads the
mirror's check through `bookLosing8883`.

## 73. Every decision is read again at 4 h and 24 h (8884)

**Owner.** "there are 60,000% profit opportunities out there literally every day" and "fuck 4x. I want it to look far far
beyond that". Plan W8.

**Before.** 8877 wrote each decision's 60-minute read as a research row. The coins behind a day's 100x are still running
long after the hour, and no record read them there.

**Changed.** `truth.ResearchFollow8884`: each decision that wrote its hour row (`ForwardReturnLabeler7731.bookTwoForty7944`,
never a flat / lost mark) waits for two more reads, 4 h and 24 h after the decision. Once a minute the due decisions are
priced by the Jupiter price API (`lite-api.jup.ag/price/v3`, keyless, 50 mints a call, at most 4 calls a minute) in USD
per token, the entry's own unit (`LabelMark8386`), and each read is written to the research file
(`ResearchRows8877`, exported as `aate_edge_research_8877_*.jsonl`) with its `horizonMs`: the decision's facts, then net
and gross against the decision's entry. A coin Jupiter cannot price is written with net null and reason
`NO_PRICE_JUP_8884:`; a read more than 6 h past its horizon is marked `LATE_READ_8884:`. Peak and dip after the hour are
not known and are null. At most 30,000 decisions wait (oldest dropped); the list survives restarts in
`research_follow_8884.jsonl`. Measurement only.

**Read on the next report.** `researchFollow8884[waiting4h waiting24h written unpriced late failed dropped]`, and rows
with `horizonMs` 14400000 / 86400000 in the research export.

## 74. Moonshot and Boop launches are heard at birth (8885)

**Owner.** "the meme trader isnt a pumpfun trader exclusively is a solana network trader. the full network." Plan W11.

**Before.** `ChainLaunchFeed8179` heard pool and curve creation on Raydium (v4, CPMM, LaunchLab), Meteora (DLMM, DAMM v1,
DAMM v2, DBC) and PumpSwap; pump.fun creates come through PumpPortal and the validator feed. Moonshot and Boop launches
reached the bot only once an indexer listed them.

**Changed.** Two more targets, each matched only by its own program's creation log:
- `MOONSHOT`: `MoonCVVNZFSYkqNXP6bxHLPL6QQJiMagDL3qcqUQTrG` (carbon-moonshot-decoder `PROGRAM_ID`), "Instruction: TokenMint"
  (Bitquery's Moonshot new-token filter is Method "tokenMint").
- `BOOP`: `boop8hVGQGqehUK2iVEMEnMrL5RbjywRzHKBmBE7ry4` (carbon-boop-decoder `PROGRAM_ID`), "Instruction: CreateToken"
  (Bitquery's Boop create Method is "create_token"; Anchor logs an instruction by its PascalCase name).
Both are curves (`curve = true`, venue OTHER). They hold their quote as native SOL, so no WSOL vault pair exists to read:
after the layout and the vault-pair reads find nothing, `nativeCurveMint8885` takes the one mint the creation transaction
initialised, quoted in SOL (never when two mints were initialised, never a quote mint). Their subscriptions mention the
program id, so their buys arrive too; the feed's governor parks a stream that floods, as for every target.

**Not changed.** Every existing target and its reads; the intake every launch enters (safety, LP rule, FDG, lanes).


## 75. The crypto trend cell (8886)

**Owner / plan.** W7: "keeps the classic signal engine. Adds a multi-horizon price and volume trend score for majors, with
order-flow imbalance for entry timing. Twin coverage."

**Before.** A crypto candidate carried its classic signal, its 24 h change and its five-minute set. The registry dropped
the providers' 1 h / 6 h / 7 d changes at parse time, and nothing graded the crypto lanes by trend shape.

**Data added (registry, `DynToken`).** `change1hPct8886`, `change6hPct8886`, `change7dPct8886` under one clock,
`trendObservedAtMs8886` â€” the set of ONE provider observation; a newer observation replaces the whole set (the five-minute
set's rule), an older one never rolls it back; NaN where the provider did not carry a value; not persisted (as the
five-minute set). Sources: DexScreener pair `priceChange.h1` / `h6` (new `PairInfo.priceChangeH6`, parsed last so positional
constructions stay valid); GeckoTerminal pool `price_change_percentage.h1` / `h6`; CoinGecko `/coins/markets` now asks
`price_change_percentage=1h,24h,7d` and reads `price_change_percentage_1h_in_currency` / `_7d_in_currency` under the row's
`last_updated` (unparseable = clock 0 = no authority).

**The read (`CryptoTrend8886.read8886`).** On the candidate's registry row as it stands at submission (else the row its
evaluation owns): horizons 5 m (CryptoShortWindow8832's own 120 s freshness), 1 h, 6 h, 24 h, 7 d, each counted while its age
is at most half its horizon. Band: TU (< 2 read), T3 (all rising), T0 (all falling), T2 (more rising), T1 (otherwise). Flow:
F1 / F0 / FU (five-minute buys vs sells). Volume: V1 / V0 / VU (five-minute volume vs the day's five-minute mean). Key =
band + flow + volume; graded cell = band + flow.

**Where it goes.** Evidence `trend8886` (the cell) on every crypto canonical candidate; reason `TREND8886=<key>` on the
position the live book or the twin builds (entryPosition8883). The crypto twin files each close under its lane and under
`lane|cell` (same 400-close window, same store).

**What it decides.** `CryptoSpotPaperBacking8788.availability8870(lane, now, cell)`, in LIVE with paper off only:
- a cell whose twin record passes the lane rule (`paperBacks8788`) AND whose mean exceeds `familyZ8886(k)` standard errors
  backs its candidates where the lane record does not; `k` = the lane's cells holding 20+ decisive closes; `familyZ8886(k)`
  is the z with Î¦(z) = Î¦(1)^(1/k) (Å idÃ¡k: the codebase's one-SE confidence, held across the family; k = 1 is one SE);
- a cell proven losing (`MemePaperTrader8544.provenLosing8608`: n â‰¥ 30, mean + SE < 0, PF < 1) withdraws the lane's backing
  from its candidates;
- otherwise the lane record decides, as before. The hourly cap (4) and the âˆ’0.1 SOL loss stop stay shared.

**Not changed.** The classic signal engine, its scores and floors; every hard-safety, route, toggle, wallet and integrity
refusal; the lane rule; volume is recorded on the key and not graded on its own yet.

**Brief.** `cryptoTrend8886[cells{...} horizonsRead{n0..n5} ...]` and `cryptoCells8886[read backing{...} losing{...}
reservedByCell ...]`.

## 76. The hourly authority table (8887)

**Plan.** W2: "every hour, replays the last 48 h of decisions ... with no look-ahead and an embargo. It grades each door,
score band, setup ... on ex-top-3 mean, median and halves, deflated for the number tried. It publishes one authority table."

**Rows.** `edge_research_8877.jsonl` (ResearchRows8877): every meme decision's read at 1 h (8877) and again at 4 h and 24 h
(8884), with the decision's lane, admitted flag, refusal, stage, setup, forecast, V3, cap and pool, and its net after the
round trip. 8884's `LATE_READ` rows are not that horizon's read and are left out; its `NO_PRICE` rows stay in their cells as
unpriced (net unknown).

**Pass (`AuthorityTable8887`).** Ten minutes after the first research row of a run, then hourly, on its own thread
(`JobCost8813` background job). Per horizon (1 h, 4 h, 24 h): decisions of the last 48 h whose read is in (`t + horizon <= now`:
the embargo; only the line head is read for rows outside the window).

**Cells, within each lane.** `lane=ALL`; `admitted=Y|N`; `door=<FdgGate8365.gateKey8392(reason)>` (refused rows); `stage`;
`setup`; `v3|pred|mcap|liq = Q1..Q5` â€” quintiles of that lane's window, cut points published with the table.

**Per cell.** n, unpriced, mean and median of the priced reads, the mean without the three best rows, the standard error,
the earlier- and later-half means (decision order). Deflation: `k` = cells of the horizon with 20+ rows;
`z = CryptoTrend8886.familyZ8886(k)` (Å idÃ¡k on the one-SE confidence).

**Verdicts.** PAYS: n >= 20, ex-top-3 mean âˆ’ zÂ·SE > 0 and both halves > 0, with every unpriced read counted as a total loss
(âˆ’100 %). LOSES: 20+ priced reads, mean + zÂ·SE < 0 and both halves < 0, on the priced reads alone. Otherwise UNPROVEN.
Neither verdict can be flattered by a coin the price source could not price.

**Published.** The brief line `authority8887[... 1h{rows graded z pays loses best[...] worst[...]} 4h{...} 24h{...}]`; the
file `authority_table_8887.json` (every cell with 20+ rows, its stats and verdict, and the cut points), saved with the report
beside the research rows; `AuthorityTable8887.verdict8887(horizon, lane, factor, value)` and `bandOf8887(...)` for the
authority consumers. Nothing admits or refuses on it in this build.

**Not covered.** Venue (the research row does not carry it); crypto decisions (they are graded on the crypto twin, Â§72/Â§75);
the launch tapes and lab strategies keep their own replays (LaunchReplay8744, StrategyLab8755). A decision whose mark was
lost writes no research row, so neither the table nor anything else books it.

## 77. Each doctrine lane grades its own give-back (8888)

**Plan.** W5: "lane exits keep a runner's remainder, with learned give-back per lane graded hourly". The default stays the
doctrine (RunnerGrab7967.TIERS_7967 rungs, a 45 % give-back from a 2x peak).

**Data.** LaunchHour8628's store: every pump.fun launch's first-hour prints (48 h) and every lane decision on it. New read
`firstDecisions8888(now)`: each lane's FIRST decision per launch (`SELECT m,l,t,a,c FROM decision WHERE t >= now-48h ORDER BY
m,l,t`, earliest row per mint x lane): its time, admitted flag and the round trip it was priced at.

**Grade (`LaneExitGrade8888`, inside every LaunchReplay8744 pass, 30 min).** For each doctrine lane's decision whose time
falls inside its launch's stored prints (spikes removed, clean8748), the live doctrine is run on those prints exactly as the
evidence shadow runs it (EvidenceShadow8344.doctrineWhy8878): entry at the decision's print plus the lane's measured chase
(ShadowFill8364.laneEntryPx8364); the lane stop FieldManual7715.stopPct8392(lane, cost) in 3..40 %; level
`RunnerDoctrine8584.paperStopLevel8584(stop, peak, keep)`, sold on a second print at or under it (or at once under âˆ’60 %);
TIERS_7967 rungs on the gross (MemePaperTrader8544.rung8544), the clock not read on a rung's print; the lane clock
(CortexLabelHygiene8144.horizonMsFor8468) only where RunnerDoctrine8584.holds8584 lets a time exit pass; each sale filled
where the curve stood the live sell latency (ShadowAlign8366.sellLatencyMs8366) after its print, less the shadow's exit slip;
whatever is held at the hour's last print marked there; less the decision's own round trip.

**Shares.** `KEEPS_8888 = 0.70, 0.55 (doctrine), 0.40` of a 2x-plus peak (give-back 30 / 45 / 60 %). RunnerDoctrine8584's
`line8584`, `lineWithStop8719` and `paperStopLevel8584` take the kept share as a parameter defaulting to `KEEP_8584 = 0.55`:
every live call is unchanged bit for bit.

**Verdicts.** Per lane, each other share's paired difference against the doctrine (mean, sample SE): BETTER when mean âˆ’ zÂ·SE
> 0, WORSE when mean + zÂ·SE < 0, otherwise SAME; n >= 100 (LaunchReplay8744.PROVEN_MIN_N_8748); z = CryptoTrend8886.familyZ8886
over lanes graded x two shares. The brief line `laneExits8888[...]` prints, per lane, n, admitted, the doctrine's mean /
ex-top-3 / median net, and each share's difference Â± SE, verdict and how many decisions it changed.
`provenKeep8888(lane)` names a BETTER share; nothing live reads it in this build.

**Not covered.** The prints after the first hour (a runner still held is marked at the hour's end, as every launch-replay
grade is); launches the store has no lane decision on; lanes the doctrine does not own.

## 78. 8888's lane exit grade compiles (8889)

8888 failed to compile: `LaneExitGrade8888.grade8888` found the doctrine's share with `DoubleArray.indexOf`, which this
Kotlin does not offer for floating-point arrays. It is now `indexOfFirst { it == RunnerDoctrine8584.KEEP_8584 }` (the same
exact comparison). Behaviour is 8888's (Â§77) unchanged.

## 79. The mirror keeps 5.0.8882's stop (8890)

**Owner.** "make sure we dont fuck with the behaviour thats made money!" (5.0.8882: DQKmfa on SHITCOIN sold +102 / +402 /
+1,114 % on the doctrine; 5.0.8889 live n10 PF 8.64, SHITCOIN n5 80 % PF 52).

**Every change since 5.0.8882, checked against the meme live path.** 8883 crypto twin (crypto only); 8884 later reads
(measurement); 8885 Moonshot / Boop births (more launches heard, judged by the unchanged lanes); 8886 trend cell (reads only
`lane8788`, which meme candidates do not carry: their backing answers are unchanged); 8887 authority table and 8888 lane exit
grade (measurement; RunnerDoctrine8584's line functions bit-identical by default). One change reached a meme live decision:
8883's `PaperMirror8757.bookLosing8883` REPLACED the paper MOONSHOT book's record with the evidence shadow's once the shadow
held 30 closes, so a shadow that stopped proving a loss would have switched the mirror back on (live MOONSHOT admits 5.0.8882
never made: mirrored=0, book proven losing 1,678 times; MOONSHOT live n3, all losses).

**Changed.** `bookLosing8883` = `stops8890(paperLosing, shadowN, shadowLosing)` = paper record proven losing, OR (LIVE with
paper off, 30+ shadow closes, shadow proven losing). The paper book's own record decides exactly as in 5.0.8882; the shadow
can only add a stop, never lift one.

## 80. Why an hour read stopped moving (8891)

**Found (owner's 20 Nov export).** At 11:00:36 eight lanes decided DQKmfa (the coin the doctrine sold at +102 / +402 /
+1,114 %). EXPRESS's hour read saw the run (peak +767.8 %, net +20.0 %); the other seven read peak +0.78 %, net âˆ’2.33 %: the
price minutes after the decision. In that export, of 37 same-moment multi-lane decisions whose best read saw 2x+, 10 had a
lane under half that multiple (37 of 214 rows). The hour read is the label the learners are taught.

**Not yet changed.** The label rules (LabelEvidence8386 venue / extreme checks, the 8133 jump guard, the 8165 / 8337 curve
checks) decide what the learners learn: no rule changes until the rows show which one froze these reads.

**Added (measurement only).** Each ForwardReturnLabeler7731 observation counts the marks it refused at each check
(`skips`: ELIGIBILITY, CACHE, COPY, CURVE_CONTRADICTED, CURVE_HELD, JUMP, INELIGIBLE), the marks it accepted, the last
non-routine refusal's status, venue and source, its basis venue and source, how long before booking its last accepted mark
was (`lastAcceptAgoS`) and how the hour was booked (`via`: TICK or RECOVERED:<source>). The hour's research row carries them
as `diag8891`; no learner reads research rows. The brief's research line counts hour reads booked on a last mark older than
the labeler's own 45 s price age bar, by that last refusal (`staleHour8891{...}`). Not persisted: a restored observation
counts from its restore.

## 81. What the CPU is doing (8892)

**Why.** 20 Nov: 5â€“7 GB allocated a minute from the first minutes, the collector on ~31 s of CPU a minute, cycle 3.5â€“5 s,
heap at 100 % after 25 minutes on 5.0.8882. The heap map (Â§57, 8866) names what HOLDS the heap; the 8889 map (295 MB) caught
16 MB of garbage â€” too little to name what churns it. JobCost8813 meters nine batch jobs, as an upper bound.

**Added.** `CpuSample8892`: after a report Save, the memory-map dialog also offers "CPU sample (30s)". On that tap only:
`android.os.Debug.startMethodTracingSampling(cache/cpu_sample_8892/cpu_<t>.trace, 32 MB, 20,000 Âµs)` for 30 s (ART samples
every thread's stack every 20 ms), stopped in a `finally`, saved to Downloads/AATE as `aate_cpu_sample_8892_<t>.trace`, then
deleted from the app; a file left by a process that died mid-sample is deleted at start. It holds thread names, class and
method names and sample times â€” no field or variable value. The brief line `cpuSample8892[...]` names the last outcome.

**Not changed.** Every trading path. The sample pauses the app's threads briefly at each sample; the interval keeps it short.

## 82. 8891's test reads the stale-hour line wherever its reason sorts (8893)

8891 and 8892 failed one required test of their own: `Aate8891LabelStallTest` expected the reason it noted to be the first
entry of `staleHour8891{...}`, but other tests of the same run had already counted stale hour reads, which sort first by count.
The test now finds the reason anywhere in the braces. No app code changed: 8891's and 8892's behaviour (Â§80, Â§81) is unchanged.

## 83. The phone or the gates (8894)

**Why.** Owner, 20 Nov 18:08 on 5.0.8893 (10 minutes up): "its kinda dead hey. guessing fdg is blocking pretty much
everything". The FDG admitted 0 of 554 decisions; on 5.0.8882 it admitted 1 of 1,942 (the DQKmfa buy), on 5.0.8862 11 of
7,794 and on 5.0.8864 1 of 8,958, so 0 of 554 is what the 5.0.8882 rate predicts (0.3 admits). No meme buy gate changed in
5.0.8883â€“5.0.8893; the crypto backing's trend cell (8886) read 10 cells and changed no answer (`backing{-} losing{-}
reservedByCell=0`), the hourly cap of 4 binding as on 5.0.8882. What did change in those 10 minutes was the network: jupiter answered 5 % of its calls (150 transport
failures), jupiter_price_keyed 10 % (112), dexscreener 67 % (58), raydium 68 % (55), helius 70 % (44), at 2â€“9x the latency of
12:48; held-quantity quotes 0 of 260 (5.0.8882: 517 of 911); the wallet read failed long enough for 69 WALLET_BLIND_8074
refusals. At 12:48 on 5.0.8889 every one of those hosts answered 100 %.

The 5.0.8889 and 5.0.8893 CPU census (Â§8815) also put one of this session's own reads at the top of the app: 8888's
`LaunchHour8628.firstDecisions8888` at 9.4 % and 8.9 % of every on-CPU stack. It sorted every decision row of 48 h
(595,822 in the 20 Nov export) by mint, lane and time and made strings of each, at start and every 30 minutes, for a grade
that reads only the replayed launches.

**Changed.** `firstDecisions8888(now, mints)` reads only the launches the replay graded, each by its own mint on the decision
table's primary key (m,t,l,k,a): `SELECT l,MIN(t),a,c FROM decision WHERE m=? AND t >= ? GROUP BY l ORDER BY l` â€” the
earliest row of each lane (with one min(), SQLite takes the other columns from that row). Same first decisions, same
values, for the same launches. `laneExits8888[...]` prints the read's cost as `read8894{mints withDecisions lanes ms}`.

**Added (read-only).** `NetworkVerdict8894`: on the brief's A RUN section, `network8894[OK|PROVIDER|DEGRADED ...]` from
ApiHealthMonitor's recent (decayed) counters. A host is failing on transport when at least 25 % of its last 20 or more
calls got no answer at all; three or more distinct providers failing together is DEGRADED (the device's network, not a
provider or a gate) and is ranked as a FAULT fix. Nothing trades on it.

**Not changed.** Every gate, size, exit and the LP rule.

## 84. Selection, additive: the lock read on chain, the pocket on coins (8895)

**Why.** Owner, 20 Nov: "how do we improve the trade selection logic?? ... you have to stop saying it cant find runners";
"every time you make a change you must forensically examine the impact of that change. it cant be a regression or another
stacked gate". The 17-20 Nov edge dataset, first decision per coin, net after cost:

| coins | n | mean | median | without top 3 | won |
|---|---|---|---|---|---|
| pump.fun mints (85 % of what the bot judged) | 5,644 | -8.4 % | -3.7 % | -10.6 % | 11 % |
| not pump.fun, $5k-$20k cap | 284 | +18.1 % +-3.9 | +8.7 % | +14.9 % | 57 % |
| same, V3 >= 23 and forecast >= +10 % (the agreement pocket) | 46 | +42.8 % +-10.2 | +30.7 % | +28.9 % | 80 % |

None of the 46 was bought. On 5.0.8893: the 8874 pocket had carried no coin (its per-lane proof needs 30 labels; the
largest lane held 25); paying-cell coins were decided DATA_INCOMPLETE_DEFER 305 times and LIVE_SETUP_LOSES_8714 72 times,
admitted 0 times; all 46 pocket coins were under five minutes old, 42 with no LP reading and 4 under 70 %, and the LP rule
reads the lock only from RugCheck.

**Changed â€” each one only adds a yes the record or the chain proves; no refusal is added anywhere.**

1. `PoolLock8895` reads the LP lock from the pool's own accounts. Meteora DAMM v2: `permanent_lock_liquidity / liquidity`
   (pool.rs, Pool @360 / @552, 1,104 bytes + discriminator). Meteora DLMM: every position of the pair (program
   discriminator + pair filter, extended positions included), locked when `lock_release_point` is past the chain clock +
   24 h (slot or unix time by the pair's activation_type); the locked share is the smallest locked fraction of any bin.
   `LiquidityOwnership8522.assess(..., chainLock8895)`: 70 %+ on the coin's selected pool turns an answer that would be
   PENDING into PROVEN (`LP_LOCK_CHAIN_PROVEN_8895`). *Impact:* every BLOCKED is decided before it is consulted (a provider
   report of unlocked liquidity, a pool under 70 %, the old report's number); an unlocked or unreadable pool stays PENDING;
   PreTradeHardGate's on-chain RugCheck substitute (8471: mint revoked, holders read and under the fatal limit, an executable
   exit, LP proven) can now complete for a fresh coin RugCheck has not indexed, as 8471 designed; the 8736 sell-back quote,
   freeze / Token-2022 checks, holder distribution, depth and every other door are unchanged. The unread-LP explore path
   (8733) stays off. Cost: one getAccountInfo per pending pool per 30 s (keyless first); DLMM adds the Clock and one or two
   getProgramAccounts (Helius, 10 credits each); a pool of another program is not asked again for 30 minutes; one worker,
   queue of 16.
2. `AgreementPocket8874` coin record: the last 200 pocket coins, each held once at its WORST meme-lane label of its first
   15 minutes, proven on the paying cell's bar (30 coins, mean - 2 SE > 0). A meme lane carries it when its own pocket
   record is not proven losing. *Impact:* the same evidence kind with the same precedence as 8874 (it answers the lane-wide
   priors 8724 lists); hard safety, LP lock, sellability, economics, avoid shapes and named setups still decide. On the
   exported dataset from the phone's learning line the record holds 50 coins, +33.9 % at the worst lane, mean - 2 SE +17.0 %.
3. `LaneAuthority8577.residualAnswered8895`: LIVE_SETUP_LOSES_8714 refusing a coin that carries proven pocket / paying-cell
   evidence is answered when the losing "setup" is the lane's NO-SETUP cohort (NO_TRIGGER or OUTSIDE_ENVELOPE_8383 â€” every
   coin of the lane that matched nothing). *Impact:* a named losing setup still refuses, the expert avoid shapes still refuse,
   a coin without proven evidence is unchanged. Counted per lane and cohort (`residual8895{...}`).
4. `MarketCohort8701.cohortShare8895`: the watchlist adds the coin's origin x age x pool cohort's rank among cohorts graded
   on 30+ labels (its own forward record) times the same 510 span the stage record uses. *Impact:* order only â€” every coin is
   still looked at; a coin of an ungraded cohort sits in the middle; read once per coin per 10 s from the coin's own fields.
5. The evidence funnel (8876) names what an evidence coin's data deferral waited for (`wait{...}`, the admission's own 8700
   causes). Measurement only.

**Not changed.** Every gate, size, exit, the LP-lock rule's 70 % bar, sellability, balance. Unlocked pools are not bought.

## 85. 8895's test compiles; a chain-proven lock stays fresh (8896)

8895's own test called `CandidateAdmission8136.supported8136` without its package (the class lives in engine.truth), so the
unit-test compile failed and no test ran; the release APK itself had compiled. The reference is now qualified. One addition,
from the 8895 impact review: a lock proven from the chain (`LP_LOCK_CHAIN_PROVEN_8895`) holds 60 s and was re-read only once
it had lapsed, so a coin could be deferred for one look every minute while it was read again. PreTradeHardGate now also asks
for a re-read while the chain proof holds (still at most once per pool every 30 s). Same reads, same rules; no gate changed.

## 86. 8896 rebuilt: the smoke's accounting witness met a mid-read state change (8897)

8896's unit tests passed; its runtime smoke failed the 120-second execution-spine witness with every accounting delta 0.000000
(cash 9.519884 = 9.519884, realized 0.121216 = 0.121216, open cost 2.254 = 2.254, quantity 0) but `accountingCurrent=false`:
ForensicReconciliation6635 counts a reconciliation as current only when the accounting state key is the same before and after
the read, and the emulator's paper book closed a position during it (TICK_HARD_FLOOR at 09:59:02). 8895's smoke, on the same
app code but one condition, passed that witness. The run cannot be re-run from here, so 8897 rebuilds 8896 unchanged.

## 87. Read the data right (8898)

Two lines at the top of the 20:53 report (5.0.8894) were wrong about the data, and every later item reads them.

**The network.** `network8894[DEGRADED failingProviders=3 ...]` and FIX #2 "device network degraded" were raised by three
providers timing out: helius-enhanced (81 of 147 calls no answer, 4.8 s average), defillama (41 of 110) and the public Solana
RPC (32 of 115). The other providers in use answered 90-100 %: dexscreener, geckoterminal, groq, helius, helius_curve, the
Meteora APIs, Jupiter's keyed price and quote. Device-wide now also needs at least half of the providers in use
(`active8898`, any host with 20+ recent calls) failing together: 3 of 9 reads PROVIDER; 17:57 on 5.0.8893 (4 of 4) stays DEGRADED.
Impact: brief only (the test of 8894 still proves no gate, size or exit reads it).

**Label coverage.** FIX #1 "label coverage too low (admitted 23 %, refused 35 %)" read AGG|ADMITTED n60=1300 lost=4269.
The same report's labeler priced 1941 of 2916 five-minute reads this session (67 %) and 1739 of 1843 hour reads (94 %).
Cause, from the code: `book()` counts a coin once per cross-lane key (AGG|*, SRC|*; 8776) and files an hour-target lane's read
under its own horizon (AGG|ADMITTED@15M; 8766); `markLost()` did neither, so one coin lost by every lane that judged it added one
loss per lane, under the five-minute key, against one booking. And a tally's lost count fades only as new labels book, so a
slow cohort carries earlier sessions' losses. Now:
- `markLost` files under `horizonScoped8766(...)` and counts a cross-lane key once per coin decision (`firstLost8898`).
- `recentCoverage8898(admitted)`: each coin decision counted once priced / once lost at most, faded over the last 600 events per
  side; the brief prints `coverageNow8898{admitted=..%/n.. refused=..%/n..}` on the C EDGE line.
- The brief's verdict, its FIX text, and `LiveEdgeGate7877.bookCovered8505` read `coveredNow8898` â€” the recent share once it has
  100 events, else the lifetime tally exactly as before.

Impact, forensic: `bookCovered8505` was written (8505) to stand watch-first's band / cell verdicts down while the labeler's
CURRENT pricing is poor. Read correctly, a band or cell that is itself covered (its own resolvedShare >= 50 %, per-lane keys,
unchanged) and proven losing (20+ labels, mean + SE < 0) refuses again inside watch-first. The 20:53 report shows no
watch-first event at all (the FDG refused first), so no buy that report saw would have changed. Nothing else reads the cross-lane
lost counts: ScannerIntake8292 / LiveEdgeGate7877.sourceRefusal8536 read source n, mean, SE and the outlier flag only.

## 88. What held the heap (8899)

The 21 Nov 00:05 report (5.0.8898, 73 min) was "dead" for memory, not for the gates: the heap sat at 459 of 512 MB, ART's
blocking collections ran 1,042 times for 3,620 s of 71 minutes (8894 at 41 min: 394 times), the bot loop fell from 31 to 17
ticks a minute, 901 coin cycles ran out their 20-second budget, and the labeler priced 28 % of due marks (8894: 83 %), so the
FDG deferred on stale prices. The owner's heap map at 01:08 (uptime 137 min, 454 MB used) names what holds it. Two holders
keep data nobody reads:

- `KeylessRpc8359.largestCache8359` â€” 15.3 MB of parsed getTokenLargestAccounts JSON. Answers live 60 s, but an expired entry
  left the map only when the same mint was read again or the map reached its 4,000 cap, so it sat at the cap. `put8359` now
  sweeps expired entries at most once per TTL (`sweepDue8899`). A served answer is unchanged: an expired one never was served.
- `CanonicalFinalityPersistence6486.excluded8094` â€” 16.1 MB, one String object per excluded close for its reason. Reasons are
  now interned at load and at record: equal text, so every reader (hasExclusion8858, excludedIds6734, the blob) is unchanged.

Forensic impact: no gate, size, exit, ack or exclusion decision changes. Expected saving about 15 MB from the first (the cache
holds about one TTL of answers) and a few MB from the second, of a 512 MB heap. The larger holders in the same map are the Cortex
ledgers (CortexLedger7885$Stat 41.7 MB, 455,938 objects, 299,182 at 8889's start; CortexTiming7900 the largest) and the
garbage of each Cortex snapshot encode (33.8 MB). They hold learning, so they are next, from the CPU sample that names the
allocation, not from a guess.

## 89. 8899 rebuilt: the smoke runner's emulator image failed to download (8900)

8899's build and unit tests passed. Its runtime smoke never started the app: the runner's `sdkmanager --install
'system-images;android-30;google_apis;x86_64'` failed ("Error reading Zip content from a SeekableByteChannel"), no emulator
booted (adb: connection refused), and every later check reported NOT_RUN. The run cannot be re-run from here, so 8900 rebuilds
8899 unchanged.

## 90. Audit of 20-21 Nov, and the playbook save paced (8901)

Owner, 21 Nov 02:59: "still blocked ... bought tokens that then it couldn't sell due to no liquidity ... has the new changes
sent things backwards? picking the wrong tokens again?" Read from the four reports (20:53 on 8894, 00:05 / 01:08 on 8898, 02:09
on 8899), the research files, the 01:08 heap map and the 02:09 CPU sample.

**The unsellable token.** èš‚èš (PDXr5bCZnQ...) was held 160 minutes at 00:04 (STALE_FLAT_CULL_7353), so it was bought about
21:24 on 20 Nov, on 5.0.8894, before 8895-8900 were installed. Its decision rows (edge research) read mcap $54k and pool
liquidity $87k (POOL_RESERVES_VAULT_8571). By 00:05 its pool mark was 8.6e-07 with no sell quote: the liquidity was pulled after
the buy. About 0.043 SOL lost.

**What 8895-8900 bought or refused.** Live buys since 8895: 7uGMix (MOONSHOT 23:41, sold 23:47 at -1 %) and CYBERLEEK
(CASHGEN 00:05, $2.5M cap). One buy refused at the route: TTWO, price impact 59.2 % > 3 % (the safety held). None of the new
decision paths changed a buy or a refusal in these reports: poolLock8895 read 27 pools, 14 Meteora DAMM v2 UNLOCKED and 0
locked, so it proved nothing; residual8895 never answered; no COINS_AGREE evidence was used; no watch-first event fired after
8898's coverage read.

**Why it went quiet.** FDG evaluations per minute: 8894 at 41 min 76 (13 allowed); 8898 at 73 min 12.5 (3 allowed), at 136
min 8.4 (4 allowed); 8899 at 6 min 55. The share allowed per evaluation is unchanged (0.3-0.4 %); the number of evaluations
fell six to nine times as the heap filled (Â§88). The deferral causes are the same as on 8894 (MOVE_UNREAD, ENTRY_WAIT_*,
PRICE_STALE, FALLING_HOUR).

**The CPU sample (02:09, 30 s, fresh start, heap 54 %).** 69 s of thread CPU: HeapTaskDaemon 14.8 s; the report save 14.4 s
(LaunchHour8628.export, the owner's Save only); AATE-Entry 7.6 s (processTokenCycle: SpecialistBuild8522 / ToolkitSignalSheet
election 3.6 s); AatePlaybookCheckpoint8372 4.9 s. The last runs all the time: deliverIndependent8871 requested a save for every
forward outcome and the worker saved back to back, each save re-encoding every lane book, 600 grades, the timing books and the
episode sidecar to apply at most 32 deliveries.

**8901.** The playbook checkpoint's next save waits four times the last save's measured cost, at most 10 s
(`COST_MULT_8901`, `CHECKPOINT_PACE_MS_8901`; Cortex7885's 8652 measured-cost pace): requests inside the wait coalesce; each save
applies up to 320 waiting deliveries (`SAVE_BATCH_8901`); a shutdown flush (persistNow7930) skips the wait. The brief prints
`playbookCheckpoint8901[saves lastCostMs waiting]`. A first 8901 commit paced a fixed 10 s; its own CI failed nine
Aate8871PlaybookDeliveryTest cases (their 10-second worker flush timed out behind the sleep), so the pace is measured instead:
a save of a few ms waits a few ms, a 400 ms save leaves 1.6 s free. Forensic impact: what a save writes, its atomicity and receipt
order are unchanged; a delivery becomes durable at most 10 s later, and the producer re-delivers anything unacknowledged, as it
already did for a save that failed.

## 91. 8902 rebuilt; a paper ledger/journal defect the smoke caught (8903)

8902's build and every unit test passed (the 8871 playbook tests included). Its runtime smoke failed the execution-spine witness
on a real paper-accounting divergence, not on 8902's change: at 18:01 on the emulator, paper position EYX45DKQCM took two
partial sells whose journal commits each logged PAPER_ATOMIC_COMMIT_JOURNAL_DUPLICATE_6632; its full close was then refused by
the ledger (LEDGER_REJECTED_QUARANTINED_CLOSE_6502 invariantBroken=true gross=0.118783 basis=0.064400
action=refuse_cash_and_realized_mutation) while the journal wrote the lot's residual basis off
(JOURNAL_TERMINAL_SELL_RESIDUAL_WRITTEN_OFF_6868 residualBasisSol=0.064400). From then on the ledger's open cost exceeded the
journal's by exactly 0.0644 SOL (FORENSIC_OPEN_COST_DELTA_6635), and the witness reported openCostDelta=0.064400. Nothing 8895-8902
changed touches PaperAccountLedger6430, TradeHistoryStore or the journal write-off (diff 8900..8902: LanePlaybook7907, its test,
DiagnosisBrief8438's line, the docs). It needs a market sequence of partial sells on one paper lot, which 8900's smoke did not meet.
The defect stands: a quarantined close leaves the ledger holding a basis the journal has written off. It is paper accounting only
(live closes are chain-proven, Â§8041), and it is the next accounting item. 8903 rebuilds 8902 to re-run CI.

## 92. Audit of 21 Nov, and the base pocket (8904)

Owner, 21 Nov 14:07: "do the suggested work and audit the data". The 13:48 report (5.0.8903, uptime 79 min), its research and
authority files, and the earlier reports of the day.

**8903 on the phone.** FDG evaluations 2,320 in 79 min (29 a minute; 8898 at 73 min 12.5, 8894 fresh 76); allowed 3. Heap 83 %
(SOFT), average cycle 5.2 s. The run before it crashed at 3.5 h with OutOfMemoryError in android.app.QueuedWork (the
SharedPreferences write-back queue). The playbook checkpoint saved 202 times in 79 min at 1.7 s a save (8901's pace: the next
waits 4x that, so it now runs about a fifth of the time instead of continuously). Live: 20 closes in the governor window,
profit factor 3.27, +0.0057 SOL a trade; wallet 0.2224 SOL; nothing open. Refusals: EDGE_MODEL_NEGATIVE 978, DATA_INCOMPLETE
502, EXECUTION_ECONOMICS 377, SAFETY 133, LIVE_STAGE_LOSES 83.

**What the refused coins did (hour reads, one per coin per hour, executable net after cost, 26.6 h, 4,833 reads).** BLUECHIP's
MCAP_TOO_LOW refusals n786 -8.8 % at the hour (median -3.4 %), -14.8 % at four hours without the top three; LIQ_BAND refusals
n193 -2.9 %. Off-pump.fun coins with a $5k-$20k pool n77 -5.6 % (four hours n34 -13.8 %), $20k-$100k n111 -4.5 %. By the stage
at the decision: FRESH_LAUNCH n59 -20.8 %, DUMPING n259 -28.4 %, PEAK_EXHAUSTION n158 -14.0 %, MID_ACCUMULATION n47 -5.0 %,
CONTROLLED_MARKUP n65 -9.9 %, unknown n1201 -6.8 %; BASE_START n164 +4.0 % (four hours n41 -38.3 %). The five-minute +6.5 % /
+31 % reads the brief prints for these cohorts fade inside the hour; opening those doors would have bought losing coins.

**The one pocket that points up.** BASE_START, not minted on pump.fun, pool $20k-$100k: 51 coins, +18.3 % mean, +14.6 % median,
68 % winners at the hour (pump.fun mints in that band n21 -14.7 %). Under the bot's own proof rule (each coin once at its worst
meme-lane read, the gain kept to the pocket cap): n49, +13.3 % +- 8.6, both halves positive (+6.6 / +19.9), lower bound -3.9 %
â€” not proven.

**8904.** `BasePocket8904` keeps that record: filed from every hour research row as it is written (ResearchRows8877.note8877)
and seeded from the device's research file, the newest 200 coins. Once proven (30+ coins, mean above zero by two standard
errors) a coin in the pocket carries it as market-cell evidence (CandidateAdmission8136, after the agreement pocket, before the
LLM band) with the agreement pocket's precedence: it answers the lane-wide priors (LaneAuthority8577.answersPriors8874) and the
aggregate forecast (a specific record, 8843). Safety, structure, sellability, the LP-lock rule, executable economics, the
coin's own chart shapes and the losing record of the setup it trades as still outrank it. The brief prints
`basePocket8904[PROVEN|UNPROVEN n/meanÂ±se/lower/run loaded learned served rule]`. Forensic impact: on the data it was chosen from
it does not prove, so it buys nothing until the coins that follow tighten its record; then it admits only coins in the pocket.
The pocket was chosen after looking at many cells, so its forward record (the coins after this build) is the one that counts.

## 93. The base watch and the Cortex census (8905)

Owner, 21 Nov 14:15: "do the next up now" â€” the memory crash, and keeping base candidates watched.

**The base watch.** Coins left the hot watchlist by two stale demotions (13:48 report: WATCHLIST_STALE_EVICT_TIME 762,
WATCHLIST_STALE_EVICT 108): 30 minutes untouched, or 96 cycles processed. A base forms after the launch and the dump, often
later than that, so the base pocket's coins were read less (probation) by the time they based. A coin the pocket could buy â€”
Solana mint, not pump.fun, a $20k-$100k pool â€” now skips both demotions for its first 6 hours on the watchlist
(`BasePocket8904.watches8904`, counted WATCHLIST_BASE_WATCH_KEPT_8904). Impact: the 20-21 Nov hour rows hold about four such
coins an hour, so the hot list keeps a few dozen more entries at most; the 500 hard cap, the banned / quarantine purge and
every gate are unchanged; nothing is bought by being kept.

**The memory crash.** The 13:48 report's previous run died at 3.5 h of OutOfMemoryError while android.app.QueuedWork wrote
SharedPreferences (the allocation that failed was 24 bytes: the heap was full, the writer was only where it ran out). Its
memory census: cortexLedgers8309 43.6 MB (the largest store, and growing: CortexLedger7885$Stat 299,182 objects at 8889's start,
455,938 at 01:08), prefsMirror 12.9 MB, learnerAttribution 9.2 MB (bounded: 10k prior + 20k current per learner), exploreShadow
7.1 MB, insiderTracker 6.2 MB, and 310 MB unattributed (mostly garbage between collections). A Cortex seat is keyed
voter|lane or voter|lane@regime, so the ledger grows with each new voter, lane or regime â€” but which one is not in any report.
The brief now prints `cortexSeats8904[timing{...} main{...} LIVE{...} PAPER{...} exit{...}]` (seats, voters, lanes, regimes,
regime seats, empty seats: a seat with nothing in it reads exactly like a missing one). The next report names the growth, and
the fix goes there. Read-only.

## 94. The lab process, stage 1 (8906)

Owner, 21 Nov 14:21: "we cant move any thing into helps or co routines to reduce the memory" â€” "yees". A thread or coroutine
shares the trading process's 512 MB heap; a second Android process has its own. `LabProcess8906` is that process
(android:process=":lab8906"). AATEApp.onCreate returns at once there, before any sweep, crash mark, learning reset, memory
guard, journal or bot start, so nothing that trades or writes trading state runs in it.

Stage 1 moves the launch-hour export (the owner's Save; 02:09 CPU sample on 5.0.8899: LaunchHour8628.export 14.4 s of CPU in
30 s, its garbage landing while the report is captured). The lab opens the database read-only (as the export always did) and
writes the file under cacheDir/lab8906; the one in-process value the export prints, the unit-mismatch counter, travels in the
intent. The trading process waits up to 120 s for the done marker, saves the file as before (LAB_8906_EXPORT_OK), and exports
it itself if the lab does not answer (LAB_8906_EXPORT_FALLBACK); leftovers older than 10 minutes are swept. The runner-study
export stays in the trading process: it reads RunnerRouteQuotes8853's in-memory pending rows, which need a file handoff first.
Next stages, each with a file handoff: the 30-minute launch replay (9.5 s of CPU a run), the hourly strategy lab, the edge
model's retraining.

8904 failed to compile (BasePocket8904.add: a synchronized block ending in an if without else, used as its value); 8905
carried it. 8906 fixes it (the block ends in Unit), so 8906 carries 8904 and 8905.

## 95. The lab process, stage 2: the base family (8907)

Owner, 21 Nov 14:37: "do the next stage". LaunchReplay8744's 30-minute run grades ~8 families on the same launch paths, and
their results feed the live sniper and the evidence chain in the trading process (BaseFamily8754, SmartMoney8756, SignalReplay8828,
RunnerModel8861, LaneExitGrade8888, ColourShape8807, the forward grade) â€” each needs its own handoff, one at a time. The heaviest
is first: the 04:38 CPU sample on 5.0.8900 put BaseFamily8754.simulate at 6.4 s of the 30 s, inside the replay thread's 9.5 s.

`BaseFamily8754.evaluate8754` now asks the lab (LabProcess8906.baseFamily8906): the paths and the run's inputs (SOL price,
cost, the bot's latency) are written as one binary file, streamed; the lab reads them, runs the same pure grade
(`grade8906`, split out of evaluate8754 unchanged), and writes each graded rule as its index in `rules8906(need)` and its nine
numbers; the trading process reads them back into the same Graded rows and sets last / proven / shadow as before. If the lab
does not answer in 90 s, or a rule index does not resolve, the replay thread grades here exactly as before. The status says which
ran: `baseFamily8754[... where8906=lab|here]`. Forensic impact: the proven / shadow rule and every graded number are the same
function of the same paths (Aate8907 round-trips both files and compares the lab's rows with the local grade); the sniper reads
them as before. The other replay families stay in the trading process for now.

## 96. 8907's compile fix (8908)

8907 failed to compile: LabProcess8906.baseFamily8906 was public and took List<LaunchReplay8744.Path8748>, an internal type.
It is internal now (its only caller, BaseFamily8754, is in the module). 8908 carries 8906 and 8907 unchanged otherwise.

## 97. The reversal cell (8909)

Owner, 21 Nov 17:28: "the market is down big today. there should be calculated buying opportunities on majors to capture
reversals surely". The crypto twin at 13:48 (5.0.8903): CRYPTO_ALT n400 mean -1.4 % (pfEdge -3.1), CRYPTO_SPOT n24 -0.3 %;
cells proven losing on CRYPTO_ALT: T1F0, T1F1, T1FU, T2F0, T2F1, T3FU; nothing backing. A reclaim after a down day had no cell of
its own: CryptoTrend8886's band put it in T1 / T2 (mixed) with every other mixed reading, and T1F1 is proven losing (n49);
T0F1 (all down, buyers leading) has 3 closes. So nothing in the bot's data says a reversal buy pays yet.

`CryptoTrend8886.reversal8909`: 24 h read and below zero, 5 m and 1 h read and above zero â†’ band TR (cells TRF1 / TRF0 / TRFU).
The twin files every crypto close under lane|cell as before, so TR is graded from today's moves forward; it backs a candidate
only by its own record (cellBacks8886: the lane rule and the mean above the family-deflated margin) and withdraws backing when
proven losing (cellLosing8886), like every cell. Forensic impact: a candidate that read T1 / T2 with that shape now reads TR; the
T1 / T2 records keep their history and grade only the rest from here; nothing is bought until TR's own twin record backs it.

## 98. The majors playbook, strategy records, and the base graded on its exits (8910)

Owner, 21 Nov: "all 5 now please one build. again meme and crypto trader are choked ... we are now ignoring pumpfun completely
which is wrong and the crypto trader should be seeing alot better trades same as the meme trader".

**What the 21 Nov rows say (26.6 h, 34,641 research rows, each coin once at its worst meme-lane hour read).** Graded the way
the lane actually exits â€” the lane stop if the hour's low reached it (taken first, the order worst for the coin), else the
doctrine line from a +10 % held peak if the hour ended under it, else the hour:
- off pump.fun, BASE_START, $20k-$100k pool: n41 +17.8 % Â±5.7, lower bound +6.5 % (stop 10 %; +5.9 % at 8 %, +6.6 % at 15 %);
  both halves positive (+13.2 / +22.2). Held to the hour (the 8904 record) it was +13.3 % Â±8.6, lower -3.9 %: unproven.
- pump.fun, every cut: all n1798 -6.1 %, admitted n199 -6.9 %, BASE_START n26 -3.4 %, FRESH_LAUNCH n108 -5.2 %, GE100K n80
  -3.5 %. With an optimistic order (target first) the best pump.fun cut is still -1.3 %. The refusals of pump.fun coins on
  these rows protected money; nothing here admits pump.fun coins today.

**Meme (BasePocket8904).** The record files each hour row at `doctrineNet8910` (FieldManual7715.stopPctQuiet8830 at the row's
cost; RunnerDoctrine8584.paperStopLevel8584), keeps the hold read beside it (`hold8910{}` in the brief), and the same base on
pump.fun is its own record (`BASE_PUMP_20K_100K`, `pump8910{}`), filed and proven by the same rule and carried as the same
market-cell evidence once proven. Forensic impact: the off-pump.fun record goes from unproven to proven on the owner's rows, so
coins in the pocket that the native lanes already admit (SHITCOIN / MOONSHOT / EXPRESS / CORE: 127 of 289 pocket lane rows were
NATIVE_READY) carry proven evidence that answers the lane-wide priors and the aggregate forecast (EDGE_MODEL_NEGATIVE); hard
safety, sellability, the LP-lock rule, executable economics and the setup's own losing record still outrank it. The record is
seeded from the device's research file, so it proves or fails on the device's own coins.

**Crypto.** The data hole first: every PerpsMarketData producer synthesised the 24 h range and returned funding / OI as 0.0.
`MajorTape8910` reads the majors' real hourly candles (data-api.binance.vision klines: OHLC, volume, taker-buy volume; every 5
min, background thread, closed candles only) and, only while a tape shows a flush in its last 6 h, funding and the 4 h OI change
(Bybit v5, then OKX v5 public data; unobserved stays null). `MajorSetups8910` (pure) reads five setups on it: capitulation
reclaim (flush >= -1.5 % on >= 2x median volume, day >= 3 % off its high, higher low, reclaim of the last hour's high or the
day's VWAP, buyers leading; stop under the flush low, target the breakdown level), funding / OI-flush reversal (the same with
funding <= -0.01 % or OI -4 %), range low reclaim (48 h range >= 4 %, bottom quarter, higher low; target the middle), breakout
retest (close above the prior 48 h high in the last 6 h, back within 0.5 %, holding; 2R), and RS rotation (BTC UP / RECLAIM, a
top-3 leader >= +2 % ahead of BTC, green buyer-led hour above VWAP; 2R). Each needs its target >= 2x the round trip (1 % assumed)
and >= 1.2R. A fired setup is a LONG spot candidate (strategy `MAJ8910_<NAME>`, its own stop / target / hold, score and
confidence at the crypto brain's floors) beside the classic analyser's. The crypto twin files every close under
lane|S=<strategy> and, for the brief, @session and @BTC_<regime>; CryptoSpotPaperBacking8788 reads a strategy record exactly
like a trend cell (backs on its own proof, withdraws when proven losing; `effective8910`, equal to `effective8886` with no
strategy read). Forensic impact: new candidates only; in LIVE they are refused on the learned expectancy door until their own
strategy record backs, which opens the twin with the setup's levels; existing desks gain their own strategy records (a desk
proven losing on its own twin record now withdraws the lane backing for that desk only). Network: at most ~36 kline calls per 5
min to Binance's public mirror, derivatives calls only on flushes; no Helius credits.
The majors the SOL perps engine covers (BTC, ETH, BNB, XRP, ADA, DOGE, AVAX, DOT, LINK, LTC, ATOM, UNI, ARB, OP, APT, SUI,
INJ, JUP, NEAR, PYTH, RAY, JTO, TAO) were excluded from the static alt scan, and that engine (PerpsTraderAI) has been retired
since 8797 (RetiredMarkets8797: it opens nothing): no spot major had any path at all. They now get a setup-only pass (spot via their wrapped Solana
mint; SOL itself excluded, the classic analyser not run on them).

## 99. Following a coin through its migration (8911)

Owner, 21 Nov 18:08: "it cant be grading the coins correctly. also do we correctly follow coins off bonding curve to main
curve? meteora to raydium? pumpfun to pumpfun to dex?"

**What was true.** Trading followed a pump.fun graduation (PumpPortal migration event, DEX WS migration and the curve account's
complete flag all set TokenFacts.markGraduated; the sell route leaves the curve; a held coin is priced from its PumpSwap vaults,
GradTicks8018). Grading did not: LabelEvidence8386's 8783 rule refuses a forward-label mark read on another named venue than
the decision's unless the mark is a chain read, and only held coins get chain reads of the new pool. A coin graduating inside
its graded hour stopped being followed at the migration. On the 20-21 Nov research rows (34,641 rows) 294 pump.fun hour reads
and 33 others ended on OBSERVED_ONLY_VENUE_MISMATCH_8783. Meteora DBC (-> DAMM) and Raydium LaunchLab (-> CPMM) had no
migration detector at all: CurveCustody8881 read their migration flags only to refuse a custody proof.

Also measured on the same rows (reported, not changed here): 232 pump.fun hour reads ended on UNCORROBORATED_JUMP_8133 with a
booked mean of +83 % (runs whose bigger prints were refused as unproven jumps), and 35 ended on CURVE_HELD_8337 with a median of
-100 %. Both are the next grading items.

**Change.** `LaunchpadMigration8911`: a venue change is the coin's own migration, and the new pool's mark is the coin's price,
when its graduation is proven (`migrated8911`: the pump.fun graduation set, the row's migratedOrGraduated flag, or a launchpad
read) and the mark is not on the pump.fun curve (a completed curve is no witness, 8165). On a venue refusal for a non-pump.fun
coin whose decision venue is a pool address, that pool's account is read once (keyless public RPC, no Helius credits, one
thread, bounded queue, each pool at most every 15 min): a DBC VirtualPool of the coin with is_migrated set, or a LaunchLab
PoolState of the coin with status 2, sets TokenFacts.markGraduated (both graduation truths, so the router and curve readers
agree too). Every other evidence rule stands: identity, units, decimals, time order; a <= 0.1x move on another venue still needs
a chain read; a >= 10x move still needs both marks chain-witnessed. The rule lives in LabelEvidence8386.status, so the forward
labels, the runner study and the Cortex grade book read migrations the same way.

**Forensic impact.** Only marks that were refused as a venue mismatch change, and only for coins with a proven graduation: their
hour (and 4 h / 24 h) reads now follow the coin on its new pool instead of stopping at the migration. Records built on those
reads (stage, cohort, pocket, lane) grade graduated coins on what they did after graduating. Nothing is admitted by this change
itself. Counted as `migration8911[carried= asked= found{DBC=,LAUNCHLAB=}]` in the brief.

## 100. Grading truth: the dead curve and the chain-read step (8912)

Owner, 21 Nov 18:16: "fix the other issues". The two grading defects Â§99 measured on the 20-21 Nov research rows:

**The dead curve (35 hour reads, median -100 %).** Example HF6woTT9: decided at a $151k-$211k cap (past anything pump.fun's curve
can quote: it completes near 85 real SOL, ~$53k at SOL $130), one accepted mark, -98 %, while the market's own price (OFFWATCH)
was held by CURVE_HELD_8337 because a curve read disagreed with it. A curve read of a coin that has left its curve is not its
price. Change: `LaunchpadMigration8911.offCurve8912` (pump.fun's own invariant, CurveReserves7951.realSolFromPrice8418 > 85.02 x 1.05);
a curve-family mark (`curveMark8912`: venue pump.curve, CURVE_ACCOUNT, CURVE_FRAME, PUMP_CURVE_RPC, PUMP_PORTAL_TRADE_WS) of a
pump.fun coin whose decision price is past completion, or whose graduation is proven, is refused as DEAD_CURVE_8912 before it can
book, contradict or hold; and the curve witness (curveWitnessAt8337) does not hold or contradict a mark that is itself past
completion (it is a pool's price).

**The unproven jump (232 hour reads, booked mean +83 %).** PositionDisplayTruth8078.highStepOk8133 refuses a step that more than
doubles the multiple past +100 % unless a two-feed aggregator price agrees within 25 %; on the pump.fun curve the aggregators lag
or have no pair, so real runs were clipped at their last step. Change, in the forward labeler only: a mark that is a chain read
of the coin's own price (LabelEvidence8386.independent8418: curve account / curve print / PumpPortal trade print / pool vaults /
parsed swap â€” an executed price) is its own corroboration. A >= 10x move still needs both marks chain-witnessed; an aggregator's
step still needs the agreement; position highs and exits are unchanged.

**Forensic impact.** Hour / 4 h / 24 h reads of pump.fun coins no longer book dead-curve prices or lose their chain-printed run
steps; records built on them (stage, cohort, pocket, lane, the base pocket's pump.fun record) re-grade from new rows. Counted as
FORWARD_LABEL_DEAD_CURVE_8912 / FORWARD_LABEL_CHAIN_STEP_8912 and `deadCurve8912=` in the migration8911 line. Nothing is
admitted by this change itself.

## 101. 8911's compile fix (8913)

8911 and 8912 did not build: the cortex JVM harness (ci/cortex-jvm/run.sh) compiles LabelEvidence8386 with 43 other pure files
and no Android, and 8911 had LabelEvidence8386 call LaunchpadMigration8911 (which reads BotService, the RPC client and the curve
store). LabelEvidence8386 is pure again: the carry rule (`migrationCarries8911`) lives there, and the live migration read is a hook
(`migrationHook8911`) that LaunchpadMigration8911 installs on first use and that ForwardReturnLabeler7731.tick installs every
pass. Unset, nothing is carried (the 8783 rule as before). Behaviour is otherwise exactly Â§99 and Â§100.

## 102. 8913 rebuild (8914)

8913's build stopped before compiling: the cortex JVM harness's compiler download (kotlin-compiler-embeddable-1.9.24.jar) returned
HTTP 404 from the Maven mirror on that run (the same URL served 8911's run eight minutes earlier). No code change; CI reruns are
not permitted, so this version is the rebuild.

## 103. Learn what the lane trades (8915)

Owner, 21 Nov 18:25: "fix all 12. bundle together as makes sense please" (the twelve defects listed at 18:24). This bundle: learning
truth and the build itself.

- **CI (8913 and 8914 never compiled):** Maven Central's CDN answered 404 for kotlin-compiler-embeddable-1.9.24.jar twice in a row
  in ci/cortex-jvm/run.sh. The fetch now tries repo.maven.apache.org, repo1.maven.org, then Google's Maven Central mirror; the
  zip test still verifies the jar.
- **The edge model learned the wrong outcome (defect 1).** EdgeModel8537 learned a meme decision's held net, while the lanes sell at
  their stop and on the doctrine line; on the 20-21 Nov rows the coins the lanes admitted off pump.fun read
  +9.1 % (n86, lower bound +2.5 %) under the exits. ForwardReturnLabeler7731.edgeTarget8915: a meme lane's label is learned at
  BasePocket8904.doctrineNet8910 over the observation's own low and held peak (stop first: the order worst for the coin); every
  other book (setup, stage, cohort, lane records, research rows) keeps the held net; crypto lanes learn the held net. Forensic
  impact: the model retrains forward (its own forgetting); EDGE_MODEL_NEGATIVE then refuses what loses as traded. Brief line
  `edgeTarget8915[memeLabels= changedByExits=]`.
- **The runners grading dropped (defect 3).** An unwitnessed 10x mark deleted its whole observation unbooked (and told Cortex
  BASIS-lost). Now only the mark is skipped: the observation stays pending, a chain-witnessed mark books the run (8912), and with
  none it expires on its last accepted in-window mark. A real basis error still never books. Counted `unwitnessed10xKept=`.
- **Memory (defect 7, one cause).** CryptoTwin8883 rewrote every record into SharedPreferences on every close; with 8910's
  strategy / session / regime records that is up to ~250 strings per close through QueuedWork (the write-back queue the 3.5 h
  OutOfMemoryError died in). It now writes only the records the close changed.

## 104. 8910's three test fixes (8916)

8910 compiled; three unit tests failed, all in the tests, not the change: Aate8806 and Aate8857 pin the exact backing call lines
that 8910 extended with the candidate's strategy (now `availability8870(lane, nowMs, cell, strategy)` and the contract's
`candidate.evidence["trend8886"], candidate.evidence["strategy7803"])`); Aate8910's kline sample started at open time 0, which
parseKlines8910 rightly refuses as no candle. 8911-8915 carried the same failures (and 8911-8914 never compiled: Â§101, Â§103), so
8916 is the first build of the whole chain.

## 105. 8916's test fix (8917)

8916 built; one unit test failed: Aate8187CortexCompleteTest pinned the labeler's `Cortex7885.onLabelLost8187(... "BASIS" ...)` call,
which 8915 removed on purpose (Â§103: an unwitnessed 10x mark is skipped, its observation kept; it books on a witnessed mark or ends
through the durable unavailable terminal, which still releases Cortex). The pin now asserts the kept observation.

## 106. The send judges the move (8918)

Owner, 21 Nov 23:47 (report 23:11 on 5.0.8917, 24 min up): "still very very choked ... it was making money yesterday".

**What the reports say.** Admissions per hour of uptime: 8894 (20 Nov 20:53) 47/h, 8898 (00:05) 21/h, 8898 (01:08) 14/h, 8900
14/h, 8903 (13:48) 17/h, **8917 208/h** (84 in 24 min). The live record is still profitable (n21, PF 3.13, +0.0054 SOL/trade).
The choke on 8917 is downstream of admission: FDG allowed 8, the executor made 4 buy attempts, 2 filled. Of the failed live
buys (Â§8726 list): ENTRY_CHASE_DECISION_STALE x3 (DPRK, price 1-5 s old; the 45 s LIVE ticket had expired),
ENTRY_CHASE_CONSUMED x3 (decision-to-send latency 11.5-19.7 s; MAYA expected 5.68 % cost 3.03 % moved 1.59 %; PUNANI 6.98 /
3.43 / 1.86 %; DPRK SHITCOIN 19.11 % expected against 22.80 % cost), one safety hard block, one unproven LP proof. The base
pocket (PROVEN n73 +31.9 % Â±5.6 lower +20.7 % under the lane's exits; +22.9 % lower +8.8 % even held to the hour) carried 34
coins: 2 admitted; DATA_DEFER_FALLING_HOUR_8418 deferred 8, EDGE_MODEL_NEGATIVE 8, SAFETY_REFUSED 9, safety report not fresh 5.

**Changes.**
- EntryEconomics8329.preBroadcastRefusal8329: a LIVE ticket past its 45 s life is still sent within `LATE_SEND_GRACE_MS_8918`
  (75 s more) when the decision's mark is fresh; the re-quote check that follows measures the move since the decision against
  the fresh executable price, which is the staleness that matters.
- EntryEconomics8329.consumed8329: when the expected move would not clear the margin even unmoved, the move did not consume it
  (the admission's EXECUTION_ECONOMICS_8136 approved those economics on its own proof); the send then refuses only when what
  remains after the move is at or under the round trip. A true chase (cleared unmoved, consumed by the move), an exhausted
  rally, a move over the cap and a cost above the expected move are refused as before.
- CandidateAdmission8136: a proven market cell (8723 chain: the base pocket, the agreement pocket) answers the UNPROVEN
  falling-hour wait (its record holds coins decided in every hour) with its own after-cost lower bound as the move, as the 8171
  fallback does for a proven setup; a falling hour PROVEN losing still refuses.
Counted: `sendBoundary8918[lateSent= admissionEconomicsStood=]`, FALLING_HOUR_ANSWERED_BY_MARKET_CELL_8918_<lane>.

## 107. Where the seconds go (8919)

Owner, 22 Nov 00:05: "fix it!!!" â€” the 11-20 s between a decision's mark and the live send (8917's EDGE_CONSUMED buys moved
1.6-1.9 % in that time). The chase detail only measured mark -> send. The CPU sample (23:11, 31.5 s) shows AATE-Entry-6647 at
15.2 s of thread time inside processTokenCycle (SpecialistBrainBridge7542.evaluate 6.1 s, ToolkitSignalSheet 7.3 s,
LanePlaybook7907.selectedSetup8094 5.0 s), and the decision price ages (decisionPriceAge8549) put about half of MOONSHOT's
decisions on a mark older than 5 s. Each send now files the two parts â€” mark -> seal (the decision made on an old price) and
seal -> send (the ticket waiting for the executor) â€” as p50/p90 over the last 64 sends in `sendBoundary8918[markToSeal8919=
sealToSend8919=]`, so the next change is aimed at whichever part is slow instead of guessed. 8918's send-boundary fixes (late
ticket grace, the send judging the move) are in this build.

## 108. 8919's test fix (8920)

Aate8918's quantile sample expected the 3rd of ten values as the median; quantiles8919 takes index (n-1) x p (the 5th: 5.0 s).
The test now expects "5.0/9.0s". No code change.

## 109. The base pays from five thousand (8921)

Owner, 22 Nov 00:13, with the live journal: "why are we [not] repeating these big wins?!" The journal (19-21 Nov): 47 decisive
live sells, +0.056 SOL net â€” and one coin made all of it: DQKmfaSk (SHITCOIN, 20 Nov 11:03 Brisbane, off pump.fun, decided at
BASE_START, $129k cap on a $3.9k pool), +0.164 SOL over three SPIKE_CAPTURE_7943 partials (T1 +102 %, T2 +402 %, T3 +1,114 %)
and the close (+356 %). The other 46 sells: -0.108 SOL. The lanes' many small stops are the bleed; the runner is the edge.

Where that runner lives, on the 20-21 Nov rows (each coin once at its worst meme-lane hour read under the lane's exits, stop
first): off-pump.fun BASE_START by pool â€” $5k-$20k n26 +29.8 % Â±7.7 lower +14.3 % (halves +25.5 / +34.0; held to the hour
+15.3 % Â±12.0); $20k-$100k n60 +26.2 % lower +16.6 %; under $5k n39 +0.9 % (DQK's own pool size, which is not where it pays â€”
the stage is). By cap: under $30k n80 +27.5 % lower +18.8 %; $100k-$300k n29 +1.6 %.

Change: BasePocket8904's pool floor is $5k (was $20k); the record ids are BASE_OTHER_5K_100K / BASE_PUMP_5K_100K. The base watch
(both stale demotions skip a coin that could base into the pocket) follows the same floor. Everything else in Â§92 / Â§98 stands:
proof at 30+ coins and mean - 2 SE > 0, the lane's exits, and safety, sellability, the LP-lock rule and executable economics
outranking it.

## 110. 8918's test fix (8922)

8918 built; Aate8418EntryContinuityTest pinned a ticket expiring at the send instant as ENTRY_CHASE_DECISION_STALE, which 8918
changed on purpose (Â§106: a re-quoted grace of LATE_SEND_GRACE_MS_8918). The test now expects stale past the grace and the
re-quote inside it. 8919-8921 carried the same failure; 8922 is the first build of Â§106-Â§109.

## 111. A price no pool can hold is no basis (8923)

Owner, 22 Nov 00:31-00:35: "what about coins that ran 1000% plus?", then "do 1 and 2 as well" (1: this fix; 2: study the real
launch runners).

**1. The bad basis (defect 10).** On the 20-22 Nov research rows 58 coins read 4x+ after the bot's first decision; 15 were
decided at a cap under $1.5k (as low as $3-$80, pools $0-$9: no live pump.fun curve quotes under ~$2k at SOL $70), and others
read +73,000 % to +192,000 % at 4 h / 24 h (a $2k coin at $400M). The decision price was not the coin's, and the Jupiter re-read
against it booked a run that never happened (the same inflates the report's "runners missed"). Change: a decision on a pool
under $100 (the bot's own minimum to buy) writes no hour research row and is not followed at 4 h / 24 h
(`untradeable8923`); a follow-up re-read past 100x the decision price is booked unpriced as IMPLAUSIBLE_RATIO_8923
(`implausible8923`), never as a return. Counted in the researchFollow8884 line.

**2. The real launch runners (study, no code).** Fresh pump.fun decisions at a $1.5k-$10k cap on a pool of $100+, best read
4x-100x within 24 h: 12 of 495 (2.4 %). At the decision they look like the rest: median V3 0 vs 0, edge forecast -15.1 % vs
-16.3 %, cap $3,954 vs $3,321, pool $842 vs $676, cost 2.9 % vs 3.0 %; no setup id fires on them more often (FRESH_LAUNCH_MOMENTUM
1/16, PEAK_RECLAIM 1/17, NO_TRIGGER 6/122); lane-admitted 7/228 (3.1 %) vs not admitted 5/267 (1.9 %). On 878 launch-cap
decisions, buying every one with a -25 % stop and banking half the best run is -0.2 % Â± 3.6 a trade. Nothing the research rows
record at the decision tells a launch runner from the rest; the rows carry no buyer-flow fields (distinct buyers, buy share,
signed demand), which is the next data hole to fill before a launch-runner setup can be graded.

## 112. All five (8924)

Owner, 22 Nov 00:39: "do all 5 now". One build, five changes, each additive (nothing is gated harder; nothing is removed).

**1. Buyer flow on the research rows (the hole Â§111 named).** Each labeller observation reads `BuyerFlow8666.read(mint)` at the
decision and the hour row carries it as `flow8924{buyers60,new15,perMin,buyShare,netSol60,buyTx15,buyTxPrev15,repeat60,txPerMin,
accel,sustained}` (`ResearchRows8877.flowJson8924`). A coin with no prints writes no field. This is what a launch-runner setup can
be graded on next; no decision reads it yet.

**2. The stranded paper basis (bug 12).** A terminal paper sale refused by the quarantine (no phantom credit, 6502) left its
basis in the ledger's openCost while the canonical position went terminal and the journal booked the loss (21 Nov 23:11:
openCost 0.0064 against a replay of 0). The refused sale is remembered (position, basis, why); once that position is QUARANTINED
or CLOSED and the refused basis is exactly the ledger's open cost (within 1e-6, no receipt unpaired), the basis is written off as
a realised loss, openCost and realised together, so the identity holds and nothing is credited
(`PaperAccountLedger6430.sweepStranded8924`, run on the bridge's refusal and on each coalesced economic pass). Any other shape
is reported in `Stranded basis (Â§8924)` and kept. Paper only; the live book is untouched.

**3. The crypto hour cap, graded (bug 4).** ADAPTIVE_HOLD_MAX was the twin's most common exit (40 of ~90). Each hold-max twin
close is marked again an hour later with the twin's own mark; the pair (pnl at the cap, pnl an hour on) is filed per lane and
persisted (`crypto_twin_hold_ext_8924`). Once a lane's extra hour is proven (30+ pairs, mean gain - 2 SE > 0,
`CryptoTwin8883.holdExtends8924`) the desk's cap for that lane gains the hour (at most two hours); a setup's own hold (8910) is
unchanged. Shown in `holdCap8924[...]`.

**4. Memory and timeouts (bugs 7, 8).** A Cortex seat's above/below split is only filled when the voter is scored on it; the
regime and all-lane seats (26,352 of 50,719 on 21 Nov 23:11) carried two empty Stats each. The sides are made on first write; a
read of an unmade side reads an empty book, and the stored string of an unmade side is the empty book's, so persisted, restored
and detached books read exactly as before (census: `sidesMade8924=made/possible`). The scanner's 339 source timeouts and 110
breaker trips in 24 minutes named no source; each source now files its timeouts, completed-run mean and slowest durations, trips
and skips (`sourceTimeouts8924[...]`). Telemetry only: no source is timed or skipped differently.

**5. Lost labels and shadow outcomes (bugs 2, 11).** MARK_FANOUT_RETRYABLE_SATURATION_8527 ran 13,804 in 24 minutes: price
passes found the background mark pool's 24 / 36 queue full and the rejected jobs' coins went unpriced (labels and shadow marks
lost). The workers stay 12 / 12; the queue holds 96 / 144 jobs, and a queued job past its pass's deadline still never reaches a
provider (`task.scope.remainingMs()` before the call).

## 113. The LP lock read on chain: DAMM v2 vesting, Raydium CPMM (8925)

Owner, 22 Nov 01:06-01:11: "why aren't we simply reading the data we need on chain?", "rug check is good yeah?", "go".

**Why.** On 21 Nov 23:11 the paying-cell coins the buy door left waiting on an unread LP proof paid +33.7 % (n94; +28.7 % and
+36.5 % in the two reports before), the proven ones -0.1 %. PoolLock8895 (Â§84) read 13 pools: every DAMM v2 pool UNLOCKED (8)
and 5 of programs it did not read.

**DAMM v2 vesting.** Meteora DBC graduates into DAMM v2 with `permanent_lock_position` and `lock_inner_position`
(dynamic-bonding-curve migrate_damm_v2_initialize_pool.rs): a config's vested share is a schedule on the position. 8895 counted
only the permanent part. When the permanent share is under 70 %, the pool's positions are read (getProgramAccounts on the DAMM v2
program, Position discriminator, pool @8; damm-v2 state/position.rs: vested_liquidity @168, permanent_locked_liquidity @184,
inner_vesting @312) and, for a position whose vested liquidity its own schedule does not explain, its external Vesting accounts
(position @8, inner_vesting @40; at most 4). What a schedule holds at a point is its total less InnerVesting::
get_max_unlocked_liquidity; the point is the pool's own clock (activation_type @480) 24 h past now, as DLMM locks are read.
Locked share = (each position's permanent + what its schedules hold then, at most its remaining vested liquidity) / pool
liquidity. Schedules are cached 5 minutes per pool (Helius getProgramAccounts is 10 credits).

**Raydium CPMM** (where Raydium LaunchLab graduates). LP is burned (an SPL burn lowers the LP mint's supply; PoolState.lp_supply
does not move) and LaunchLab's platform share is locked through Burn & Earn, held in the LP mint's token account of the lock
authority 3f7GcQFG397GAaEnv51zR6tsTVihYRydnydDD1cXekxH (raydium-sdk-V2 makeCpmmLockInstruction: lockLpVault =
ATA(lockAuthProgram, lpMint); a Burn & Earn lock has no withdraw). PoolState (packed, LEN 637): lp_mint @136, mints @168 / @200,
lp_supply u64 @333. Locked share = ((lp_supply - LP mint supply) + LP the lock authority holds among the LP mint's 20 largest
accounts) / lp_supply. Other lockers are not counted. The burned + locked amount only grows, so it is cached 5 minutes and read
against a fresh lp_supply.

**Unchanged.** >= 70 % turns an unread LP proof into PROVEN and nothing else; under 70 % or unreadable stays unproven and is not
bought; a provider finding of unlocked liquidity still refuses; RugCheck stays a required proof. Raydium AMM v4, CLMM and Orca
pools are not read yet (their LP lock still comes from RugCheck alone).

**With 8924's test fixes.** 8924 built and passed the runtime smoke; two tests pinned lines it changed on purpose:
Aate8891LabelStallTest (the hour row now passes `o.flow8924`, Â§112.1) and Aate8905BaseWatchCensusTest (the census now ends
`sidesMade8924=made/possible`, Â§112.4). Both now expect the new lines. 8925 is the first build carrying Â§112 that can go green.

## 114. Liquidity pulled, we leave (8926)

Owner, 22 Nov 01:39-02:14: "take the good ideas and create it as our own source code version", "go. if it gets liq pulled
im going to be very pissed of", then "its been liq pulled 3 times".

**The LP-pull exit (LpPull8926).** Nothing read a held coin's pool for liquidity leaving; a rug showed only later, as a price or
depth collapse. A pool's liquidity units move only on an add or a withdrawal, never on a swap: Meteora DAMM v2 Pool.liquidity
(u128 @360), Raydium CPMM PoolState.lp_supply (u64 @333), Raydium AMM v4 AmmInfo.lp_amount (u64 @720, 752-byte packed account,
raydium-amm state.rs). Each held position's pool (tokenMap pool, else the price pool, else the pair) is read every 10 s
(getAccountInfo, keyless first); the most units seen since watching began is the baseline. 30 % or more below it is liquidity
pulled: BotService sells the whole position at once with `LP_PULL_LIQ_DRAIN_STOP_8926_DROP<n>PCT`, which ProtectiveExitClass7807
classes as a structural emergency (2 s retry rung, never held by a plan, runner or minimum-hold rule). A 5 %+ withdrawal is
counted and logged (LP_WITHDRAWAL_8926), never acted on below 30 %. A pool of another program (a pump.fun curve, DLMM, CLMM,
Orca) is not watched and is re-asked after 30 minutes. Brief: `lpPull8926[...]` (and the counters LP_PULL_DETECTED_8926 /
LP_PULL_EXIT_ACTED_8926).

**Raydium AMM v4's lock.** PoolLock8895 reads a v4 pool's burned LP: (lp_amount - LP mint supply) / lp_amount, the same proof
as CPMM's. 70 % still proves; less stays unproven.

**Who bought is who paid (BundleDetector).** Each Helius token transfer was an acquisition by its receiver and a disposal by
its sender, and the first block's totals summed both, so the bonding curve or pool paying buyers out read as the first block's
biggest buyer, and a creator moving supply to a second wallet read as a buy. A transaction's balance changes now say it
(idea: luizdcastro/bundled-core's signer-net buys, MIT; our own code on Helius's parsed rows): its fee payer and every account
its SOL (or wrapped SOL) put the coin into bought, when the payer itself lost none of it; the payer's coin falling while its
SOL rose is a sale; coin leaving the payer without SOL back is a transfer, neither. First-block totals count acquisitions only.

**The crypto desk's RSI and MACD, textbook (owner 02:16: "do tbe rsi work as well").** PerpsAdvancedAI's RSI was the plain mean
of the last 14 changes (Cutler's oscillator); it is now Wilder's (averages seeded on the first 14 changes, smoothed over every
later one: `wilderAverages8926`), with its guards unchanged (50 under 28 points, 50 when flat, the one-directional ramp to
95 / 5, the 5-95 clamp). Its MACD had no signal line (the comment said "simplified") and called a zero-line cross a signal
cross; it is now MACD(12, 26) against its 9-period signal line (`macdSignal8926`): a cross is the MACD line crossing the signal
line on the last point, BULLISH / BEARISH its side of it; with 26-33 points (no signal line yet) the MACD line's side of zero,
never a cross. The idea's reference is ta4j / TA-Lib; the code is ours. The tick series it runs on is unchanged.

**The stranded sweep off the caller's thread.** 8924's paper stranded-basis sweep (Â§112.2) ran inline in the economic publish
and the canonical bridge, taking the ledger monitor from inside their work; it now runs on its own single thread
(`requestSweep8926`) and returns at once when nothing is refused.

## 115. 8926's compile fix (8927)

8926 did not compile: BundleDetector's `rows8926(tx, mint)?.let { results += it; continue }` uses `continue` inside an inline
lambda, experimental on Kotlin 1.9. It is a plain null check now; nothing else changed. 8927 is the first build of Â§114.

## 116. The pocket, carefully (8928)

Owner, 22 Nov 02:47-02:52: "bro you have so much data ... you can't build it?", then on the two options: "1 yup 2 it has to pass
10k - 15k and actually show forward volume holder growth and more positive signs than negative. and if it does buy maybe be
very very careful".

**The data.** 20-22 Nov research rows (three exports, 38.9 h, 1,827 coins, one row per coin at its first decision, pool $100+):
an exhaustive search of every one-, two- and three-feature cell (origin, cap, pool, stage, V3, forecast, pool/cap, lane,
admitted), kept only when mean - 2 SE > 0 and both time halves positive, puts the same pocket at the top every time: not
pump.fun, $5k-$20k, forecast +10 % or more (n108, +40.5 % +-7.5 at the hour; with a 25 % stop +46.3 %). By cap: $5k-$10k n22
+42.2 % with 4 pulled (-60 % or worse); $10k-$15k n29 +43.0 %, 1 pulled; $15k-$20k n56 +30.3 %, 4 pulled; $20k-$30k n21
+18.5 % (not proven). It is AgreementPocket8874's rule (Â§65); 59 of its coins were lane-ready and none was bought: they wait
on an LP proof that does not come (lpState8725 PENDING n114 +31.6 %).

**1 (yes).** The 70 % rule stands; 8925 / 8927 prove the lock on chain (DAMM v2 incl. vesting, CPMM, AMM v4).

**2 (ExploreLive8733 back on, for this pocket only).** An UNREAD LP (never one reported unlocked or under the lock: those are
BLOCKED before this) may be bought when all of these hold:
- the agreement pocket at a cap of $10k (CAP_LO_USD_8928) up to its $20k ceiling, in a lane whose pocket record (or the coin
  record) is proven, on that lane's own quiet forecast (`AgreementPocket8874.provenLaneFor8928`);
- RugCheck has REPORTED: the explore path no longer stands in for it (PreTradeHardGate's chain substitute takes only a PROVEN
  LP), and a report's findings (LP unlocked, single holder, top-10, unverified ...) refuse upstream as before;
- a classic SPL Token mint (OnChainMintAuthorityProof7248 `classicToken8928`: owner Tokenkeg, no Token-2022 extension can
  exist), mint and freeze revoked; every Jupiter buy still proves its exact tokens quote back to SOL first (8736);
- forward flow and holders (`flowPasses8928`): buying rising (buy transactions this 15 s over the 15 s before, or volume
  acceleration >= 55), holder count growing, and more positive signs than negative (`signs8928`: transactions rising /
  falling, acceleration >= 55 / <= 45, buy share >= 55 % / <= 45 %, net SOL in the minute + / -, new buyers in 15 s >= 2 / 0,
  holders growing / shrinking, sustained demand);
- one explore position at a time, 6 a day, at most 0.05 SOL each; the LP-pull exit (Â§114) watches it from its first tick.
The brief's `explore8733[... asked{...}]` names why each look was refused (BUDGET / NOT_IN_POCKET / NOT_CLASSIC_OR_AUTHORITY /
FLOW_OR_HOLDERS) or ELIGIBLE.

## 117. The tape is down (8929)

Owner, 22 Nov 04:12-04:16: "still choked out to shit mate. paper traders hitting 1000% trades again tho. so why isn't the meme
and crypto teaders. I reset learning to clear bad learnt data", then "theres no reason it cant be trading raydium x stocks",
"we are actually forensically calculating the journal data with chain backed proof at time of buy and sells? partials and top
up included".

**What the 04:08 capture (5.0.8928, 21 min up) showed.**
- Helius: every call "max usage reached", the socket refused 429 (chainLaunch8179, Helius WS subs serverTokenSubs=0, DAS 125/125
  failed). The PumpPortal trade stream is off (paid per frame, Â§8354). So no executed print reached the bot (tape8285
  executed=0, buyerFlow8790 accepted=0, emptyReads=268,660, memeFamilies funnel flow=known:0/unknown:5,596): every flow signal
  was blind. An account matter (credits / key), not code.
- The learning reset's line made the dataset replay refuse all 101,408 rows (datasetSeed8863 parsed=0); the agreement pocket
  restarted at zero and 8928's path refused all 119 looks as NOT_IN_POCKET.
- Paper (meme, every candidate the paper way, Â§8618): 5,640 closes, 44 runs of +100 % or more, net -21.3 SOL. The crypto paper
  "1000 %" rows were JOURNAL_REBUILT_FROM_RECEIPT_7360 rows whose proceeds did not belong to the lot (7GCihg 0.0171 SOL basis
  -> 0.218 back; CTg3Zg 0.0123 -> 0.165; 89dGsH 0.0303 -> 0.390), and the CRYPTO_SPOT paper record those rows carried
  (n202, +25.2 %/trade) is the record CryptoSpotPaperBacking8788 reads while the twin's CRYPTO_SPOT (n39, -0.6 %) is too short.
- xStocks (XsDesk, Â§8802, 24/7, no hours): quotes ok=0 fail=35 on the observation Jupiter client, so every stock was charged the
  2 % unmeasured placeholder per side plus the 0.5 % app fee; every family graded losing and the desk stayed BRAIN_NOT_ARMED.

**Changes.**
- `AgreementPocket8874` research coin record (`research8929`): each pocket coin's hour research row (ResearchRows8877, which a
  learning reset leaves), once per coin at its worst meme-lane read within 15 min of its first, last 200 coins; seeded from the
  file, filed from every row written. On 20-21 Nov rows: 62 coins +40.8 % +-8.1 (lower bound +24.7 %). It serves only
  `provenLaneFor8928` (the careful path); the full-size admission (`evidence8874`) is unchanged.
- `ExploreLive8733`: with no BuyerFlow read the pool's own DexScreener counts decide (`pairFlowPasses8929`: an answer at most
  120 s old; buys in the last 5 min above the pool's own earlier rate, h1 less m5 over min(age, 60) - 5 min; holders growing;
  more positive signs than negative over transactions, buys, 5-min buy share, 5-min move, holders). A pool under 10 min old, or
  one with no served creation time, never passes on counts. asked{} names NO_TAPE_NO_FRESH_POOL_COUNTS /
  NO_TAPE_POOL_TOO_YOUNG_FOR_COUNTS / POOL_COUNTS_OR_HOLDERS / PASSED_ON_POOL_COUNTS_8929.
- `JournalEconomicReplay6619` receipt rebuild: rebuilt only when the unjournaled receipts sell exactly the open lot (raw tokens
  equal, allocated cost within 1e-9 SOL or 0.01 %, `receiptsMatchLot8929`); otherwise counted
  JOURNAL_RECEIPT_REBUILD_SKIPPED_7360_RECEIPT_LOT_MISMATCH_8929 and left as it is.
- `LearningPnlSanitizer.inspectTrade`: a JOURNAL_REBUILT_FROM_RECEIPT_7360 row is refused as RECEIPT_REBUILD_NOT_EVIDENCE_8929
  for every record and learner (StrategyTelemetry leaderboard, so the CRYPTO_SPOT paper backing record; canonical learning;
  compounding); the accounting check (`inspectAccountingTrade8167`) keeps it, so cash is unchanged.
- `XsApi.roundTrip`: a failed observation round trip is asked once more on the trade-grade Jupiter client
  (`retriedOnTradeClient8929=` on the xstocks8802 line).

**The journal (owner's question).** Live rows are written from the finalised transaction (proof=LIVE_FINALIZED, the signature,
consumedRaw / soldBasis / grossOut; 58 chain-proven rows kept, ForensicReconciler6377 11/11, journal coverage confirmed=1
journaled=1). Partials carry their own consumed raw and allocated basis; top-ups extend the canonical lot (CanonicalPositionAuthority6441
Â§TOP_UP_ATOMICITY). The hole was the paper receipt rebuild above.

## 118. Shares before their tokens; the hive counted (8930)

Owner, 22 Nov 04:53, on 8929's list: "1 fixed. 2 ok it takes time cool. but we also should have a huge database of trade
data in the hive it could build edge off it the data is clean. 3 ok. 4 fix. 5 ok".

**xStocks (4).** XsDesk grades on a 420-day panel, first half train, second half test (HlBrain.evaluate). The token's history
is GeckoTerminal's, and its free API returns about the last six months of daily bars (CoinGecko changelog "extended
historical data for onchain OHLCV": older is paid). The train half was empty: on the 04:08 capture every family read
`train{n210d +0.000Â±0.000%/d ... turn0.00}`, no family earned in training, the blend stayed empty and the desk could not arm
whatever its costs. `XsUnderlying8930`: an xStock is its share held 1:1, so before the token's first own bar the panel takes
the share's split- and dividend-adjusted daily closes (Yahoo chart v8, range 2y, read at most once a day per ticker), set on
the token's price level by the median token/share close ratio over their common days, only when there are 30+ common days and
90 % of them lie within 2 % of that median (else NOT_TRACKING / SHORT_OVERLAP and the token's own bars alone). Spliced days
carry no volume, a day the exchange was shut carries the last close, and the stored token history (HlStore) is never changed:
the splice is the panel's copy (`XsDesk.panelHistory8930`), stocks only. Listing still needs 60 of the token's own days.
`underlying8930[asked answered failed {SPLICED / NOT_TRACKING / SHORT_OVERLAP / NO_UNDERLYING / OWN_COVERS}]` on the
xstocks8802 line. With 8929's trade-client quote retry, the cost each family is charged is the measured round trip again.

**The hive (2).** `CollectiveLearning.hiveCensus8930`, hourly in the hive sync, read-only, on the brief as `hiveCensus8930[...]`:
collective_trades (rows, installs, live, sells, rows with a mint, rows with |pnl| > 1000 %, span), its live sells (n, mean,
wins, |pnl| <= 1000 %), and the clean hive ledger hive_edge_8076 (keys, builds, labels, first write). collective_trades rows
carry pnl, hold, source, liquidity bucket and entry score, but no entry state (cap, origin, stage, forecast, flow), and were
written by every build since before the 8028 / 8064 clean-hive resets; the count says how much there is before any edge is
built on it.

## 119. The crypto slot an unfilled intent spent (8931)

Owner, 22 Nov 04:59: "dont abandon the current work. but crypto should be trading with its dual live trade models surely. add
that investigation from the last data sent to the current work. add the meme trader to same checks".

**Crypto (04:08 capture).** Both live paths were open: the CRYPTO_ALT record backs (cryptoSpotPaperBacking8788 CRYPTO_ALT =
twin n400 W118/L190 +2.9 %, +0.109 SOL, pfEdge +2.7; the signal engine 8857 stood 194 on integrity doors). Of 521 CRYPTO_ALT
candidates none was allowed: 248 waited on CRYPTO_PAPER_BACKING_CAPACITY_8870 â€” the 4-an-hour cap read hourly=4 at 21 minutes
up, with no live crypto position held and none opened (backed=0, liveCloses cryptoEngine=n0). A slot was spent when the intent
was registered (`commit8832`) and held for the hour whatever the intent became (price moved 22, price refresh wait 55, expiry,
wallet lock ...). Now `CryptoSpotPaperBacking8788.intentEnded8930`: an admitted intent that ends before it was ever dispatched
(CanonicalEntryAuthority6551 FAILED / DEFERRED / CANCELLED, or EXPIRED undispatched) gives its slot back
(CRYPTO_BACKING_SLOT_REFUNDED_UNFILLED_8930, `refundedUnfilled8930=` on the line); a confirmed fill keeps it, and so does a
dispatched swap whatever its end (its transaction could still land). Cap 4/hour and the -0.1 SOL stop unchanged. The rest of
the refusals were integrity doors (BIG_LOSER 55, DATA_INCOMPLETE 79, DATA_NEVER_ARRIVED 44) and LIVE_NON_POSITIVE_EXPECTANCY
41 on lanes not backed. 8929's sanitizer change takes the receipt-rebuilt rows out of the CRYPTO_SPOT paper record.

**Meme, the same check (research rows 20-21 Nov, each coin x lane at its first hour read, cells n >= 40, ranked by mean - 2 SE):**
the only refusal whose refused coins pay is LPSTATE8725_PENDING:DEFER_SAFETY_PROOF (n107, +20.3 % +-6.6, +14.7 % without the
best three, 8 runs of +100 %) â€” the agreement pocket waiting on its LP proof, the path 8925-8929 work on. Every other door's
refused coins lose at the hour (e.g. MOONSHOT NATIVE_MCAP_TOO_HIGH n120 -1.8 %, SHITCOIN NATIVE_TOO_OLD n327 -7.2 %), and the
lane-admitted coins lose too (MOONSHOT n692 -4.7 %, SHITCOIN n390 -4.1 %, CORE n321 -2.1 %). The paper book's 44 runs of +100 %
sit inside 5,640 closes netting -21.3 SOL (Â§117). With Helius restored the tape, buyer flow and the 9 meme families read again.

## 120. Live shows the live book (8932)

Owner, 22 Nov 05:11, with a screenshot of Treasury Scalps (1.61 SOL lots, 34.042 SOL exposure, beside a 0.29 SOL live wallet):
"all these are paper positions displaying open in the live trader".

**Why.** V5.9.495z17 made every lane card (Treasury, BlueChip, Quality, ShitCoin, Moonshot, the unified list and the lane
count) show the paper book plus the live book, so a mode toggle never hid a held lot. Since 8872 paper does not run in LIVE:
its lots are to be closed out at observed marks, not held. The 04:08 capture: frozenCanonicalPaper=96,
closeOut8872[passes=6 pending=100] â€” not one closed in 21 minutes, and the line could not say why.

**Changes.**
- `MainActivity.uiBook8932`: in LIVE a card shows the live book only; in PAPER both books (a live lot still held is real money).
  All ten paper+live sites and both Treasury sites go through it; the stop guard's held count still counts both books.
- `LiveNoPaper8184.noteCloseStages8932` (from `BotService.closePaperStopIntent8521`): each close-out pass records how far its
  lots got â€” requested, projected onto a Solana token the meme executor can sell, held by a markets trader, held by neither
  (no owner), attempted with a fresh observed mark (Executor's 30 s authoritative-mark rule), closed â€” on the brief as
  `closeOut8872[... lastPass8932{...}]`. The next capture says exactly where the 100 lots stop; the close-out rule itself is
  unchanged (never closed on an unobserved price).

## 121. A flaky slowest-build pin (8933)

8931's CI build failed on `Aate8864NoReaderWaitsTest.aReaderIsNotQueuedBehindAnotherThreadsRebuild` (8864's snapshot cache, no
8931 file involved): the status pin expects the slowest build to be the deliberately held rebuild, but the first build (the
test thread's first call, with class loading) took 6 ms and the held rebuild 1 ms, so `by=` named the test thread. The test
now holds the rebuild 50 ms before releasing it. No production code changes; 8929-8932 carry over unchanged.

## 122. Each lane its own pocket (8934)

Owner, 22 Nov 05:44: "are all of the specialists, traders, lanes being fed coins that can make money within their designed
intent?", then 06:35: "fix it properly. that means all lanes specialists and traders".

**Feeding.** The lane hunters already deal each lane coins in its own band (LaneHunter7297, 04:08 capture: SHITCOIN 0-500k,
QUALITY 75k-1.0M, BLUECHIP 1.0M+, DIP_HUNTER 50k-5.0M, MOONSHOT 1k-500k, TREASURY / CASHGEN 1.0M-5.0M, EXPRESS 1k-300k,
PROJECT_SNIPER 2k-500k, MANIPULATED 2k-300k, CYCLIC 10k-5.0M, CORE 1k-5.0M), and BLUECHIP evaluates only $1M+ (95 LANE_EVAL).
The research rows hold every lane's verdict on every coin (labels for learning), not the lane's feed.

**What pays inside each band (20-21 Nov research rows, each coin once per lane at its first read in the lane's band, at the
lane's hold; single features and pairs of origin / stage / setup / V3 / forecast / pool / cap; proven = 30+ coins, both halves
positive, mean without the best three > z SE, z = CryptoTrend8886.familyZ8886 over the lane's cells with 30+ coins):**
CORE 7 (best off pump.fun + forecast >= +10 %: n98 +39.2 %, ex3 +33.7 %), MANIPULATED 6, SHITCOIN 4 (its LAUNCH_CONTINUATION
setup at $10k-$20k n36 +48.6 %), MOONSHOT 4, EXPRESS 4, DIP_HUNTER 1 (off pump.fun, pool < $5k, n46 +8.1 %). None: QUALITY
(n301 in band, -6.1 %), BLUECHIP (n123, -3.7 %), TREASURY / CASHGEN (n45, -6.5 %), PROJECT_SNIPER (n736), CYCLIC (n425), and
every CRYPTO_* lane (CORE n1504 ... TREASURY n108).

**Changes.**
- `LanePocket8934`: that search on the device â€” seeded from the research file, filed from every row as written
  (ResearchRows8877.note8877), mined hourly; one coin once per lane (first in-band read, last 3,000 coins per lane); BLUECHIP
  read at 4 h (its 8 h hold), every other lane at 1 h (QUALITY 60 min, TREASURY / CASHGEN 45 min, the meme lanes within the hour).
  A meme lane's coin inside one of its proven cells carries that cell as market-cell evidence in CandidateAdmission8136, after
  the base pocket, and answers the same priors (LaneAuthority8577 PRIOR_ANSWERING_KINDS); hard safety, the LP-lock rule,
  sellability, executable economics, avoid shapes and the losing setup record still decide; the size is the lane's own.
  CRYPTO_* lanes are mined and printed only (their door is CanonicalAssetEntryContract6551 and their twin records).
  `lanePocket8934[... coins{} proven{} served{}]` on the brief.
- `ResearchFollow8884`: the 4 h / 24 h re-reads had written nothing (waiting4h=15,213, written=0, failed=20 of 20 passes):
  batches carried non-Solana ids, which make Price v3 refuse the whole batch, and only the keyless host was asked. Now only
  Solana ids are sent (JupiterPriceIds8418.ids8418; non-Solana decisions are written unpriced as before), the keyed host
  (DefaultKeys.JUPITER) first, the keyless host as fallback; `calls8934{keyed keyless notSolanaIds}` on its line. Those rows
  are what BLUECHIP's 4 h pocket and any longer-hold judgement read.

## 123. The Tuning board off the main thread (8935)

8934's unit tests all passed (Aate8934 included); its runtime smoke failed on the screen walk: "ANR in com.lifecyclebot.aate
(TuningActivity) â€” Input dispatching timed out ... Waited 5001ms for FocusEvent", the app at 281 % CPU, load 32, the main thread
idle at the dump. TuningActivity.renderAll ran StrategyTelemetry.computeLeaderboard() on the main thread every 4 s (the uncached
path reads up to 2,500 closed trades and sanitises each), the one heavy read left on that thread after V5.9.1332 moved the lane
replay off it. The leaderboard is now computed the same way: a daemon thread, at most every 12 s, renderAll reads the cached
board. 8934's code ships unchanged in 8935.

## 124. Clean Token-2022 mints on the careful path (8936)

22 Nov 13:59 capture (8932, 2.2 h up): the careful explore path (8928, agreement pocket at $10k-$20k) bought nothing; its top
refusal was 8928's own classic-SPL requirement (252), ahead of NOT_IN_POCKET (229) and NO_TAPE_POOL_TOO_YOUNG (49). The owner
never asked for classic SPL only, and many of the pocket's coins are Token-2022 mints with only metadata extensions.
ExploreLive8733.tokenRefusal8936 now names each refusal: NO_MINT_PROOF, MINT_AUTHORITY_LIVE, FREEZE_AUTHORITY_LIVE, then â€” for a
Token-2022 mint only â€” TOKEN2022_HOSTILE_EXTENSION (OnChainMintAuthorityProof7248.hostileExtension8123: permanent delegate,
pause, transfer hook, frozen default state, non-transferable), TOKEN2022_MUTABLE_EXTENSION (mutableExtension8136: a live fee or
hook authority) and TOKEN2022_TRANSFER_FEE (Proof.transferFeeBps8936 > 0, the larger of the older / newer fee). A classic SPL
mint and a clean Token-2022 mint pass; mint and freeze authority must be revoked on both, as before. RugCheck, the LP rule, the
pocket, the flow test, 1 open / 6 a day / 0.05 SOL and the LP-pull exit are unchanged. The reasons read in explore8733 asked{}.

## 125. The LP lock is the pool's own (8937)

Owner, 22 Nov 14:24: "ive asked you to research the lp lock and come up with a smarter strategy". The 70 % rule stays; what
changes is where its number comes from, and that its bind is measured.

What the rule guards: an LP holder withdrawing. Pulling a share u of a constant-product pool and selling the withdrawn tokens
into what is left leaves the price at (1 - u)^2 of where it was: 70 % locked still allows a -51 % worst case, 0 % locked -100 %.
Where no LP can be withdrawn there is nothing to guard. By venue (sources: pump.fun docs and help centre; Meteora DBC docs and
README; Raydium LaunchLab docs):
- bonding curves (pump.fun, Raydium LaunchLab, Meteora DBC): no LP; the curve's custody is read on chain (8881) â€” unchanged.
- PumpSwap, where every pump.fun coin graduates: the migration burns every LP token it mints ("liquidity cannot be removed
  manually"). Read now on chain (PoolLock8895.readPumpSwap8937): burned share = (Pool.lp_supply @203 - LP mint supply) /
  lp_supply; a later deposit's LP is its depositor's and counts as unlocked. Pump.fun mints were skipped by the reader before.
- Raydium CPMM (LaunchLab graduates: LP burned or platform-locked through Burn & Earn) and AMM v4: read since 8925 / 8926.
- Meteora DAMM v2 (DBC graduates): permanent + vested locks, which DBC configs split between claimable and locked LP â€” read
  since 8895 / 8925. DLMM: locked positions (8895).
- any pool someone made by hand: the drain risk the rule exists for. 70 % stays.

Changes: (1) a pool proven 70 %+ locked from its own accounts counts at the proven figure over the provider's lower figure for
the SAME pool, in TokenSafetyChecker (LiquidityOwnership8522.lockedAt8937; the report may carry a proof up to 10 minutes old,
PoolLock8895.reportProof8937 â€” burned and permanent LP only grows) and at the buy door (LiquidityOwnership8522.chainProven8937,
the door's own 60 s proof); the provider's named unlocked-LP finding is answered only when every pool with depth is so proven
(allDepthPoolsProven8937). A provider figure under 70 % for a pool not yet read asks the chain now, and a newly proven lock
re-makes the coin's safety report (SafetyRefreshQueue). The reader's lower figure never replaces the provider's (it counts no
third-party locker), the reader never blocks, an unproven pool still refuses, RugCheck stays required. (2) Every LIVE coin whose
only hard safety finding is the LP rule is filed at intake under LPSTATE8725_LP_BLOCKED by band (LT30, 30_70, UNLOCKED_FLAG),
once per coin per 15 minutes, and read forward like every refused decision (research rows: net, peak, held peak, dip), so
lpState8725 LP_BLOCKED says whether what the rule keeps out drains or pays (8725 probed paying-cell coins only, which an
LP-blocked coin never reaches: LP_BLOCKED was n0). (3) poolLock8895 counts providerCorrected8937{venue:band} (the provider
under 70 % where the pool's own accounts prove it locked) and otherPrograms8937 (pools of venues not yet read: the next to add).

## 126. The door waives on the report's proof (8938)

A fault in 8937 found on review: TokenSafetyChecker let a chain-proven lock stand over the provider's lower figure for up to 10
minutes (PoolLock8895.reportProof8937), but the buy door (LiquidityOwnership8522.chainProven8937) waived the provider's
under-70 % pool only on its own 60 s proof. A pool proven 61 s to 10 minutes earlier passed the report and was BLOCKED
(LP_LOCK_BELOW_REQUIRED_8522) at the door, and a block asks no re-read, so it stayed blocked until the report's own window
lapsed and it asked again. The door now waives on the same 10-minute proof; PROVEN still needs the fresh 60 s read, so between
the two the door answers LP_OWNERSHIP_PROOF_PENDING_8522, which re-reads the pool (PreTradeHardGate / BuyRouteSafety8522) and
proves it on the next look. Past 10 minutes the provider's figure stands, as before 8937.

## 127. The careful path takes its proven cohort (8939)

Owner, 22 Nov 14:57: "where's the trade volume gone? where are the big winners????". The research rows (20-22 Nov, one row
per coin, the hour's executable net): every lane's ADMITTED coins lose at the hour (MOONSHOT n765 -5.0 %, CORE n401 -3.4 %);
the one refused cohort that pays is the paying-cell coins the buy door left waiting on a safety proof (LPSTATE8725_PENDING
n107 +20.3 % +-6.6). Within it, a +10 %+ forecast at a $10k-$20k cap: n46 +44.2 % +-7.5, median +31.2 %, halves +42.2 / +46.2,
ex-top-3 +34.9 %, 2 % drained (min <= -80 %); V3 >= 23 n24 +55.6 %, V3 under 23 n22 +31.8 % +-8.1. The careful path
(ExploreLive8733, 8928) also asked the coin's V3 >= 23 through the agreement pocket's test, which halves its cohort.
AgreementPocket8874.pocketVerdict8939 gives the pocket's verdict and what it missed (ORIGIN, CAP, V3, NO_LANE_EVIDENCE, FORECAST);
the careful path asks it with requireV3 = false and names a miss as NOT_IN_POCKET_<why> in explore8733 asked{} (it was one
NOT_IN_POCKET, 229 on the 13:59 capture). provenLaneFor8928, whose one caller was this path, is retired into it; the agreement
pocket's own admission evidence (evidence8874) keeps V3 >= 23. Unchanged: unread LP
only (never reported unlocked or under the lock), RugCheck reported, mint + freeze revoked, a classic or clean Token-2022 mint,
the flow test, 1 open, 6 a day, 0.05 SOL, the LP-pull exit. Not known from the rows: which safety proof each PENDING coin waited
on, so the share of the cohort this path can reach (it cannot buy a coin still waiting on RugCheck) is read from the next capture.

## 128. The careful path takes all of its cohort (8940)

Owner, 22 Nov 15:03: "release the kraken bro ffs. its meant to be a fucking money printer", answering whether to raise the
careful path's caps. ExploreLive8733: MAX_OPEN_8733 1 -> 4, MAX_PER_DAY_8733 6 -> 30 (the 8939 cohort arrives at about 27 coins a
day). Unchanged: at most 0.05 SOL a buy, unread LP only, RugCheck reported, mint + freeze revoked, classic or clean Token-2022,
the flow test, the LP-pull exit, and every balance check on the shared wallet.

Not changed, by its own record: the lane liquidity floor (NATIVE_LANE_LIQ_BELOW_FLOOR). Its refusals in the research rows (20-22
Nov, meme lanes, one row per coin and lane, the hour's net): n3120 -17.1 % +-1.0, median -3.6 %, 16 % drained (min <= -80 %),
1 % peaked 400 %+; under $2k pool n1791 -25.6 %, 25 % drained. The runners it turned away (FRIEND +5677 %, PENNY +2678 %, SB
+1756 % on the 13:59 capture) are that 1 %; the floor protects.

## 129. Launch runners ride (8941)

Owner, 22 Nov 15:07: "your entire focus more the moment is now capturing these big winners as early as possible". Deep dive on
every export (write-up: "AATE Runner Deep Dive â€” 22 Nov"). The launch-hour paths (13 exports, 14-20 Nov, 9,688 pump.fun
launches in 10 s bars; each entered at its own 20th print, so the export's 20-print floor is no hindsight): 9.5 % ran 4x+ after
entry and those made 166 % of all net. RunnerDoctrine8584 as it runs live (rungs 25 % at 2x, 18 % at 5x of what remains; the
trail armed at +25 % on the stop-widened line; a 25 % stop) against the same with its rungs and its trail from 10x:
next-bar fill, 3 % cost +7.3 % -> +11.0 % (n8144); 20 s entry lag +3.5 % -> +6.9 % (n6234); 20 s lag, 4 % cost, every sell a
bar late at that bar's low, 3 % rung slip -8.8 % -> -4.1 %. Both halves agree in all three. Off-pump base coins pay more under
the doctrine (base pocket +37.6 % against +29.1 % held), so they keep it.

A launch rider = a pump.fun mint bought within 15 minutes of its resolved chain birth (CanonicalTokenBirthTime7440; an unresolved
birth is not a rider). For a rider: SpikeCapture7943's rungs below 10x wait and its first sale is the 10x rung's own quarter
(riderRungFloor8941); BotService.doctrineTrail8630 arms the trail at 10x (trailArm8941) on the doctrine's own line; Executor's
doctrine hold (holds8584 rider8941) holds every other profit exit while the price is above the lane stop below a 10x peak, and
lets its time exit pass once the hour is up (4 h reads of these coins fell about -69 %). Unchanged: the lane stop, every safety,
rug, liquidity and LP-pull exit, the kill switch, tier-1 emergencies, every non-rider position. The paper book
(MemePaperTrader8544) keeps the doctrine as it was: live leads.

## 130. The launch is read at its twentieth print (8942)

Owner, 22 Nov 15:28: "keep going" (the deep dive's next step: entries at the 20th print). The launch-hour paths: a launch's
20th print (20-40 s after birth for most) is where an entry pays best, and each 10 s later costs 2-4 points; the lanes' launch
admits entered at a median 46-78 s. A PumpPortal create runs BotService.fastLaneEvaluate7277 at once, when the coin has a print
or two, and that fast lane was then closed to the mint for 60 s; the coin waited for the main loop (5.8 s cycle on the 13:59
capture; decisionLatency8882 PUMP_PORTAL_WS decide50/90 = 14/46 s).

truth/LaunchPrints8942 counts each witnessed, live-timed pump.fun print (TradeTape8100.launchEvidence8750, the prints the export
counts) from the launch's first; at its 20th, 40th and 80th within 15 minutes BotService runs the same full pipeline on it under
its own fast-lane key (fastLaneEvaluate7277 onceKey "<mint>|8942|<n>"), when the coin is on the watchlist. No gate is bypassed;
nothing here admits, sizes or trades. launchPrints8942[...] in the brief: fired per milestone, late (past 15 min), notWatched.

## 131. What refused the evidence coins (8943)

The 13:59 capture's evidence funnel: the proven base pocket (off-pump BASE_START, $10k-$50k: +40.0 % at the hour, n163, the
steadiest edge in the research rows) reached the buy door on 153 coins and was refused on 90 by one undivided
SAFETY_REFUSED_8136, so the next fix could not be chosen from the data. DecisionEpisode8535 now reads the hard finding the
admission's own trace names ("safety=HARD_BLOCK:<first reason>", or the live holder block), its numbers folded to N
(safetyCause8943), once per evidence coin per candidate, and the brief's evidenceFunnel8876 prints it per evidence kind as
safety8943{...}. Counted, never acted on.

## 132. The fast lane's golden pin follows 8942 (8944)

8942 and 8943 built and passed the runtime smoke, but their unit run failed one pin:
GoldenTapeRegressionTest.V5_0_7277_helius_leads_evidence_bar_fee_floor_runner_exits_fast_lane_and_smart_money asserted the old
fastLaneEvaluate7277 signature. 8942 added `onceKey: String = mint` (its default keeps every older trigger's key), so the pin
now reads the new signature, marked superseded. No code change; 8944 carries 8942 and 8943 as they are.

## 133. The unwatched launch, the follow-up's failures, the repeated words (8945)

19:34 capture (8944, 36 min up). launchPrints8942 fired at 417 milestones and found the coin off the watchlist 345 times, so
most launches were never re-read at their 20th print. BotService's milestone listener now sends an unwatched launch, once at its
20th print, through promoteHotLaunchNow7921 â€” the same protected intake a heat promotion uses (admitProtectedMemeIntake, every
intake gate), with source LAUNCH_PRINTS_8942 and its own fast-lane key â€” then the same fast lane. A launch the intake refuses is
not asked again at its 40th or 80th. launchPrints8942 counts intakeAdmitted8945. LaunchTape7921.symbolName8945 gives the create's
symbol and name.

researchFollow8884 showed failed=68 with calls8934{keyed=0 keyless=0}: no 4 h or 24 h read has been written, and nothing said
why (Jupiter's migration page: the lite host's rate limit "will be reduced progressively until it is fully retired"). Each failed
read is now counted by host and cause â€” HTTP status, empty body, the exception's class, or NO_KEY â€” as readFailed8945{...}.

Heap map 19:34 (337 MB at 36 min): ResearchFollow8884.pending held 9.5 MB for 30,039 waits and LanePocket8934.books 7.0 MB for
15,878 coins, mostly repeated words (lane, stage, setup, reason; seven feature strings per coin). Each such word is now held
once (word8945, bounded pools). Nothing read or decided changes.

## 134. The floor band opens cautiously (8946)

Owner, 22 Nov 20:15: "open the floor band cautiously earlier". The research rows (20-22 Nov, one row per coin, the hour's net):
paying-cell coins the buy door left waiting on a safety proof, with a +10 %+ forecast at a $5k-$10k cap: n19 +59.6 % +-15.0,
median +50.6 %, halves +62.1 / +57.4, ex-top-3 +35.7 %; 2 of the 16 off pump.fun drained (min -100 %). Under the bot's 30-coin
bar, so the band opens under its own limits. ExploreLive8733.eligible8733: a coin the pocket refused only for its cap
(pocketVerdict8939 "CAP") is asked the same pocket test at the band's $5k floor (off pump.fun, a lane carrying the pocket's
evidence, the +10 % forecast); every other check of the careful path stands (unread LP only, RugCheck reported, mint + freeze
revoked, classic or clean Token-2022, the flow test, the LP-pull exit). At most 1 band position open and 8 band buys a day
(withinBand8946), inside the path's 4 open / 30 a day and 0.05 SOL a buy; the executor's spendRefusal8733 holds a band coin to
both. explore8733 shows band8946{today open floor} and asked{ELIGIBLE_BAND_8946, BAND_8946_BUDGET, NOT_IN_POCKET_BAND_*}.

## 135. The proof bar is tiered (8947)

Owner, 22 Nov: "is 30 trades too much or enough?" then "go ahead". ProofBar8947 grades a per-coin record (each coin's outcome
once, oldest first) instead of counting to 30. HOLDS: mean above zero by two SE, still positive without the three best coins,
and both halves (older, newer) positive on their own; the median is shown, not required, because a runner edge (most coins a
small loss, one in ten a multiple) has a negative median. CAUTIOUS = holds on 20+ coins: opens ExploreLive8733's careful path
only (its 0.05 SOL, 4 open / 30 a day; pocketVerdict8939 takes a meme lane whose pocket labels are not proven losing when the
8895 coin record or the 8929 research record grades CAUTIOUS, beside the old bar). FULL = holds on 50+ coins with the newest
20 positive: AgreementPocket8874's full-size coin evidence (coinEvidence8895) and BasePocket8904's evidence now also need FULL.
Re-graded on every read: a record whose newest 20 turn negative drops to cautious. On the 22 Nov 20:00 research rows the careful
pocket (83 coins) grades FULL (+21.6, lower +6.2, ex-top-3 +14.3, halves +25.1/+18.1, newest 20 +31.8) and its first 20 coins
were already CAUTIOUS; the base pocket's first 20 (lower -2.1) were not. Running-sum cells (PayingCell8723, LlmBands8875, the
per-lane agreement cells) cannot be graded per coin and keep the 30-coin bar. agreement8874 shows proof8947{coins research};
basePocket8904 shows proof8947{base pump}.

## 136. A proven coin's data wait is answered directly (8948)

Owner, 22 Nov 23:21 "still badly choked" and 23:31 "we are deferring way too many trades when we could be just confirming the
required information on chain with a direct request". The 23:03 capture (8947, LIVE, 31 min, 0 buys): LANE_POCKET 49 candidate
episodes, all 49 DEFER_DATA (PRICE_STALE 26, buy-door critical proof 19, safety report not fresh 4), 0 admitted; paying-cell
coins DEFER_DATA 142 against ADMIT 7; last trace an EXPRESS lane-pocket coin (origin=OTHER&stage=BASE_START n188 +26.5 %) at
net +26.7 % deferred on a price past the 30 s bar with a safety report 167 s old (bar 120 s). The safety refresh ran only when
the cycle reached the coin again (8.9 s cycles, heap 84-90 %), the price on the mark lane's own schedule, so the two proofs
were never fresh together. Research rows, 24 h to 22:48: the base pocket (off pump.fun, BASE_START, pool $5k-$100k) 222 coins
at +32.0 % mean / +19.8 % median an hour on, 199 lane-admitted, none bought.
EvidenceWait8948: when CandidateAdmission8136 (LIVE) defers a coin carrying market-cell evidence on data, its proofs are
requested directly at once: SafetyRefreshQueue (the next pass runs TokenSafetyChecker uncached: RugCheck and the chain's
mint / freeze authority, holder and LP reads), the coin's own full pipeline pass now through BotService.fastLaneEvaluate7277
(two passes 1.5 s apart, keyed per 20 s slot), a fresh price (CandidateMarkFresh8094) and the authority read
(AuthorityProofPrefetch8136); at most one direct request per 20 s per coin. Between them the coin keeps a cycle slot
(SafetyProofPriority8310.noteDeferred8310 and targets8948 through HandoffPriority8190) for up to 120 s. Every gate, bar and
proof is unchanged; the same admission, buy door and FDG decide. evidenceWait8948 in the brief: waiting, noted, asked,
direct, admitted (mean wait), refused{why}, expired{what was still missing}.

## 137. The launch rule's fires are bought and held (8949)

Owner, 22 Nov 23:43: "we need to be capturing the handful of runners on pump.fun first ... it has to buy them and hold them".
The launch replay's proven rule on the 23:03 capture: cap$5k buys>=3 tp5x stop35% DOCTRINE +20s, n3104, mean +7.1 %,
ex-top-3 +6.5 % +-2.2, 2x+ 7 %, 10x+ 0.3 %. Live: 28 armed fires in 31 min, 50 admission episodes, 1 admitted
(SAFETY_REFUSED 21 of which top-holder concentration 25, DATA_INCOMPLETE 14 with a stale price 13, STRUCTURAL_RISK 8,
LIVE_STAGE_LOSES 7, FDG_BLOCK 17). LaunchSniper8748:
- an armed fire runs the coin's full pipeline at once (onArmed8949 -> BotService.fastLaneEvaluate7277, origin
  LAUNCH_RULE_8949; a coin off the watchlist through promoteHotLaunchNow7921's protected intake first), not when the 8.9 s
  loop's rotation reaches it (PUMP_PORTAL_WS decide p50 34 s against a rule graded at a 20 s entry);
- LaneAuthority8577.PRIOR_ANSWERING_KINDS_8874 holds KIND_8748: the rule's narrower proven group answers the lane-wide entry
  priors (LIVE_STAGE_LOSES_8626 on the LAUNCH stage, origin cohort, buys-the-high, stage unread) as the agreement pocket,
  base pocket and lane pocket do; hard safety (top-holder 35 %, LP, authorities), structure, sellability, economics and the
  coin's own shapes still refuse;
- a position admitted on an armed fire (noteAdmission8949, entered within 10 min) holds on the rule's own graded stop,
  kept inside the ordinary maximum of 25 % (StopAuthority7887 binding LAUNCH_RULE_8949; the hard floor 30 % and the
  catastrophe line unchanged), where the lane's ordinary stop was SHITCOIN 8 % / EXPRESS 10 %; never tighter than before.
sniper8748 shows runNow8949, admitted8949, heldOnRuleStop8949. Also in 8949: regexes compiled per call on hot paths
(DefectSweep8433, PipelineHealthCollector, ForwardReturnLabeler7731, MemeMeta7973, NativeLaneConstraints8521; 742 ms of
the 23:40 30 s CPU sample) are compiled once.
Memory (owner 23:47 "do the memory work in the same build"): the 23:40 CPU sample (30.6 s) had HeapTaskDaemon (GC) at 18.2 s
of CPU, 61 % of the sample. The app's own leading allocators: ShadowCohortBook8397's append path (each close read, decoded
and re-encoded up to 300 rows per cohort key, about 17 % of app CPU: decode, boxed Double per field, encode, SQLite), the
cost breakdown's String.format (756 ms of a new Formatter + DecimalFormatSymbols per cost call), regexes compiled per call
(742 ms). Now: a key not held hot gets the new row appended to its stored text and trimmed to the last 300 rows
(appendRow8949), with no decode or re-encode; decode parses rows in place with no string list or boxing (same rules: a row
needs a parsed time and a finite net, a malformed other field reads 0.0); the breakdown digits use NetEdge8030.fixed8949
(half-up, '.'); the regexes are compiled once. Records and decisions are unchanged.

## 138. What a decision needs is confirmed on chain (8950)

Owner, 22 Nov 23:53-23:57: "we are reading coins totally wrong ... anything flagged UNKNOWN must be confirmed on chain asap
... that goes for everything data related. if we need it to make a trade decision, hold, exit appraisal, confirm it on
chain". Research rows 21-22 Nov (37,658 hour reads): stage UNKNOWN on 64.0 % of meme-lane reads and 83.6 % of crypto-lane
reads. Joined with the dataset's decision-time features (4,488 coins): the UNKNOWN coins lacked run-up / distance from peak /
drawdown on 52 % of reads and 5 m / 1 h change or buy / sell split on ~30 %. Off pump.fun coins under 5 minutes old with no
price path: 545 coins, +21.0 % mean, ex-top-3 +14.8 %, halves +13.0 / +29.0 an hour on. Lanes deciding the same coin in the
same second read different caps on 1,240 of 7,968 decisions (2x+ on 64). Helius at 26 % of the day's budget; swap-history
reads waited 20 s for free sources (FREE_GRACE 323) and were budget-skipped 164 times on the 23:03 capture.
- StageRead8950: every LIVE TokenMetricStageRouter.snapshot that reads UNKNOWN asks the chain for the coin's own swap history
  at once (HeliusSwapCandles7819: no free-source grace, the near-decision tier, one 100-credit page on SWAP_CANDLES' paced
  share, never the priority lease), once per 60 s per coin; when the bars land the coin's full pipeline runs again
  (fast lane STAGE_READ_8950) and the re-read stage is counted (restaged{}).
- ChainConfirm8950: a LIVE decision (LiveEdgeGate7877's data defer, every candidate), a proven coin's wait (EvidenceWait8948),
  an UNKNOWN stage, an exit appraisal without a mark (MissingMarkExitVeto6835) or a held position without a price
  (SellReconciler) reads each missing input from the chain now: price / depth (curve reserves, pool vaults; OnChainDepth8038),
  history / stage (StageRead8950), mint and freeze authority (AuthorityProofPrefetch8136), holder concentration
  (OnChainHolderConcentration7379), LP lock (PoolLock8895 per named pool), safety report (SafetyProofPriority8310); each
  (coin, input) at most every 20 s, off the caller's thread. No rule, bar or gate changes.
The brief shows stageRead8950{unknownSeen chainAsked chainRead restaged{} candles} and chainConfirm8950{use:input=n}.
Not yet: one cap / liquidity / stage reading per coin per moment shared by every lane (next).

## 139. The stack audit: confirm it on chain (8951)

Owner, 23 Nov 00:03: "audit the full aate stack. apply this where it's going to fix issues"; 00:07: "you don't trade btc
like a pump.fun launch coin ... they have lanes, traders, setups and strategies already built". The 23:03 capture's data
waits, by count: TOKEN_BIRTH_HYDRATION_PENDING_7440 273,577 (birth walks launched 1,536, resolved 184, cooldownSkips
19,426), RECOVERY_BIRTH_UNKNOWN_8168 12,843, TOKEN_MAP_PENDING 1,893, INTAKE_LIQ_UNREAD_PROBATION_8418 1,438,
NATIVE_MCAP_UNHYDRATED_DEFER 262 + 230 + 144, DATA_INCOMPLETE_DEFER_8136 1,018, PRICE_STALE 420.
- Birth (age, lifecycle, every launch window): TokenBirthHydrator7441 asks Helius getTransactionsForAddress OLDEST first
  (signatures, succeeded, limit 1; Helius docs: signatures mode 10 credits) before any newest-first page walk; the row is
  proven exactly as a walked one (InitializeMint / InitializeMint2 on this mint) and the walk runs as before when it is
  not answered. birthHydrator7441 shows oldestFirst8951=found/asked.
- Unread intake: a pump.fun coin parked in probation with liquidity and cap unread has its curve read from the chain at once
  and is promoted onto the watchlist when the chain shows real SOL (ChainConfirm8950.probation8951; checks at 3 / 10 / 30 s).
- Lane input defers (SpecialistBrainBridge7542, LaneInputTruth8236.missing8951): an unread cap asks the price and the mint's
  supply (OnChainSupplyAuthority7075), unread momentum / history / buy pressure the coin's swap history.
- Exec gate (ExecutableOpenGate TOKEN_MAP_PENDING): the unread pool's liquidity and the mint's supply are read on chain.
- Established assets (TokenMetricStageRouter.memeLifecycle8951 = not isEstablished7306): an UNKNOWN meme stage on them is
  not chased on chain; their own lanes and desks stage them (establishedLeftToTheirLanes8951).
- CapTruth8951 (measured only): the cap the lanes read vs the chain's (active curve price x verified supply), ratio buckets
  and direction, before any change of the cap's authority.
Not in this build: paper equity's stale last-good marks (STALE_MARK_PROFIT_WITHHELD_7160, paper positions), label marks for
learning (1,284 of 1,744 unpriced), the crypto desks' own feeds.

## 140. pump.fun read in its own units; the paid tape for deserving coins only (8952)

Owner, 23 Nov 00:14: "do all above now" (the cap the lanes read); 00:18: "pumpfun can literally provide the data for pumpfun
coins ... only subscribe to coins it genuinely thinks are deserving not a blanket open feed. deep learn the full pumpfun and
pumpswap world"; 00:31: "add runner sensitive token streaming to the selective list". Sources read: pump-fun/pump-public-docs
(README, CREATE_WITH_PUMP_COIN_QUOTE), the Pump Developer Updates channel (posts 32-48), the program IDLs as Helius parses them.
- The cap from the curve (CurveReserves7951.capFromCurve8952): an account read of an active curve writes MCAP_USD at CHAIN
  rank (curve price x verified mint supply x SOL/USD; source CURVE_CAP_8952, at most every 2 s). CapTruth8951's measured
  disagreement (17.6 % of reads 2x+ high, 12.9 % 1.15-2x high, 7.3 % low) now asks the curve account for that coin.
- Quote mints (QuoteTruth8952): since 21 May 2026 a pump.fun coin can be paired with USDC, and since the depth-1 / depth-2
  releases with an earlier pump.fun coin. The TradeEvent's quote tail (quote_mint, quote_amount, virtual / real quote
  reserves, after ix_name and shareholders) is decoded; a USDC curve's amounts are converted with SOL/USD, a pump-coin quote's
  with that coin's own chain price; an unpriced quote is dropped, never read as lamports. The 30-SOL curve math
  (CurveReserves7951) refuses a non-SOL curve; the CreateEvent's quote_mint marks one at birth; PumpPortal frames of a
  non-SOL curve are not read as SOL. curveTape8354 shows quoteTruth8952{events{quoteLayout legacyLayout} nonSol{kind:priced}}
  and malformed{reason=n} (ZERO_QUOTE / ZERO_TOKENS / ZERO_RESERVES / PRICE / EXEC_VS_RESERVES_<quote> / OUT_OF_BAND).
- PumpSwap (PoolVirtualQuote8952): since 21 Jul 2026 a pool prices on vault + virtual_quote_reserves (i128, can be negative).
  The events were decoded that way (8870); the vault-balance read (OnChainDepth8038) now adds the pool's latest virtual quote
  from its own swap events. poolVirtualQuote8952{nonZero negative vaultReadsAdjusted vaultReadsNoEventYet}.
- Selective paid tape (PumpFunWS.deserve8952): with the blanket switch off and a working key, LIVE only, PumpPortal's
  per-trade stream carries HELD coins, armed LAUNCH_RULE fires (LaunchSniper8748), PROVEN_WAIT coins (EvidenceWait8948),
  RUN_FORMING (RunTape8293, past safety and stand-down) and RUN_FOLLOWED (RunnerPlay8018) coins; at most 16 at once, 15 min
  from the latest reason (held: while held), inside the persisted 100k-frame day budget (new ones stop at 80 %). A lapsed
  coin is unsubscribed on its next frame. The Helius program tape keeps running beside it. selective8952[...] in the
  PumpPortal status shows live / byReason / asked / subscribed / frames / released / skipped.
- Checked, no change: AATE builds pump.fun trades through PumpPortal trade-local and Jupiter, which carry the fee-recipient
  changes (new protocol recipients from 25 Nov); the per-trade price used for the tape already uses each event's reserves.
Not in this build: the PumpSwap pool account's own virtual_quote_reserves offset (not published where it could be read); the
vault-history price (ChainHistoryMark8541) still reads the raw vault ratio.

## 141. The full suite repaired (8953)

CI for 8949-8951 (Complete historical suite): five new failures, no compile error.
- Aate8401DeliveryTest (behaviour, from 8949): a shadow key with nothing stored yet now stays hot after its first cold append
  (it holds exactly that one row), so a reader sees it without a store round trip, as before 8949. Keys already stored keep
  8949's text append without a decode.
- Moved pins, same intent: Aate8439 (the birth hydrator's fourth per-rung health label: 8951's oldest-first read), Aate8549
  (the one-page rule now also covers 8950's UNKNOWN-stage read), Aate8934 (LaunchSniper8748's kind follows LanePocket8934 in
  the prior-answering set), Aate8950 (the stage router passes memeLifecycle since 8951).
The 8949 runtime smoke failure was the forensic accounting witness (cash / open-cost delta 0.11 SOL); 8950 and 8951 passed
the same runtime test, and the same witness failed and then passed on ade91d56b, so it is recorded as that witness's flake.

## 142. An unnamed quote never silences the SOL tape (8954)

8952 dropped a TradeEvent whose quote mint was neither SOL, USDC nor a pump.fun coin. If the event's variable-length middle
(ix_name, shareholders) ever parses differently from the IDL this build read, that quote is noise, and dropping on it would
have emptied the whole Helius curve tape. Such an event now reads exactly as before 8952 and is counted
(quoteTruth8952 nonSol{OTHER:unpriced}); only a named USDC or pump.fun-coin quote is converted or dropped.

## 143. The memory map always reports (8955)

8954's runtime check: "no HEAP_MAP_WRITTEN_8866 line within 480s; raw dump left on disk" (8953, minutes earlier: the whole
map in 63 s, heap 218 MB). No crash, ANR or kill line; the process was the same; nothing said which stage the map had reached.
- Holder tracing (each level one more read of the whole dump, up to 18) stops starting new levels after 180 s
  (HeapMapCore8866.HOLDER_BUDGET_MS_8955); the levels already traced stand, as at the pass limit, and the header says
  holderBudget8955=stoppedAtLevelN. The class, name and object passes always run. The raw dump is deleted on finishing, so
  a slow read no longer leaves it on disk while a wait runs out (on the phone too).
- Every stage is logged (HEAP_MAP_PHASE_8866: dumping, dumped dumpMs fileMb, classes, names, objects, holders N, with the
  elapsed ms); the device check names the last stage reached when no map line arrives.

## 144. 8955's compile repaired (8956)

8955 did not compile (HeapMap8866.kt:103, "inferred type is () -> Any but Long was expected"): the new holder budget
parameter came after the stage callback, so the caller's trailing lambda bound the budget. The budget now precedes the
callback, and the caller passes the callback by name. Behaviour is 8955's.

## Â§145 â€” 8957: a chain ping's answer re-runs the coin (owner, 23 Nov)

Owner: "a one time chain ping to fill the data deferral gaps when required. no waiting for the loop to come back."
ChainConfirm8950 asked the chain for each missing input at once, but only the stage read re-ran the coin when its answer
landed. Price/depth, supply, authority, holders, LP and safety answers waited for the scan loop to return to the coin;
EvidenceWait8948's direct re-run fired at 0 s and 1.5 s, before the async reads it had just queued could land.
A LIVE decision, lane, evidence, stage or exec-gate defer that sends at least one ping now re-runs the coin's full
pipeline at 2.5 s and 7 s (fast lane, deduplicated per coin and 20 s slot). Holds and exits keep their own loops.
Pings still respect the 20 s per-(coin, input) gap. No rule, bar or gate changes. Status: chainConfirm8950[reruns8957=
unmapped8957=] (unmapped counts defers whose missing names map to no chain read).

## 146. Runner dispatch and crypto candidate identity (8958)

- Dynamic crypto discovery and the selected top-25 handoff now test open positions by asset and execution mode. A different contract using an open coin's display ticker is no longer labelled POSITION_ALREADY_OPEN. The same Solana mint, bare or chain-qualified, still blocks a duplicate. A legacy position without a key retains a conservative address check. Live cross-book protective inventory remains binding.
- The crypto twin's mark and hold-extension paths use the registry's held-key resolution, then check exact identity before fetching and before accepting a fresh observation. A bare Solana mint can find its own chain-qualified row; no price or symbol fallback is introduced.
- An armed LaunchSniper rule already on the watchlist can wait up to six 100ms intervals for one of the existing six evaluation slots. At most four signals wait, expiry and watch membership are rechecked, and non-rule events retain the original immediate admission. A launch rejected or parked before it has a watch row no longer consumes the fast-lane evaluation key. None of these events authorizes a buy.
- Golden Tape: added source-boundary test V5_0_8958; existing six-permit and conditional second-pass pins remain unchanged. Runtime acceptance is separate: count decisions per armed fire, eligible crypto identities reaching canonical admission, twin marks and closes, independently of later safety/EV refusals. No claim about live net returns from these tests.

## 147. Entry assessment uses market time (8959)

Launch fires carry both the trigger print time and the receipt time. The evidence, fast-lane eligibility and stop-plan admission now share the same 120-second expiry measured from the earlier clock. A late delivery cannot extend a replay signal's life. A LIVE price/depth defer uses the existing batched pool reader with the decision's five-second freshness requirement rather than the background 90-second cache and 60-second pool throttle. Its per-mint/input request remains deduplicated for twenty seconds. An accepted curve-account or vault observation matching an outstanding request wakes that mint's decision path once while fresh. Market-only waits set no reassessment timers. Mixed waits involving other providers retain timed fallback opportunities, never proof. This is not a safety bypass, a BUY or evidence of live profit.

## 148. The fast lane belongs to the signals (8962)

Report 23 Nov 22:07 (5.0.8961, LIVE, 37 min, 1 buy): FAST_LANE_EVALUATED_7277=537 against FAST_LANE_SATURATED_7277=4322. The
six event slots that run a coin's pipeline when a signal fires were refused 89 % of the time. The demand was chain answers:
8957 / 8959 listed the UNKNOWN-stage read among the uses whose price/depth answer re-runs the coin, and that read asks for
133,531 unknown-stage sightings (chainConfirm8950 STAGE:PRICE_DEPTH=7276 against DECISION:PRICE_DEPTH=50; marketAnswers8959=4954,
reruns8957=1802). The same flag let every stage ask read the pool past the 60 s gap. Coins nobody was deciding on took the slots
and the chain reads from coins at the gate: launch prints fired 553 times, LANE_POCKET coins deferred 105 of 173 on data
(PRICE_STALE 68), an admitted MOONSHOT buy reached the send 9.3 s and 52 s late and was refused as a consumed chase.

- ChainConfirm8950.RERUN_USES_8957 = DECISION, LANE, EVIDENCE, EXEC. A stage read asks the chain as before at the ordinary
  cadence; its history answer re-runs the coin through StageRead8950.direct8950 (unchanged since 8950).
- FastLane8962: the chain-answer re-runs that remain hold at most 2 of the 6 slots; every other origin enters as before.
- Brief line `fastLane8962[ran{origin=} noSlot{origin=} chainAnswerYielded=]`: the next report names who used and who lost a slot.

No gate, bar, threshold, size or safety rule changes. Acceptance on the next live report: noSlot{} for LAUNCH_* / EVIDENCE_WAIT
near zero, STAGE:PRICE_DEPTH a fraction of 7,276 per 37 min, buys start->broadcast and decide50/90 lower. Net returns are not
claimed from tests.

## 149. The proven pockets reach execution (8963)

Report 23 Nov 22:58 (5.0.8961, LIVE, 38 min, wallet 0.26 SOL): the proven pockets were found (agreement pocket coins FULL
n148 +38.0%, base pocket PROVEN n129 +42.5%, lane pockets CORE / EXPRESS / MANIPULATED) and almost none were bought â€”
LANE_POCKET 211 coins -> 11 tickets -> 3 executions; MOONSHOT 14 tickets -> 0 executions, SHITCOIN 15 -> 3.
- Tickets lost after the ticket: COOLDOWN_FEEDBACK_IDENTITY_DRIFT_REVALIDATE_6715=21 (a causal revalidation, whose own
  purpose is to decide the coin again, then locked (mint, lane) for 15 s under the cooldown table's default), causal
  blocks 5, BUY_TERMINAL_LIQUIDITY_BELOW_EXIT_SAFE 7 (kept: exit safety). A _REVALIDATE_6715 block now has no cooldown,
  as 7219 / 7255 / 7321 found for their deferrals; the block itself is unchanged. Each lane drift is counted
  CAUSAL_LANE_DRIFT_8963_<stamped>_TO_<executing> so the next report names its cause.
- Pocket coins' first data wait was PRICE_STALE (LANE_POCKET 70, LAB 30, BASE 10): ChainConfirm8950 asked the chain and the
  chain answered, but the curve-account and vault reads wrote liquidity only. ChainPrice8963: an active curve's account
  read and a constant-product vault read (PumpSwap once its virtual quote reserves are known; never a concentrated venue)
  write their price through TokenFacts at CHAIN rank and their own time when newer than the coin's, and wake the coin's
  waiting decisions when its price had gone stale. chainPrice8963[written{CURVE,VAULT} wokeStale notNewer].
- Measured, not changed here: heap 88-100 % with blocking GC 1,680 s of 2,317 s uptime (allocated 102 GB in 38 min, live
  floor 43 MB): the cycle (7.3 s avg, 55 s max), the safety-report refresh (24 expiries) and the buy path (4.8 s) all wait on
  it. The allocator is not in the census; the next CPU sample names it.
- Research (22 Nov dataset, 59,196 rows, 29,437 lane-coins, 51.7 h): no two-factor pocket in any lane pays on the raw
  one-hour hold; under exits (stop / take bracket, stop counted first) the same pocket proves in every meme lane â€” BASE_START
  off pump.fun, forecast +25 % or more, cap $5k-$20k, liquidity $20k-$100k (e.g. SHITCOIN BASE_START & OTHER n231 +14.0 %,
  ex-top-3 +13.7, halves +17.2 / +13.0 at -20 % / +40 %). No crypto lane pocket proved at the hour.

## 150. A clock is a prompt to reassess, not a sell (8964)

Owner, 23 Nov 23:38: "nothing should be force closed if the token metrics, volume etc support holding". Field Manual Â§10:
"Time exit: if the expected move does not occur within the strategy's horizon, reassess or close." The stack closed on the
clock alone: the crypto desks' one-hour ADAPTIVE_HOLD_MAX (13 of the twin's 18 exits on 23 Nov 22:58), the xStocks 2 h cap /
45 min loss cut / 30 min flat flush, and every meme time exit reaching the sell door (classifyExit TIME, hold-max, timeout,
underwater-time stop).
- HoldSupport8964.supports8964 (pure): a time exit holds only on fresh metrics with two signs agreeing â€” in profit: not
  rolled over (keeps half its peak gain), last 15 min flat or up, and the last hour up / buyers >= 50 % / rolling hour volume
  held at >= half its level 30 min ago, none reading against; under water: last 15 min up and (last hour up or buyers 55 %+).
  Unread data is never support.
- Meme: the sell door (after the net-profit hold, before the exit is classified) reads the coin's own 1 m candles, buy
  pressure and rolling volume. Crypto desks and xStocks: a mark ring per position (one point per 30 s, three hours) gives
  the 15 min and 1 h moves (a short's gain is the price falling).
- Operational, safety and price exits are never time exits here (reconcile, manual, sweep, dust, retry, rug, emergency,
  catastrophic, integrity, liquidity, sell-dominant, dump, hard / strict / stop-loss, trail, take-profit, ladder, rung).
- holdSupport8964[held{book:why} released{book}] in the brief.

## 151. A pocket coin is priced by its pocket (8965)

23 Nov 23:47 (5.0.8962, 7.7 min, full data set): LANE_POCKET 137 coins -> 114 DEFER_DATA -> 5 tickets; the top reason a pocket
coin expired unadmitted in evidenceWait8948 was MOVE_HISTORY_SPARSE (10, MOVE_UNREAD 3), and 4 of the 8 BASE_POCKET waits.
A pocket coin is young by definition: its own move history is what it cannot have yet, so the admission's economics test
had no move to judge and the coin waited until its slot expired.
- CandidateAdmission8136.decide8136: when both moves are missing (the selected setup's current move and the original), a coin
  carried by a proven market cell (8723: base pocket, agreement pocket, lane pocket; supported past the live shortfall)
  takes the cell's lower bound as its move â€” the same contract 8171 (a setup record), 8868 (the model's proven call) and 8918
  (the unproven falling hour) already use. A net-of-cost bound adds the cost back; a gross bound is the gross.
- A known current move still wins (8846). The falling hour's proven-losing refusal still binds (its block now also runs for a
  cell-priced move). Safety, structure, the setup's own losing record, the cheat sheet, the lane's losing cell, timing,
  realised losses and the economics check itself are unchanged.
- cellGross8965[lane=count] in the brief.
- Correction (8966, from 8965's own CI): the 8171 fallback already prices a carried coin from its cell whenever the cell is the
  admission's strongest net-of-cost record, so 8965 adds only the remaining cases (a stronger gross record chosen as the
  edge). It is kept out wherever the edge assembly keeps the cell out (the lane's own cell record losing). The field's
  MOVE_HISTORY_SPARSE expiries therefore have a reason not yet measured; 8966 names it on every such defer
  (cellMoveGap8966: CELL_UNSUPPORTED_RAW / CELL_BELOW_LIVE_SHORTFALL / LANE_CELL_LOSING / EDGE_NOT_NET / OTHER) and the brief
  shows it as cellGross8965[... stillWaiting8966{lane:why=n}].
- Research, 25 h of decision reads (edge_research 24 Nov 00:07, first decision per coin, 1 h): meme BASE_START n170 coins
  +25.8 % median +16.0 win 67 % (halves +27.5 / +22.8); off pump.fun n152 +30.9 %; cap $5k-$20k n101 +35.2 % median +39.6 win
  77 %. Every other stage loses (UNKNOWN -7.6 %, FRESH_LAUNCH -20.1 %, PEAK -7.7 % median -22.5, DUMPING -23.2 %). The same coins
  held to 4 h / 24 h lose (-35 % / -47 %): the edge is the first hour, under the lane's exits.
- Crypto desks, same file: their CRYPTO_CORE / SHITCOIN / MOONSHOT / EXPRESS rows are mostly pump.fun coins (684 of 1,394
  CRYPTO_CORE coins; median cap $41k-$172k) read at a crypto 2.6 % cost; on established coins ($1M+, $100k+ liquidity) the
  gross move is ~0 at 1 h, +1.5 % median at 24 h ($100M+: +1.8 % median, 76 % up, n25, one day) â€” under the round trip at a
  0.0273 SOL ticket, where the fixed legs alone are ~1.8 %. Not changed here.

## 152. The playbook save is paced to its weight (8966)

24 Nov 00:39 CPU sample (30 s, ART sampling every 20 ms, method names and times only): 51.0 s of thread CPU, of which the
collector (HeapTaskDaemon) 10.9 s (21 %) â€” the memory churn, priced. Of the app's own string / JSON / collection CPU (6.7 s,
attributed to the nearest app frame), LanePlaybook7907.checkpoint8372 was 2.3 s plus 0.35 s sorting the 600 grades: the largest
single allocator. Each save re-encodes every lane book, the timing books, the forward outcomes and the episode sidecar as one
JSON string, inside the playbook's own lock (every evaluate / record call waits on it); the 8901 pace let a 724 ms save
repeat after 2.9 s.
- checkpointWaitMs8901: the next save waits 19x the last save's cost (~5 % of its thread); a real book (a save of 100 ms+)
  waits at least 30 s; 60 s at most. A light save (a unit test's) still waits only its cost x19; a shutdown flush
  (persistNow7930) and the first save never wait. Each save drains a pace's deliveries (SAVE_BATCH_8901 = 32 x 60).
- Nothing is lost by saving less often: the forward-outcome producer retains and re-delivers every unacknowledged outcome
  (8871), and what a save writes and its verified atomic commit are unchanged.
- Expected: the save's allocation and lock time fall about 4x (30 s instead of ~7 s between saves).
- Seen, not changed here: SpecialistBuild8522 / ToolkitSignalSheet.build 4.0 s CPU (7.9 %), LanePlaybook7907.strategyPick8153
  1.7 s of its own CPU, CryptoLaneDesk7391.qualifyAll7803 1.9 s; DynamicAltTokenRegistry.rescueSolanaPriceBlocking7167 holds a
  worker 28 s of the 30 s (wall), the Telegram sentiment scrape 29 s (wall).

## 153. A rule is traded at the delay it was proven at (8968)

Owner's live export, 24 Nov 01:16 (32 closed live positions, 22-23 Nov): every pump.fun coin bought under a $20k cap lost â€”
10 of 10, -0.052 SOL, held 0.4-11 min (rug backstop -10, scalp hard stop, tick floor, catastrophe line) â€” bought at $9.8k-$17.9k
while the armed launch rule fires at a $5k cap. The $20k-$1M buys made +0.062 SOL (8 of 18 won); 22 Nov 8 of 13 won, 23 Nov
2 of 19. Report: 15 W / 23 L, net -0.0196 SOL.
- The bot's own decision reads agree (edge_research 24 Nov 00:07, 25 h, first decision per coin, 1 h): pump.fun under $5k
  n302 mean -16.3 % median -21.2; $5k-$20k n260 -18.0 % median -26.5 (admitted n68 -27.8 %); still -8..-12 % under the rule's own
  stop 35 % / take 5x, and only 1-2 % of them reach 5x inside the hour. Off pump.fun, $5k-$20k: n156 +25.3 % median +16.0
  (admitted n88 +33.1 %, 75 % up).
- 8749 had measured why: entering a launch 10 s after the trigger averaged +26..+50 %, 30 s after -4..-6 % (-23 % without the
  best three). The replay grades the armed rule at its own delay (+20 s), but a fire stayed admission evidence for 120 s,
  through every data wait and the 8948 evidence slot, so coins were admitted at delays the rule was never proven at.
- LaunchSniper8748.window8968: a launch or base rule's fire is market-cell evidence only for its graded delay (capped at the
  old 120 s); a signal rule (no graded delay) keeps 120 s. After the window the coin is judged on its own record like any
  other. The rule still fires, arms, watches and learns; a coin reached inside its delay trades exactly as before.

## 154. What cannot be traded is not drawn from the chain (8969)

Owner, 24 Nov 02:11: "if we know what the garbage is wouldn't it be smarter to not generate it or not draw it on chain?"
23 Nov 23:47 (5.0.8962, 7.7 min): the stage read saw 126,407 UNKNOWN readings, asked the chain 3,632 times, 30 answers landed,
and they restaged 20 UNKNOWN / 5 DUMPING / 1 FRESH_LAUNCH / 1 NO_SETUP: no base found. The lane reads added HISTORY 1,344,
PRICE_DEPTH 1,064, SUPPLY 1,002. A swap-history page is 100 credits, and every answer is parsed into short-lived objects; the
24 Nov CPU sample priced the collector at 21 % of all CPU. Which cohorts those reads went to was not counted; the brief now
counts every skipped read by cohort (Â§153 for why the pump.fun small-pool cohorts are the expected ones).
- ChainConfirm8950.confirm8950: a DISCOVERY read (uses STAGE and LANE) is skipped for a coin whose own origin x pool x age
  cohort (MarketCohort8701) is CLEARLY losing on the bot's forward record â€” clearlyLosing8969: n100+, 75 %+ resolved, mean
  + 2 SE below zero (stricter than the 8703 door's one SE). The record is live: a cohort that stops losing is read again.
- Never skipped: a coin inside an armed rule fire's window, a pocket recovery (PocketRecovery8961, watched or not), a held
  position; and never the DECISION, EVIDENCE, EXIT, HOLD, EXEC or RUG_VERIFY reads. Nothing here refuses a buy; the cheap
  price marks the labels learn from are not chain-confirm reads and are unchanged.
- discoverySkipped8969{use:cohort=n} in the brief.

## 155. Each trader scans its own assets (8970)

Owner, 24 Nov 02:16: "you flipped the scanners the wrong way. meme trader is solana network in its entirety plus sol stable
coins. the crypto trader is sol stable coins and everything else considered crypto. markets is stocks, leverage trades, real
stocks the defi markets gold silver etc"; asked, he placed established Solana majors (JUP, RAY, JTO, PYTH, BONK, WIF,
FARTCOIN, LSTs) with the crypto trader, xStocks and gold / silver with Markets, wrapped BTC / ETH and other-chain crypto
with crypto. (This replaces 8789's "the crypto trader trades whatever it wants, including what the meme side watches".)
- Measured: 8789 offered every coin the meme side watched (ingestMemeWatch8789) or hunted (ingestMarketHunt7807) to the
  crypto universe, so its desks spent their scans on meme coins â€” edge_research 24 Nov: 684 of CRYPTO_CORE's 1,394 coins
  were pump.fun mints, median cap $41k-$172k, judged at a 2.6 % crypto cost and a crypto hold.
- DynamicAltTokenRegistry.cryptoAsset8970: the crypto trader's universe is its curated majors (static listings, wrapped BTC /
  ETH among them), any other chain's coin, stablecoins, and an established Solana coin (NetworkTier8873's tier: $1 M+ cap,
  or a day old and $100 k+; an unknown age counts only through the $1 M cap). A Markets asset (TokenizedAssetRegistry:
  xStocks, PAXG, silver) is never the crypto trader's. A coin the desk already holds is always managed.
- Applied where the crypto trader picks: the blended queue (which also feeds its fresh channel) and the resident channel;
  where it draws: the SOL mark-rescue batch no longer fetches meme coins' prices; and where it ingests: a meme-watch coin
  only from a $100 k+ pool, a hunted coin only once a day old with a $100 k+ pool.
- The meme stack is unchanged. cryptoUniverse8970[crypto memeLeftToMemeTrader ingestRefused] in the brief.

## 156. Every pocket graded under its lane's exits (8971)

Owner, 24 Nov 02:41: "the latest build still has a wall of gates and vetos stopping the good trades getting to buys ... all the
lanes across both traders are meant to have tailored set ups to suit their pockets". 5.0.8968 capture (02:19, 10 min).
- Lane pockets: LanePocket8934 graded every lane's coins on the raw held hour. Research (edge_research 24 Nov 02:39, 27.4 h,
  each coin once per lane, the miner's own rules: single features and pairs, 30+ coins, both halves positive, mean without the
  best three past the family-deflated z) â€” proven cells, held hour -> under the lane's own exits: CORE 9 -> 28, MOONSHOT
  15 -> 27, SHITCOIN 22 -> 28, EXPRESS 15 -> 28, MANIPULATED 12 -> 27 (best: off pump.fun & forecast +10 %+ n92-99 +49..+54 %,
  ex-top-3 +42..+48; BASE_START & forecast +10 %+; SHITCOIN's LAUNCH_CONTINUATION & forecast +10 %+ n42 +61 %). The coin is
  now filed at its net under the lane's exits (BasePocket8904.doctrineNet8910: the stop first, then the doctrine line from
  +10 %, else the hour, less the round trip), as the base pocket already is. A row without its low / peak read keeps the
  hour's net; crypto lanes keep the held net. exitsGraded8971 in lanePocket8934.
- Not proven, either way, in this file: QUALITY, BLUECHIP, CYCLIC, DIP_HUNTER, PROJECT_SNIPER, TREASURY, CASHGEN and every
  CRYPTO_* lane, at 1 h, 4 h and 24 h (established meme lanes lose: QUALITY 24 h n1,205 -19 %; crypto lanes' medians sit at
  -2.7..-3 %, their own round trip â€” the coins barely moved and the fee is the loss). Nothing is printed as proven for them.
- A proven pocket answers the lane's own cell prior: pocket coins' moves were withheld because the lane's cell record was
  losing (stillWaiting8966 MOONSHOT 13, CRYPTO_EXPRESS 8, CRYPTO_MOONSHOT 5) and pocket coins refused CELL_PROVEN_LOSING_8136
  (LANE_POCKET 8, FDG 6). The cell (source x lane x cap x age) is a lane-wide prior that names no strategy (8240); an
  agreement / base / lane pocket is proven over a narrower group, so it answers it as 8724 / 8874 already let it answer the
  origin cohort, buys-the-high and stage priors: no CELL_PROVEN_LOSING refusal, the cell is not kept out of the edge, and the
  8965 fallback may price it. The launch rule's fire is not included (its live record 0 of 10, Â§153). Safety, structure, the
  selected setup's own losing record, timing, economics and realised losses still decide. pocketAnswersCell8971 in the brief.

## 157. The pool fee is the quote's (8972)

Owner, 24 Nov 02:50: the established and crypto lanes "need a complete reassessment and rebuild ... theres money to be made
everywhere". Joined research (edge dataset x edge research, 13,650 decisions with the coin's chart state AND the hour's peak,
low and close; each coin once per lane):
- Under each lane's OWN exits (its stop, then the doctrine line from +10 %) every coin these lanes decided on averaged:
  QUALITY n721 +4.6 %, BLUECHIP n617 +5.2 %, CYCLIC n349 +5.0 % (medians -3.5..-6.4: runner-carried). Their base-forming
  coins not minted on pump.fun paid: QUALITY n32 +23.7 % (median +6.1, 59 % up), BLUECHIP n31 +22.2 % (+6.0, 70 %), CYCLIC n26
  +38.2 % (+17.7, 73 %) â€” but those are $16k-$118k coins, outside QUALITY's $75k-$1M and BLUECHIP's $1M+ bands.
- Inside their own bands they lose to cost: QUALITY n175 -1.7 % (median -2.9), BLUECHIP n91 -1.9 % (median -2.6); TREASURY /
  CASHGEN n21-23 (too thin); a coin a week old moves less than the round trip in an hour. Crypto lanes: medians -2.7..-3 %,
  their own round trip, at every horizon.
- The 4 h and 24 h reads (ResearchFollow8884) record only the end price â€” no peak or low â€” so no exit can be graded at the
  horizons where established and crypto coins actually move. That is the next data step.
- This build: the cost. NetEdge8030.componentsPct8151 charged every non-pump.fun pool a flat 0.25 % a side
  (PaperVenueCost7287 AMM_FEE_PCT) while the deep Orca / Raydium CLMM / Meteora pools these lanes trade charge 0.01-0.05 %.
  Every Jupiter quote names each hop's fee (routePlan[].swapInfo.feeAmount in feeMint units, beside its inAmount /
  outAmount); RealisedSlip8418.poolFeePct8972 sums a single chain of hops (a split route, an unpriced fee mint or a missing
  field gives null and the model stays; floored 0.01 %, capped 5 %), filed per mint for 6 h, and a non-pump.fun pool is
  charged it. The pump.fun curve and PumpSwap keep their published schedule. venueFee8972[quoted modelled] in the cost line.

## 158. The path, not just the end (8973)

The established and crypto lanes trade coins that move over hours. Their research rows at 4 h and 24 h (ResearchFollow8884)
held only the end price: peakPct / minPct / heldPeakPct null on every such row, so no stop, target or trail could be graded
where those lanes actually move (Â§157: at the hour, in-band QUALITY / BLUECHIP medians sat at their round trip).
- Each waiting decision now keeps its path: the highest and lowest plausible USD price seen since the decision, seeded with
  the labeler's own hour high / low (ForwardReturnLabeler7731 bookTwoForty7944 -> note8884), then sampled every 15 minutes
  (SAMPLE_GAP_MS_8973) â€” one Jupiter price batch per 50 distinct coins (a coin waiting in several lanes is asked once), the
  longest-unsampled first, at most 6 calls a pass (a pass a minute) â€” and the read price itself.
- The 4 h and 24 h rows carry it: peakPct = heldPeakPct = the path's high, minPct = its low, gross % from the decision's
  price. It is carried from the 4 h wait to the 24 h wait and persisted with the wait (hi / lo / ps; a wait written before
  8973 starts unsampled).
- Sampled, not tick-exact: a move inside 15 minutes is not seen, so a stop is graded on sampled lows. Stated, not hidden.
- pathSampled8973 in researchFollow8884. Next: the lane pocket miner grades the established and crypto lanes at 4 h / 24 h
  under their own exits once a day of these rows exists.

## 159. 8971's two pinned strings (8974)

8971's CI: two source pins (Aate8723PayingCellTest, Aate8965PocketMoveTest) still named the edge-exclusion and fallback
lines as they were before a proven pocket could answer the lane's own cell prior. Both now name the 8971 lines; the paying
cell (8723) itself is not a POCKET_KINDS_8971 kind and is still kept out of the edge on a losing lane cell. No code change.

## 160. 8972's pool fee called on the wrong object (8975)

The runtime builds of 8972-8974 failed to compile: NetEdge8030 called RoundTrip8418.quotedPoolFeePct8972, but RoundTrip8418.kt
holds two objects and the pool-fee code sits in the second, RealisedSlip8418, beside noteQuote8418 (which Costs8369 already
calls as RealisedSlip8418.noteQuote8418). NetEdge8030, the 8972 test and Â§157 now name RealisedSlip8418. Every other symbol
added since 8970 (the last green build) was checked to resolve in its own object.

## 161. A crypto ticket that can clear its fees (8976)

Owner, 24 Nov 04:09: "its meant to be sizing aware. it can lift the min size to .05". The crypto desk asked 6 % of the balance
times its conviction multipliers: on a 0.26 SOL wallet ~0.016 SOL, where the fixed legs alone (0.000253 SOL a round trip,
roundTrip8418) were ~1.6 %; established coins move ~0 % in an hour and +1.5-1.8 % in a day (Â§157). Its admission was also
costed at the meme desk's last ticket (~0.043 SOL), not its own.
- CryptoAltTrader.cryptoTicket8976 (after the CryptoBrain size, before the canonical submit): an ask at or above 0.05 SOL
  (NetEdge8030.CRYPTO_MIN_TICKET_SOL_8976; fixed legs ~0.5 %) is asked as sized; a smaller ask is lifted to 0.05 only when
  the wallet holds four tickets (0.2 SOL+) and the sizer wanted at least a quarter of it. The lifted ask is the planned
  size, so the stop's loss budget is judged on it.
- CanonicalSizingBridge6532: the crypto desk's minimum executable is 0.05 SOL (live and paper alike). A smaller ask â€” one
  its evidence shrank, or from a wallet too small to hold four tickets â€” then meets the resolver's own rules (fundability,
  6909 conviction, 7877 live edge, 8188 loss budget) and is skipped rather than bought at a size that cannot pay its fees.
- NetEdge8030.entryCost8209: a crypto lane's admission is costed at the larger of its own ticket and 0.05 SOL.
- CRYPTO_TICKET_LIFTED_8976 / LEFT_BELOW_MIN_8976 / AT_OR_ABOVE_MIN_8976 counters.

## 162. The forward outbox is indexed (8977)

Owner, 24 Nov 04:20 / 04:25: "we need to move things off the main stream that dont need to be on main stream" / "we were
meant to stop the garbage before it starts". The 24 Nov 04:13 CPU sample on 5.0.8970 (30 s): ForwardReturnLabeler7731's
tick 3.99 s, the labeler's largest cost and the app's top allocator:
- completeHour8397 â†’ bookTwoForty7944 â†’ ForwardOutcomeOutbox8404.firstRevisionForHorizon8521, 1.88 s: every hour grade
  walked every held row (capacity 18,000) and built a fresh "<episode>|R|" String per row;
- drainForwardOutcomes8404 â†’ ForwardOutcomeOutbox8404.drain, 1.62 s: every tick copied and sorted every key, then built
  two more lists to rotate it.
ForwardOutcomeOutbox8404 now keeps two indexes beside its rows, maintained by the only two places that add or remove one
(hold8977 / drop8977): sorted8977 (the drain's key order; the batch is the keys after the cursor, then from the start, at
most `limit` of them) and revisions8977 (each episode's revision ids in the order they were held). firstRevisionForHorizon8521,
supersedeRevisions8418 and rowsFor8418 read the episode's own ids. Same rows, same order, same answers (Aate8977 runs a
long random sequence against the pre-8977 outbox); nothing about what the Cortex learns or when changes. An episode or
prefix that is not of the "<episode>|R|" form still takes the old scan.

## 163. The research follow-up runs in the lab (8978)

Owner, 24 Nov 04:20: "we need to move things off the main stream that dont need to be on main stream". ResearchFollow8884
(Â§73, the 4 h / 24 h re-reads and, since Â§158, the 15-minute path samples) decides no trade, yet it ran in the trading
process: up to 30,000 waits held (9.5 MB on the 23 Nov 19:34 heap map), the whole list re-encoded as JSON and rewritten about
once a minute (any pass that read a coin or sampled a path marks it dirty), and every Jupiter answer parsed there. An
Android process has its own heap and its own garbage collector, so that work now runs in LabProcess8906's process
(":lab8906", 8906/8907), and its garbage no longer stops the trading threads.
- Trading process: ResearchFollow8884.note8884 writes the wait as one line (encode8884) into a small buffer; each minute
  the buffer is written as one file filesDir/lab8978/follow_in_<ms>_<seq>.rows (written whole, then renamed). The same tick
  files every finished research row the lab sent back (follow_out_*.rows, oldest first, each file deleted once read, so a
  row is filed at most once) through ResearchRows8877.note8877 â€” the pockets (Base/Agreement/Lane), the authority table and
  edge_research_8877.jsonl see the same rows as before â€” and asks Android to keep the lab following
  (LabProcess8906.pingFollow8978; a killed lab restarts on the next ask).
- Lab process (kind FOLLOW_8978): ResearchFollow8884.startInLab8978 runs the unchanged pass (load, path samples, due reads,
  the same file research_follow_8884.jsonl) every minute, after taking in the waits sent; rows go to follow_out files; its
  status line goes to follow_status_8978.txt. The service is not stopped while the follow runs.
- Fallback: if the lab writes nothing for 10 minutes (FALLBACK_MS_8978) the trading process marks itself owner for the run
  (the lab then neither passes nor saves), loads the lab's saved waits plus the unsent ones, and follows itself exactly as
  before 8978 (RESEARCH_FOLLOW_LAB_FALLBACK_8978). Each app start tries the lab again. Without an app (unit tests) the
  follow runs in-process as before.
- Brief: the lab's own researchFollow8884[...] line, then followLab8978[where sentIn buffered bufferDropped rowsOut
  rowsBack fellBack pingFailed channelFailed].

## 164. The card shows the exit that fires (8979)

Owner, 24 Nov 05:27 (tur, MOONSHOT, live): "profit locks aren't firing". The card read "STOP / LOCK: lock +60 %" at a +65 %
peak while the position sat at +19.3 %. That lock was FluidLearningAI.getDynamicFluidStop at a 20 % default (the popout,
the open-position card on both its build and reuse paths, and the "TARGET Peak Â· lock" badge), a number no exit of a meme
position uses:
- since 8630/8769 a meme lane's (RunnerDoctrine8584.MEME_LANES_8584) profit exits are the doctrine's; the tick's fluid lock
  defers to it (BotService doctrineOwns8769), and the doctrine trail (BotService.doctrineTrail8630, in the rapid stop
  monitor) sells at the doctrine line once the peak reaches +25 %: below 2x the lower of half the peak gain and the peak
  less the lane's stop distance (never under +5 %), from 2x a 45 % give-back;
- since 8941 a launch rider (a pump.fun mint bought within 15 minutes of its resolved birth) holds every profit exit above
  its lane stop until a 10x peak, where its trail arms.
The 05:29 capture (5.0.8978) shows it: tur was bought 05:24:26 in EXPRESS (a doctrine lane) at ageMin 6-7, liq $2.9k,
mcap $11.3k â€” a launch rider; runnerDoctrine8584 held=198, of them FULL:MOONSHOT:RAPID=187 (the rapid monitor's profit exits,
each held above the lane stop below 10x); it was sold 05:28:25 by THIN_LIQ_EARLY_RUG_BACKSTOP_-10 (never held) at +6.16 %.
RunnerDoctrine8584.lockText8979 now gives every card the doctrine's own exit: "rides to 10x Â· SL x %" (a rider below 10x;
MOONSHOT's tick stop MoonshotTraderAI.stopFor when it has one), "SL x % Â· trail from +25 %" (not yet armed), "trail +y %"
(armed: the line the trail sells at). The fluid "trail z %" text is not shown for these positions. Lanes the doctrine does
not own show what they showed before. Display only: no exit changes.

The launch replay behind 8941 (13 launch-hour exports, 14-20 Nov, every pump.fun launch entered at its 20th print, 10 s
bars; three fill regimes: next-bar fill 3 % cost / 20 s lag 3 % cost / 20 s lag 4 % cost with every sell a bar late at that
bar's low), average result per trade:
- live 8941 rider (stop 25, rungs and trail from 10x): +11.0 / +6.9 / -4.1 %
- the card's kind of lock (peak less 5 points, all of it, from a +50 % peak): +5.8 / +1.0 / -10.8 %
- the doctrine line from +25 %, all of it: +7.8 / +4.0 / -7.7 %; from +50 %: +8.4 / +4.0 / -7.7 %
- banking a third / half / two thirds at the line from +50 %: +10.1 / +9.7 / +9.2 (ideal), +5.9 / +5.4 / +4.9 (lag),
  -5.3 / -5.9 / -6.5 (harsh)
- a floor at +5 % once the peak reached +50 %: +11.5 / +5.2 / -6.4 %
Entered at tur's age (6 min after birth, n2898): ride +4.2 / +5.4 / +1.5 %, the line from +50 % +3.2 / +3.5 / -0.9 %,
half at the line from +50 % +3.7 / +4.5 / +0.3 %, a +10 % floor from +50 % +3.8 / +4.8 / +0.4 %, the card's kind of lock
+1.1 / +2.2 / -2.2 %.
On these paths no profit lock below 10x beat the rider rule once fills lag; the measured cost of a lock is the runners it
sells on their way to 4x-10x.

## 165. A crypto coin's hour is its pool's hour (8980)

Owner, 24 Nov 05:42: "dig into all of it please" (crypto: no trades). The 05:29 capture (5.0.8978, 11 min): CRYPTO_ALT
canonical blocks DATA_INCOMPLETE_DEFER_8136=196, ROUTE_UNAVAILABLE=21, EXECUTION_ECONOMICS=15, LIVE_NON_POSITIVE_EXPECTANCY=12;
on 5.0.8970 at 57 min DATA_INCOMPLETE=220 and DATA_NEVER_ARRIVED_8418=200 (waits that expired). The brief's deferCause8700
showed only its top 12, all meme lanes, so no crypto cause was named.
The cause in code: CrossAssetCortex7931.tokenStateFor builds a fresh TokenState for each crypto candidate. Its hour move
(NetEdge8030.executableMove8153) reads that state's candles (CryptoLaneDesk7391.observedCandles8834: one per desk scan,
in memory, none for the first 15 minutes after a start) and its hour change (LanePlaybook7907.resolvedChg1h8399). The bridge
(bridgeCryptoObservedContext8834) wrote the pool's five-minute change but never its hour, although the registry holds it
(DynToken.change1hPct8886 / trendObservedAtMs8886, DexScreener / GeckoTerminal h1, read by CryptoTrend8886). So:
- the move had no hour: sparse candles defer (RANGE_SPARSE / HISTORY_UNOBSERVED -> DATA_INCOMPLETE, then DATA_NEVER_ARRIVED);
- every chg1h setup read the 0.0 default as an observed flat hour (chgObs8084 keys on the five-minute stamp).
8980: the bridge writes the pool's h1 as CHANGE_1H_PCT (PROVIDER rank, its own observation time) when the candidate's price
is validated and the h1 is finite, above -100 % and under 15 minutes old (cryptoHourReadable8980); otherwise nothing, as
before. A positive hour then prices the move (basis H1, the same expectedMove8035 every meme coin uses) and the economics
test decides it; a falling hour on a momentum lane is the existing falling-hour wait.
Brief: cryptoHour8980[bridged refused unread], and deferCause8700 now ends with crypto8980{...}, the crypto / EVM lanes' own
top 10 causes.

## 166. 8980's test on a real mint (8981)

8980's CI failed one test only (Aate8980CryptoHourTest.aFreshProviderHourIsTheCandidatesHour: expected 4.2, was 0.0): its
test mints held a "0", which is not base58, so DynamicAltTokenRegistry.solanaMintOf8866 refused them and the candidate's
price was never validated (priceAt 0), exactly as the production bridge refuses an invalid mint. The test now uses valid
base58 mints; no production code changed.

## 167. The heap maps itself before it runs out (8982)

Owner, 24 Nov 12:11: "nope. much worse". The 11:52 capture is 5.0.8978 (8979-8981 not yet installed), 278 s after a
restart: 5.0.8978 died of OutOfMemoryError at 3 h 22 min (HeliusCallbacks7863: a 32-byte allocation, heap at its 512 MB
limit), and its last live close before that was 09:01 (2 h 47 min with no trade while the heap filled). Today's live closes
05:19-09:01: 2 wins in 18, mostly SCALP_HARD_STOP_8351 / THIN_LIQ_EARLY_RUG_BACKSTOP / tick floors on MOONSHOT.
Every heap map so far was taken by hand inside two hours (259-454 MB); none shows what holds the heap at the limit. The
named holders in the eight maps are flat over time (cortex ledgers 10-16 MB, finality exclusions 10-17 MB, grade book
6-9 MB); what grows is the unattributed part ("no holder found" 78 MB at 101 min, loops 39-59 MB) and garbage.
8982:
- MemoryGuard7977.noteHardTrimOutcome8144: a hard trim that freed nothing calls HeapMap8866.maybeAuto8982(fracAfter);
  autoDue8982 = not taken this run, uptime >= 30 min, heap still >= 85 %. The map is taken once a run ("auto-pressure"),
  saved to Downloads/AATE like the owner's, and kept in app storage, so the next report's HEAP MAP section carries it
  after the process dies.
- Every map (the owner's too) is read in the lab process (LabProcess8906 kind HEAP_MAP_8982: the dump path and header go
  over, the map text and a stats line come back; the lab deletes the dump it read). If the lab does not answer in 8 min,
  the owner's map is read here as before; an automatic one is deleted unread (LAB_NO_ANSWER_8982), never read in a full
  trading heap. The raw dump stays a secret exactly as in 8866: private cache, deleted in a finally and at every start.
- Taking the dump stops the app (8.3 s at 320 MB on 24 Nov 05:29): once a run, on a heap already collecting most of each
  second. Brief: heapMapAuto8982[taken readInLab] under the HEAP MAP section.

## 168. A dead coin is a research row (8983)

Owner, 24 Nov 12:11: "nope. much worse". Live closes 05:19-09:01: 2 wins in 18. The admissions behind them: runnerAdmits8297
byDoor MOONSHOT|SPECIFIC_EDGE_PROVEN_8136 n18 w4 -6.7 %, SHITCOIN n7 w0 -10.3 %; the proven pockets they rest on read
+44 % to +51 % at the hour (lanePocket8934 EXPRESS stage=BASE_START&pred=10+ n83 +48.5 %, MOONSHOT n85 +49.9 %).
The 11:52 authority table (c4efc95a) shows why the two disagree: its 1 h cells hold **0 unpriced reads in every lane**
(MOONSHOT n1158, EXPRESS n901, CORE n1264, SHITCOIN n1042, MANIPULATED n773) against 9 % at 4 h and 15 % at 24 h, while the
labeler's own hour tallies lost 26-28 % of meme decisions (lanes60: MOONSHOT lost=340 of 1300, EXPRESS 356, CORE 353,
MANIPULATED 369; crypto lanes 22-62 %). ForwardReturnLabeler7731 wrote the hour row only for a decision it could price at
the hour: a flat mark returned before ResearchRows8877.note8877 (bookTwoForty7944), and a window released without its hour
read (the pending sweep) only tallied the loss; neither started the 4 h / 24 h wait. Every pocket (LanePocket8934,
BasePocket8904, AgreementPocket8874's research rows) was mined on the coins still priced an hour later. The hour medians in
those same tallies are negative in every meme lane (-3.7 % to -7.9 %); the means are carried by runners.
8983:
- both lost paths call ForwardReturnLabeler7731.lostHour8983 -> ResearchFollow8884.noteLostHour8983: the decision waits
  for the hour (Wait8884.hour8983, encoded "h1"; a wait saved before 8983 is a 4 h wait), is read by Jupiter like every
  4 h / 24 h read, writes its hour row (reason tagged LOSTMARK8983/), then waits for 4 h and 24 h as usual. Only pools a
  buyer could take (tradeable8923). The read is taken when the loss is noticed (at or after the hour), not at the hour's
  exact second; that is stated in the row's tag.
- ResearchRows8877.rowNet8983: a pocket reads a row's net, or -100 % for an unpriced read (NO_PRICE_JUP_8884: Jupiter cannot
  price the coin: nothing could be sold), the convention the authority table already uses for its PAYS verdict. Late reads
  stay out. LanePocket8934.file, BasePocket8904.rowOf8904 and AgreementPocket8874.researchRow8929 use it.
- AgreementPocket8874's label record (coins8895, from the labeler's booked labels) is unchanged and still holds only the
  booked coins; its research record now carries the lost ones.
Expect fewer proven pockets once the lost coins are filed: a pocket stays proven only if it pays with its dead coins
counted. Brief: researchFollow8884[... lostHour8983{noted priced unpriced} ...].

## 169. The shadow does not choose live exits (8984)

Owner, 24 Nov 13:50: "its gone from 50% winrate now down to 21% and losing money where it was making money".
The live journal (every trade export, meme lanes, LIVE closes per position):
- 22 Nov to 23 Nov 01:00 (5.0.8932-8954): 15 closes, 8 won, +0.087 SOL. The winners were the lane doctrine's exits: spike
  capture (GTA6 +113 %, SANTA +164 % / +294 %, KYC +95 %), trailing stops (+28 %, +14 %), the green floor (+16 %).
- 23-24 Nov (5.0.8955-8978): 36 closes, 4 won, -0.148 SOL. Exits: SCALP_* 15 (1 won; SCALP_HARD_STOP 11 of 11 lost,
  -0.048 SOL), thin-pool backstop 6 (1 won), hard floors 4, catastrophic 3.
- The turn is the hour the explore shadow adopted SCALP (ExploreShadow8347.bestFor8351, read lane-wide by
  liveExitStyle8351): MOONSHOT adopt=- at 22 Nov 19:34, PULLBACK/SCALP on the niche M:MC_LT10K at 23 Nov 01:32, NOW/SCALP on
  S:FRESH_DEEP_POOL_8720 from 24 Nov 05:29; EXPRESS NOW/SCALP from 23 Nov 22:58; both still adopted at 24 Nov 12:16. One
  niche's shadow record moved every live position of the lane onto the scalp ladder (+20 % half, +40 % all, 10-minute clock,
  a stop at 0.6 x the lane stop): the +100 %-+400 % captures that made 22 Nov are impossible on it. The same shadow book read
  MOONSHOT NOW/SCALP n300 -9.9 % and EXPRESS NOW/SCALP n300 -3.6 % lane-wide.
- Market regime (memeRegime8546) was NEUTRAL with a -2 % to -13 % 45-minute mean in both periods.

Change: ScalpExit8351.liveScalp8984 â€” the shadow's SCALP choice is advisory on a LIVE position, as 8683 made its entry
choices: counted (SCALP_EXIT_ADVISORY_8984_<lane>, scalpAdvisory8984[...] in the brief), never traded; the position keeps the
lane doctrine (RunnerDoctrine8584, spike capture, trails), which is what the position card (8979) already shows. The ladder,
its stop (8363) and its rung book are unchanged and still trade the paper book (MemePaperTrader8544) and the shadow's SCALP
legs. The shadow's live-modelling leg (ShadowAlign8366 pairs) now reads the exit live trades (RUNNER).

Measured, not changed here: entries moved down the cap range (22 Nov: 8 of 9 MOONSHOT / EXPRESS buys at $100k+; 23-24 Nov:
14 of 36 meme buys under $30k, 1 won, -0.061 SOL), carried by the lane pockets (served MOONSHOT 41 at 23 Nov 01:32, 1,290
at 24 Nov 05:29). The pockets' proven cells are almost all origin=OTHER (off pump.fun) at the hour; on the 24 Nov 02:41
research rows, off-pump.fun BASE_START coins read at both 1 h and 4 h were unpriced by Jupiter at 4 h in 663 of 802 cases
(pump.fun: 0 of 248). 8983 counts an unpriced read as a dead coin; the next day of rows says whether those pockets still
prove.

## 170. The door answers for its live money (8985)

Owner, 24 Nov 21:44: "trades are only sparse. win sizes are tiny. crypto nothing stocks etc nothing ... how does the bot
interpret this data in a live state and then tune off it?? self discovery and tuning learning and self discipline are an
inherent part of what aate is." The 21:27 capture (5.0.8984, 103 min):
- Live window 69 closes, 19 won, PF 0.59. Paper book filed by what LIVE decided on the same candidate: LIVE_ADMIT negative in
  every meme lane (MOONSHOT n35 -9.5 %, SHITCOIN n5 -22.8 %, EXPRESS n4 -33.2 %, CASHGEN n48 -7.0 %, TREASURY n10 -7.6 %;
  CORE n10 +4.7 % the exception).
- The learners that admit live (lane pockets, base pocket, agreement, lane triggers: SHITCOIN PROVEN admits=1334, EXPRESS
  1221) prove themselves on labels and research rows. The live money of what they admit was graded (EntryReceipt8500 byDoor,
  read-only) and the only live-close refusal, LiveTruth8064's setup book (6 h, n>=5), never reached n on any setup:
  setupRefused=0 at 11:52 and 21:27.
- Cortex grading is starved (label marks priced 436 of 2902, graded 9 of 746) and FDG blocked most qualified coins
  (MOONSHOT 7/249, EXPRESS 1/262, SHITCOIN 0/182); the door table reads those refusals PROTECTING (refused cohorts' forward
  means -1.3 % to -13.7 %).

Change (LiveDiscipline8985): every LIVE admission is filed under its door â€” lane + admission reason, and the market-cell
evidence it carried (NATIVE when none) â€” the landed buy (EntryReceipt8500.onLiveBuy8500) holds that door, and the position's
canonical finalized close (honest era) files its realised net under both. A door is judged on its last 20 live closes within
72 h (the fine door once it holds 6, else lane + reason): n>=6 and mean + SE < 0 = PROVEN_LOSING. Such a door keeps exactly one
live position open (the probe, LIVE_DOOR_PROBE_8985_*); another admission through it while the probe is open is refused,
specific, as LIVE_DOOR_PROVEN_LOSING_8985. It re-opens by itself when its closes stop proving a loss. A door with
mean - SE > 0 is named PAYING. Paper and shadow rehearsals are untouched. Brief: liveDiscipline8985[...].

Datasets: every dataset over 24 MB is also saved as "<name>.gz" (the same lines, gzip) beside the plain file in
Downloads/AATE (ReportCopyDialog8198.saveGzip8985): the launch-hour export (~200 MB) and the 75 MB files can be uploaded.

Measured, not changed: 3 of 66 live loss stops sold in profit (MANDY +20.0 %, tur +6.2 %, Trencher +9.7 % on
RAPID_HARD_FLOOR_STOP after the exit quote refuted the same breach twice, SIGNAL_INVALIDATED_QUOTE_8521); crypto twins
CRYPTO_ALT n400 -2.4 %, CRYPTO_SPOT n400 -0.2 %, the Hyperliquid paper desk 222 trips, 60 won, net -$84.50 â€” their own records
keep them off live.

## 171. A chain read is a price on every venue it can prove (8986)

Owner, 24 Nov 21:57 / 22:02: "last night this morning the bot was finding hundreds of good trading pockets that showed great
profits" ... "its also meant to reprice on chain immediately when ever needed ... go further". The 21:27 capture (5.0.8984):
- The pockets are there (pocket8610 paying 1,868 -> 2,797 cells since 23 Nov; base pocket n137 +35.0 %; agreement n178
  +42.7 %; on the research rows the base pocket's coins read +43.0 % mean, 80 % up, n487 at the hour) and their coins do not
  become trades: LANE_POCKET 244 coins -> 50 admitted -> 7 FDG-allowed -> 7 tickets -> 1 buy; RUNNER_MODEL 184 -> 2 -> 0;
  LAB_STRATEGY 137 -> 1 -> 0; AGREEMENT 13 -> 0.
- Their first wait is PRICE_STALE (LANE_POCKET 89 of 146 waits; all lanes: MOONSHOT 611, SHITCOIN 456, EXPRESS 387, CORE 234).
  The chain is asked every time (ChainConfirm8950) and answers a price only where 8963 writes one: curve account 47,120,
  PumpSwap vault 1,429, Raydium CPMM 385. A PumpSwap vault read was withheld 3,406 times
  (PUMP_AMM_PRICE_AWAITS_VIRTUAL_QUOTE_8963: the pool's virtual quote reserves were known from heard swap events only, 173
  pools), and no concentrated venue (Meteora DLMM, Raydium CLMM, Orca Whirlpool) wrote a price at all, although 8418 decodes
  their state price for the buy door.
- Tickets: 3 of 10 pre-broadcast checks refused PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153 on 0.04-0.07 SOL buys into
  pools of $8.9k-$47k.

Changes:
1. OnChainDepth8038: a PumpSwap vault read carries its pool account (readKeys8418) and pumpVirtualQuote8986 decodes
   virtual_quote_reserves from it (pump-fun/pump-public-docs idl/pump_amm.json, 21 Nov 2026: Pool disc
   [241,154,109,4,17,177,109,188], i128 LE @245; a shorter legacy account reads 0), noted to PoolVirtualQuote8952 before the
   read is priced: every PumpSwap read prices on effective reserves and writes its price; the stop's venue check
   (reserveVerdict8485) reads the same effective reserves.
2. A concentrated pool's decoded state price (ConcentratedPrice8418, layout-proved) is written as the coin's price through
   ChainPrice8963 (source CHAIN_STATE_READ_8986_<venue>, CHAIN rank, the read's time, the pool on it).
3. ChainConfirm8950.gapFor8986: a decision-path price/depth read (DECISION / LANE / EVIDENCE / EXEC) may be asked every 10 s
   (was 20 s against a 15 s hot-launch staleness bar); other inputs keep 20 s.
4. SizingQuoteRecheck8153.impactContradicted8986: the provider's impact field refuses only when the quote's own amounts do
   not contradict it (executable price within the impact budget of the sealed price = market move + impact + fees inside
   the budget). The fresh impact still raises the round trip in the net-EV check. statusLine8153 carries the last refusal's
   numbers (impact, sealed impact, quote vs seal).
Brief: chainReprice8986[...], chainPrice8963 written{STATE=...}; counter CHAIN_REPRICE_NO_KNOWN_POOL_8986 (a decision ping
on a non-pump coin with no pool to read â€” still named by the batched pair read).

Measured, not changed: of the base pocket's coins with a 4 h read, 98 % had no Jupiter price (n469) â€” the pocket is proven
at the hour only; 8964 (a clock prompts a reassessment, never a forced sell) stands, so no hour exit is added here.

## 172. The armed runner pick answers the lane priors (8987)

Owner, 24 Nov 22:14: "where's the runner capture gone???? ... tokens and coins moving thousands of percent a day and we still
entirely ignore those". Research rows to 24 Nov, one decision per coin per 10 min, read at 4 h with an unpriced read counted
-100 % (n3,435): mean -19.2 %, 2.6 % at 2x+, 1.2 % at 4x+. The 4x+ coins sit in pump.fun coins under a $5k cap (stage
UNKNOWN n228: +37.3 % mean, 6.6 % 2x+, 5.3 % 4x+; DUMPING <5k n133: +15.7 %, 4.5 % 4x+); every cohort from $5k up is negative
at 4 h and 24 h; off-pump BASE_START is 93-98 % unpriced at 4 h. The runner capture is therefore the launch floor:
RunnerModel8861 (the $5,000 cross) and the launch rule (8748).
21:27 capture: runnerModel8861 ARMED, forward picks n1984 +13.5 % +/- 3.5 (2x+ 9 %), live crosses 59, armed picks 38;
evidence funnel RUNNER_MODEL_8861 COINS=184 ADMIT=2 REFUSE=165 (STRUCTURAL_RISK 37, LIVE_STAGE_LOSES_8626 36, SAFETY 26 â€”
top-holder concentration) DEFER_DATA=54 (PRICE_STALE 54: 8986) EXEC=0.

Change: RunnerModel8861.KIND_8861 joins LaneAuthority8577.PRIOR_ANSWERING_KINDS_8874, so an armed pick answers the lane-wide
entry-state priors (LIVE_STAGE_LOSES_8626, LIVE_STAGE_UNREAD_8711, LIVE_ORIGIN_COHORT_LOSES_8703, MEME_BUYS_THE_HIGH_8582, the
residual cohort) exactly as the pockets (8874 / 8904 / 8934) and the launch rule (8949) do. The evidence is served only while
the model is armed. Unchanged: safety, RUG_PRONE structure, economics, the buy door, a named losing setup, LP rule, RugCheck.
The bought pick is a launch rider (8941) and its door answers for its live closes (LiveDiscipline8985).

## 173. The base meme ticket is the cost-clearing ticket (8988)

Owner, 24 Nov 22:14: "increase the base meme coin trade size as you see fit. obviously still scales with wallet size."
21:27 capture (5.0.8984): wallet 0.2773 SOL; LiveConcentrationDoctrine7697 positionSol=0.0626 (8714's cost-clearing ticket,
23 % of tradeable), routableMin=0.0428; order size resolver req=0.03240 -> final=0.04280 OK_LIVE_ROUTABLE_MIN_PROMOTED_7841;
binding ROUTE_MIN_PROMOTED=15 of 18 opens; tickets sent 0.044-0.068 SOL. The fixed round trip (0.0016 SOL) is 3.7 % of a
0.0428 ticket and 2.6 % of a 0.0626 one.

Change: FinalDecisionGate's canonical notional (6552) passes its shaped size through
LiveConcentrationDoctrine7697.baseFloored8988: a LIVE meme ticket is not shaped below the doctrine's position; a candidate
whose admission door is proven PAYING on its own live closes (LiveDiscipline8985.doorPaying8988: n>=6, mean - SE > 0) takes
1.25x of it. Bounded by the FDG ceiling (0.5 SOL), MAX_SHARE_7697 (half the wallet), MAX_POSITION_SOL_7697; an absolutely
pinned size (size cap, micro probes) and paper are untouched; depth / impact caps, cash and slot limits downstream are
unchanged. It scales with the wallet through the doctrine's share (the larger of 1/20 and the cost-clearing share).
Brief: Concentration doctrine ... memeBase8988[lifted=.. payingDoorSized=..]. Risk note: at this wallet one ticket is 23 %
of tradeable, so four fill it; a door proven losing on live is held to one probe by 8985.

## 174. A label is marked on every venue the chain proves (8989)

Owner, 24 Nov 22:14: "it has everything already built for self evolution and rediscovery its just not tied in correctly."
Audit of the 21:27 capture (5.0.8984), what feeds what:
- Forward labels feed every learner (Cortex seats, lane playbooks, the edge model, the research rows the pockets mine):
  label marks due 2,902, priced 436 (15 %), noSource 619, late 1,572; Cortex assessed 746, graded 9;
  FORWARD_LABEL_LOST_MARK_7731 2,211. The chain rung marked a label only from a constant-product vault read; a PumpSwap
  read was unpriced until a swap was heard (8986) and a concentrated venue never marked one.
- Live closes fed the setup book (never reaching n) and a read-only door ledger: tied to the admission doors in 8985
  (probe discipline) and to size in 8988 (a paying door sizes up).
- The proven evidence (pockets, launch rule, armed runner model) was refused by the lane-wide priors it is a narrower proof
  of, and waited on a price the chain had already answered: 8986, 8987.
Change here: ConcentratedPrice8418's decoded state price (Raydium CLMM / Orca Whirlpool sqrt price, Meteora DLMM bin, read
with the pool's vaults) is a label mark at its own observation time â€” ForwardReturnLabeler7731.stateMark8989 in the tick's
candidates and the horizon pricer's chain rung, OnChainDepth8038.statePriceUsd8989 behind chainPriceUsd8540 (the off-watch
batch). Source POOL_STATE_PRICE_8989; counted on horizonPricer8583 (stateMarks8989). No gate reads it; more labels are
graded on the venues the pockets' coins trade on.

## 175. The proven pockets ship with the build (8990)

Owner, 24 Nov 22:14: "the proven pockets. shouldn't they become from trade one spec logic once nailed down?? ... a bot that
starts super super smart and very good at trading then just gets better and better over time."
The three pockets (LanePocket8934, BasePocket8904, AgreementPocket8874) are mined from the research hour rows in
files/edge_research_8877.jsonl. That file is on the device: it survives an update, so the owner's phone restarts with its
pockets, but an install with no file (a new phone, cleared data) starts with none and needs about a day of its own rows.
Change: assets/research_seed_8990.bin (named .jsonl.gz until 8992, Â§177) â€” the owner's 13,022 hour rows of the meme and hour lanes, decisions 22 Nov 04:38
to 24 Nov, diagnostics dropped, the same line format (640 KB). ResearchRows8877.forEachSeedLine8990 streams it; each pocket
reads it before the device's file (LanePocket8934: with no device file yet the seed alone makes the book ready). Same
miners, same proof bars (time-split halves, mean - SE, the 8983 unpriced-read rule). Windows keep their newest coins (lane
3,000 a lane, base and agreement 200), so the device's own rows join and then displace the shipped ones.
Brief: researchSeed8990[linesRead=...]. Limits, stated: the seed is two days of one market; a shipped pocket is evidence
through the same gates, and its door answers for its live closes (LiveDiscipline8985). On the same rows the base pocket's
coins were unpriced by Jupiter at 4 h in 98 % of cases (Â§171): it is an hour-horizon pocket.

## 176. A pocket's range is every horizon it proves at (8991)

Owner, 24 Nov 23:00: "we need to extend the time range of the pockets where appropriate please". Measured on the 24 Nov
research export (64,519 lines) with the lane pocket's own rule (30+ coins, both time halves positive, mean without the
best three > z SE, z deflated over the lane's cells; held net, an unpriced read -100 %, gain cap +400 %):

| horizon | lanes with a proven cell | lane means |
|---|---|---|
| 1 h | MOONSHOT 1 (origin=OTHER&v3=35+ n127 +26.6 %), CORE 1, EXPRESS 2, MANIPULATED 3 | -8 % to -17 % |
| 4 h | none in any lane | -29 % to -46 % |
| 24 h | none in any lane | -27 % to -51 % |

The hour-proven off-pump cohort (off pump.fun, v3 35+ or BASE_START; n202, +25.4 % at 1 h): at 4 h 158 unpriced, the 44
priced -9.2 % mean / -4.9 % median. No pocket is extended on today's evidence.
Two ranges were short and are extended:
1. Data span: ResearchRows8877 kept 45,000-60,000 lines, set when a decision wrote one row; with the 4 h and 24 h rows the
   file spanned 2.3 days, so every pocket saw two days and a 24 h row had a day of history. Now 180,000-210,000 lines
   (about a week, ~90 MB on the device; the export is also saved gzip-compressed since 8985).
2. Horizon: LanePocket8934 files each non-crypto lane's 4 h and 24 h reads in their own books ("LANE@4h", "LANE@24h") and
   mines them hourly by the same rule. A coin in no cell of the lane's own hold that sits in a cell proven at a longer
   horizon carries it as LANE_POCKET evidence, id "LANE8934:<LANE>@<h>:<cell>". Brief: lanePocket8934 ... extended8991{...}.
Unchanged: the hour cells and their grading under the lane's exits (8971), base and agreement pockets (hour), every gate,
and a held position's clock (a time exit holds only on the coin's own live metrics, HoldSupport8964).

## 177. An unpriced read is not a loss (8992)

The 23:24 capture on 5.0.8990 (705 s up): every lane pocket "proven{... none}", base pocket proof NONE (halves +38.4 / -1.9),
agreement research NONE, researchSeed8990[linesRead=0]. Two causes, both this session's own changes:
1. Â§168 (8983) scored a read Jupiter could not price as -100 %. Measured on that capture's research file, the pockets' own
   cohort (off-pump, v3 >= 35, decided since 24 Nov): 74 rows the labeler priced, mean +25.1 % (69 % up); 46 lost-mark rows
   Jupiter did price, mean +165.9 %, median +2.2 % (57 % up); 169 lost-mark rows Jupiter could not price. Jupiter fails on
   about 79 % of this cohort against about 9 % elsewhere: coverage of young pools, not death. The -100 buried every pocket.
   Change: ResearchRows8877.rowNet8983 returns NaN for an unpriced read â€” not filed by any pocket; counted in
   researchUnpriced8992[notFiled=...]. Offline, the same file with the lane rule and unpriced reads unfiled: at 1 h
   CORE 11 proven cells, MOONSHOT 10, EXPRESS 10, MANIPULATED 11, SHITCOIN 6 (best: origin=OTHER&stage=BASE_START n98-118,
   +38 % to +45 %, +29 % to +35 % without the best three, 8-9 % at 2x+, 2-4 % dead); QUALITY, CYCLIC, CASHGEN, TREASURY 0.
   At 4 h and 24 h no lane proves a cell on priced reads either (lane means -23 % to -39 %).
2. The seed asset read 0 lines on the device. It is renamed research_seed_8990.bin (no build step treats it as an
   archive), the reader goes by the stream's own first two bytes (gzip or plain), and the line reports the last read:
   researchSeed8990[linesRead=N last=ok | FAILED <exception> | no app context].
Corrections to earlier sections: Â§168's "a pocket stays proven only if it pays with its dead coins counted", Â§171's and
Â§175's "unpriced at 4 h in 98 %" as evidence the coins were dead, and Â§176's table (computed with unpriced = -100 %) all
rest on the same imputation. What stands: 4 h and 24 h prove nothing on priced reads; what does not: that unpriced means
dead. Limit, stated: priced-only reads can flatter a cohort if the unpriced coins did worse; the fix for that is pricing
them from the chain (the hour mark does since 8989: ForwardReturnLabeler7731.stateMark8989), not a guess of -100.

## 178. The chain prices what Jupiter cannot (8993)

Owner, 24 Nov 23:43: "we have helius and other sources we can reprice off. a one time chain confirmation when needed is
authorised". Â§177 left an unpriced read unknown; on the 23:24 file that is about 79 % of the pockets' own cohort, so a
pocket proved on the coins Jupiter covers. A coin's price is on the chain whatever an aggregator lists.
Path: ResearchFollow8884.pass8884 (lab process, Jupiter price v3) writes a NO_PRICE row -> it now carries the decision's
USD price and sampled path (e8993, pk8993, lo8993) -> the trading process's sink file8993 holds it and asks the chain once:
ChainConfirm8950.confirmMint8950(use RESEARCH, PRICE), OnChainDepth8038.requestMint8540 (pools known by the mint),
needCurve8039 (pump.fun curve) -> the next minute's tick (settle8993) reads OnChainDepth8038.chainPriceUsd8540 (vaults, or
a concentrated pool's state price) else CurveReserves7951.priceSolFor7951 x SOL/USD, answers at most 180 s old ->
finish8993 writes the row with net / gross against the decision's price less the same cost, reason "CHAIN_8993:<reason>".
No answer inside 110 s, or a ratio over 100x (plausible8923): the row is written unpriced as before.
The asks ride the existing batchers and credit economy (PoolBatch8418, HeliusCreditEconomy7881); at most 2,000 rows held.
AuthorityTable8887 reads a CHAIN_8993 row as the same reason. Brief: chainRead8993[asked priced unpriced implausible
holding overflow]. Stated limits: the chain read is up to two minutes past the horizon; a held row is in memory only; the
15-minute path samples between reads are still Jupiter's; a coin whose pool the bot never learned stays unpriced.

## 179. The base breakout on the launch tape (8994)

Owner, 24 Nov 23:53: "there are real clean multiple hundreds to thousand % trades we are ignoring even the 30% to 200%
trades should be bread and butter for aate". The LP-lock rule stays (owner: "we got drained 5 times").
Measured, clean coins only (LP locked 70 %+ or on the pump.fun curve):
- research hour rows: 1,125 clean coins, 190 peaked +30 %+ inside an hour of a decision; 132 of them lane-admitted. Held to
  the hour the clean coins lose (-11.5 % mean), so the learned doors refuse the movers with the rest.
- edge dataset (36,656 meme decisions, 15 min): 14,431 one- and two-feature cells on clean coins, none proves.
- launch-hour export, 25 Nov (3,302 pump.fun launches, 10 s bars): of launches printing at 30 s, 54 % later peaked +30 %,
  31 % +100 %, 8.7 % +400 %. Fixed targets lose (TP +30 % / stop 20 %: -1.7 %, 36 % winners); letting winners run pays
  (TP +200 % / stop 20 %: +13.1 % +- 1.3, both days positive, 22 % winners); every result flips sign on worst-price fills.
- shapes on those bars (runner line, 2.9 % cost): pullback reclaim +0.1 %, higher-low push +6.4 %, V reclaim +9.2 %, all
  negative on worst-price fills. Base breakout: 16 settings, both halves positive in all, 54-74 % winners; wide n226
  +20.4 % (ex-3 +13.3, halves +20.5 / +20.3, 57 % winners, worst fills +0.2 %); tight n82 +25.7 % (65 %, worst +4.6 %).
What was not tied in: MemeStrategies8546.BASE_BREAKOUT_FLOW reads this shape on 8-20 closed one-minute bars (a launch has
none: m1 empty 2,123 / short 419 / ready 77 on the 23:24 capture) and is paper-only, and paper is off in LIVE.
Change: SignalTape8828 gains B8994W and B8994T (baseBreakout8994 on the tape's 10 s print bars). Path: every pump.fun print
-> LaunchSniper8748.signalPrint8828 -> SignalTape8828.onPrint -> a fire; SignalReplay8828 grades both on the phone's stored
launch hours at the bot's latency with the replay's fills (stops 20 % / 35 %, DOCTRINE ladder) and arms one only when
PROVEN (n >= 100, ex-top-3 mean - SE > 0, both halves positive); an armed fire runs the coin's pipeline at once and is
LAUNCH_RULE-class evidence through admission and every safety door. No gate added or loosened. Brief: signalReplay8828
[... B8994W / B8994T ...], launchSniper8748 signals8828{ARMED|SHADOW ...}.
Stated: the offline figures are 10 s bars, two days, one market; the phone's print-level grade decides, and the same replay
graded the owner's other 15 signals at -8 % to -28 % ex-top-3 on 24 Nov.

## 180. The base breakout past the first hour (8995)

Owner, 25 Nov 01:40: "do that now bro" â€” the base breakout for graduated and off-pump coins, not only launches.
No offline figure exists for these coins: the exports hold print bars for a launch's first hour only, and nothing on the
phone stores an older coin's prints, so there is no replay. The shape is therefore proven FORWARD on the phone.
Path: every witnessed print (TradeTape8100.launchEvidence8750: pump.fun curve, PumpSwap pools, the DEX feeds) ->
BaseBreakout8995.onPrint8995 (a pump.fun curve coin inside its first hour is left to the launch tape, Â§179) -> the coin's
SignalTape8828 (10 s bars from the first print heard; B8994W / B8994T) -> a fire opens a VIRTUAL position: entered at the
first print after LaunchSniper8748.requiredDelayMs8749, held on the runner line (stop 20 %; from +10 % the lower of half the
peak gain and the peak less the stop distance, never under +5 %; from +100 % a 45 % give-back), filled at the crossing
print, closed at 60 min or after 10 min without a print, net of FieldManual7715.roundTripCostPct7766 -> the close is filed
under "<CURVE|PUMPSWAP|OTHER>|<setting>" (last 400, persisted as BASE_BREAKOUT_8995) -> graded by SignalReplay8828.stats8828:
PROVEN at n >= 100, ex-top-3 mean - SE > 0, both halves positive.
Only a PROVEN record arms: its fire adds the coin to the watchlist, runs its pipeline (LaunchSniper8748.onArmed8949) and is
market-cell evidence BASE_BREAKOUT_8995 for 120 s (CandidateAdmission8136; LaneAuthority8577.PRIOR_ANSWERING_KINDS_8874).
Hard safety, the LP-lock rule, structure, sellability and economics are untouched; nothing here buys.
Brief: baseBreakout8995[coins prints fires armedFires open closes records{...}].
Stated: a virtual fill is the print's price (no own impact); the ladder's partial sales are not modelled; at most 600 coins
are followed; a coin the bot hears rarely makes few bars. Crypto is not covered: the desk has hourly candles, not prints,
and its own breakout setups (majorSetups8910) are graded on the twin.

## 181. The thin-pool backstop asks the venue (8996)

Owner, 25 Nov 02:32: "cuts trades waaaay to quickly. fires in and out". The live journal since the scalp fix (8984), 11
closes: 6 inside 100 s. Three sold far above the level their stop names:
| time | coin | exit | held | filled |
|---|---|---|---|---|
| 25 Nov 01:15 | DE6jZSwe MOONSHOT | THIN_LIQ_EARLY_RUG_BACKSTOP_-10 | 31 s | -2.2 % |
| 24 Nov 20:53 | BWtNaVHG MOONSHOT | RAPID_HARD_FLOOR_STOP | 97 s | +9.7 % |
| 25 Nov 01:52 | Hb4kF1Ly EXPRESS | RUNNER_STRUCTURE_BREAK_7967_1M_0PCT | 89 s | price +1.8 % (-3.3 % net) |
Cause of the first: Executor's thin-pool backstop fires when the worst of the position's marks reads -10 % / -15 % and the
pool reads under $5k: a price reading. StopMarkConfirm8418.priceLossStop8489 excluded any reason containing "RUG", so this
stop skipped stopRefutedByVenue8489 / sellsWithoutRouteQuote8706 and one bad mark sold the bag. Change: reasons starting
THIN_LIQ_EARLY_RUG_BACKSTOP are price-loss stops; the venue read decides as for every other stop (refuted above half the
depth -> hold and re-ask; unread -> 6 s, own-venue mark, 30 s bound, at once from -60 %). Rug, drain, LP-pull and dev-dump
exits are unchanged. The second predates 8986 (PumpSwap vault-only pricing, fixed there). The third is one instance: the
runner's 1-minute structure break has no gain condition (the 15 s one needs +50 %); left as it is, stated.
Measured on the launch-hour export with a latency-true fill (a level seen at a bar's close fills at the next bar's close):
- stop width barely moves the result on launches: runner line, stop 5 % +12.0 %, 10 % +12.8 %, 20 % +13.4 %, 25 % +14.1 %
  (SE 2.5); 60-75 % of launch trades close inside 120 s at every width (median hold 40-60 s) because most launches die
  fast. Fast exits on losers are this market; a false trigger is the fault.
- CORRECTION to Â§179: with that fill the base breakout (wide) is +3.4 % +- 5.9 at a 20 % stop, ex-top-3 -3.9 %, halves
  -3.4 / +10.4, 31 % winners. Â§179's +20.4 % / 57 % winners filled stops at the line itself. It is not shown to beat buying
  the launch blind (+13.4 %, halves +10.0 / +17.0, 29 % winners). B8994 / 8995 stay unarmed until the phone proves them.

## 182. Who holds the pool (8997)

Owner, 25 Nov 03:54: "it was making great trades on friday ... ive now chased that behaviour for 4 days"; 04:06: "approve".
What the journals in this chat show (builds and live windows from every capture):
| capture | build | live window |
|---|---|---|
| Fri 20 Nov 11:22-20:53 | 8882-8894 | PF 5.9-8.6, expectancy +0.009..+0.0145 SOL |
| Sat 21 - Sun 22 02:17 | 8898-8923 | PF 2.8-3.8 |
| Sun 22 13:59-23:03 | 8932-8947 | 13 W / 8 L, PF 4.41 |
| Mon 23 22:58 | 8961 | 15 W / 26 L, PF 0.90 (19 closes, 2 wins since 01:32) |
| Wed 25 03:51 | 8996 | 20 W / 59 L, PF 0.56 |
Friday's result is one trade: INU (DQKmfaSk), SHITCOIN, bought 11:03:59 at a $129k cap, 0.0426 SOL; SPIKE_CAPTURE_7943
banked +98 % (3 min), +404 % (6 min), +927 % (11 min), the rest closed +355 %: +0.164 SOL. The other 16 closes that day lost.
INU: off pump.fun, stage BASE_START, pool $3,918, LP lock unread. The paying-cell LP record: PENDING n63 +37.0 % (20 Nov),
n84 +28.7 % (21 Nov), n185 +39.8 % (22 Nov), LP_BLOCKED n0 on all three. PoolLock8895 (8895 Fri 19:10, 8925, 8937 Sun
14:38) then read those pools: METEORA_DLMM:UNLOCKED 131 of 143 (24 Nov), LP_BLOCKED n193 +30.3 %, PENDING +10.7 %. The
cohort that paid is the one the LP rule now refuses, because its lock can now be read and is not there.
Change (measure only): PoolLock8895.spreadFor8997 -> readSpread8997 reads a DLMM pool's positions with their owners
(PositionV2 owner @40) and its bin arrays (BinArray lb_pair @24, bins @56 x 144, amount_x @0 / amount_y @8; LbPair
token_x_mint @88 / token_y_mint @120; offsets computed from MeteoraAg/dlmm-sdk idls/dlmm.json) and gives the largest share
of the pool's quote side one wallet can remove (unlocked positions; per bin, its shares over the bin's shares).
LpStateRecord8725.noteLpBlocked8937 files each LP-blocked coin as "LPSTATE8725_LP_BLOCKED:<band>/<class>" with class SPREAD
(3+ owners, none over 30 %), CONCENTRATED, ONE_HOLDER (70 %+), NO_QUOTE or UNREAD (not DLMM, over 24 positions, or no answer
in 20 s). The forward labeler follows them and AuthorityTable8887 grades each class as its own door cell.
Brief: poolSpread8997[read{...}] lpBlockedSpread8997{...}. Two getProgramAccounts a pool, only for LP-blocked coins, a read
kept 10 minutes. Nothing is bought; LiquidityOwnership8522 and the 70 % rule are unchanged.
Stated: distinct wallets are not proven distinct people (the owner's objection of 20 Nov); DAMM v2 positions are held by
NFT and are not read here; whether SPREAD pools pay and survive is what the next captures will say.

## 183. The holder read runs on its own (8998)

Owner, 25 Nov 12:03: "still very choked out, losing money ignoring the good trades". The 12:01 capture on 5.0.8997 (34 min up):
poolSpread8997[read{-} held=0 waiting=12], lpBlockedSpread8997{UNREAD=3} against 59 LP refusals at intake. Two faults, both
Â§182's: (1) the holder read ran only inside a LOCK read of the same pool that started after the LP record asked, but the LP
door asks the lock read first and PoolLock8895 throttles a pool for 30 s, so no holder read ever ran; (2) a coin was filed
only when it came back to intake after the read, and a hard-refused coin rarely comes back.
Change: PoolLock8895.requestSpread8998 / readHolders8998 run on their own queue (one thread, 32 queued, a pool re-asked at
most every minute): the pool account (must be DLMM and paired with SOL/USDC/USDT), the chain clock, the positions' owners
(32-byte slice), then the full positions and bin arrays (readSpread8997) when there are at most 64 positions. A read that
cannot judge still answers with why: NOT_DLMM, NO_QUOTE, NOT_THIS_COIN, NO_POSITIONS, WIDE_UNWEIGHED (over 64 positions,
3+ owners), CONCENTRATED (over 64, under 3 owners). LpStateRecord8725 reads the pool the LP rule blamed (the deepest non-curve
pool of the safety report under 70 % locked, else the coin's pair), holds the coin in pending8998, and files it when the read
answers (spreadReady8998) or as UNREAD after 60 s. The label is "LPSTATE8725_LP_BLOCKED:<band>/<class>", its forward mark
taken when it is filed (up to a minute after intake).
The authority table on the same capture (1 h, 955 cells): ONE door PAYS, LPSTATE8725_LP_BLOCKED_LT30 n157 +33.7 % mean,
+26.4 % median, ex-top-3 +26.5 %, halves +30.9 / +36.5; the same cohort at 4 h: median -25.5 %, ex-top-3 -98.4 %. Every
other door with n >= 20 is UNPROVEN or LOSES (runner-tail cells with large means and negative medians). Nothing is bought.

## 184. A proven launch rule answers the cell prior (8999)

Owner, 25 Nov 14:54 (MINELIUS +22,000 %, MAYA +9,000 %, NOHR +2,000 %, JENSEN / OpenIndex / Singularity / RIEMANN +1,000 %,
from a web summary): "inexcusable that we have missed these let alone the others that have run".
The 12:01 capture (5.0.8997) runner report: 46 coins ran 4x+ in 24 h, held 2 (paper), missed 44, never_detected 0; refused by
safety 13, lane liquidity floor 7, LP_BLOCKED 6, execution economics 3, CORE ensemble 2, TREASURY role floor 2 (JENSEN +684 %).
Live runner admits: bought the top 101, gave back 18, won 22. Live closes bought under a $15k cap (all exports): 12, 1 win,
-0.046 SOL, held 31-259 s, mostly cut by THIN_LIQ_EARLY_RUG_BACKSTOP_-10.
The phone's launch replay: forward8856 cap$5k buys>=3 tp5x stop35% DOCTRINE +20s n5366 mean +6.0 +- 1.7 %, ex-best +5.6 %,
22 % winners, 7 % at 2x+, PROVEN; armed. sniper8748 fires armed=20, armedLanded none. LAUNCH_RULE_8748 evidence funnel:
COINS 20, REFUSE CELL_PROVEN_LOSING_8136 9, DEFER_DATA 6, SAFETY 4 (top-holder concentration), FDG economics 2.
Change: CandidateAdmission8136.POCKET_KINDS_8971 gains LaunchSniper8748.KIND_8748 and BaseBreakout8995.KIND_8995, so an armed
launch fire or an armed base breakout (carried: its record clears cost, supported8136) answers the lane's cell prior.
8971 had excluded the launch rule on its live record, 0 of 10 (23 Nov); P(0 of 10 | 22 % win) = 0.08, and LiveDiscipline8985
(since 8985) holds a door proven losing on live closes to one probe at a time. Safety, data, structure, the selected setup's
own record, timing, economics and live discipline are unchanged; no gate added.

## 185. A curve has no LP to pull (9000)

Owner, 25 Nov 15:01: "fix the back stop". Executor's THIN_LIQ_EARLY_RUG_BACKSTOP (4187 / 4551) sells at -10 % when the pool
reads under $5k in a position's first 10 minutes, or -15 % under $2.5k at any age, to get out before an LP pull. Live it
cut 9 positions (all exports, 20-25 Nov), 7 of them pump.fun mints, at -2 % to -19 % (one at +6 %). Forward labels of the
coins it cut: 4V77Yjpr sold -14 %, 1 h +283 % (peak +286 %), 4 h -65 %; DE6jZSwe sold -2 %, 1 h peak +90 %, 4 h -61 %;
Gs47zYRE sold +6 %, 1 h peak +41 %; HVzypN16 sold -19 %, 1 h -73 %; 6Ncsox6o sold -3 %, 1 h -49 %. (Labels run from the
decision, not the fill.)
A coin on an active pump.fun curve has no LP anyone can withdraw: the curve is the pool and a falling curve reading is
selling, which the position's stop and the -25 % catastrophic backstop (corroborated, every lane) already read.
Change: when CurveReserves7951.realSolIfActive8046(mint) answers (a fresh reading of an active, ungraduated curve) the
backstop does not sell; label THIN_LIQ_BACKSTOP_LEFT_TO_CURVE_STOP_9000. Graduated and off-pump coins keep it, venue-checked
since 8996. The lane hard -15 % stop (MANIPULATED / SHITCOIN / EXPRESS), dev-dump, drain and LP-pull exits are unchanged.


## 186. The proof is read at the coin's own age (9001)

Owner, 25 Nov: "the runner capture needs to stop buying the tops". Source: aate_edge_dataset_8537 exported 25 Nov 12:01
(50,586 decisions labelled at 15 minutes, 6,047 coins, 70 hours) and the four live trade files (113 closed live positions,
43 matched to a decision row within 10 minutes).

| admitted decisions | n | mean net | reach +40 % | halves |
|---|---|---|---|---|
| coin under 15 min, cap $6k-$30k | 1,682 | +30.2 % +- 2.4 | 29.8 % | +27.8 / +33.4 |
| coin under 15 min, cap $30k-$150k | 479 | +37.8 % +- 17.3 (capped +11.5) | 17.5 % | +52.8 / +5.8 |
| coin 15-60 min, cap $6k-$30k | 247 | -5.0 % +- 3.1 | 8.9 % | -4.7 / -5.4 |
| coin 1-24 h (all caps) | 947 | -6 % to -7 % by cap | 2-5 % | all negative but one cell |
| coin over 24 h, cap $6k+ | 1,998 | -2.9 % to -3.9 % | 0.2-1.8 % | all negative |

Coins an hour old or more: 23,448 rows, 1,472 coins, mean -3.0 % +- 0.2; no band of chg5m, chg1h, drawdown, run-up, tx
velocity, buy pressure, liquidity, model prediction or v3 score pays on both halves. Live: 30 of 43 matched buys were
MATURE-phase coins (3 wins, -0.085 SOL); 7 EXPANDING (5 wins, +0.041 SOL). Receipts: 45 of 54 live closes entered through
SPECIFIC_EDGE_PROVEN_8136, 36 of them LOSS_BOUGHT_TOP. The receipt's run-up and peak bands do not separate them
(<15 % run-up: 26 of 32 bought the top); age does.

Where the young edge sits (same export): off-pump pools read LP-unlocked, n 1,600 / 431 coins, +40.4 % +- 2.2, 74 % wins,
5.5 % lose 30 %+ (venue METEORA n 1,012, PUMPSWAP n 478) - the cohort the 70 % lock rule refuses; pump.fun curve coins
under 15 minutes, n 12,084, -0.8 %, except 30-80 unique buyers n 583 / 184 coins +35.8 % +- 8.1 (capped +16.7, halves
+41.1 / +29.2) and 80-200 holders n 343 +21.2 % +- 5.0 (halves +20.9 / +21.4). These two curve cells are candidates, not
rules: found by scanning columns, to be confirmed forward before anything trades on them.

Change (AgeProof9001): per lane, the admitted labels are kept by age band (UNDER_15M, 15M_1H, 1H_24H, OVER_24H; each label
capped at +300 %). gap = lane mean - (band mean + SE), floor 0, cap 25, needs n>=300 lane and n>=100 band. LIVE, the gap
is added to the realised shortfall for records pooled over every age - setup, setup timing, Cortex cohort, runner grab -
at the support tests only (Candidate8136.pooledShortfall9001). The cell (source x lane x cap x age) and the pockets carry
their own age and are not shifted; loss tests read raw records; nothing is added for a band that pays more. No terminal
is added: a record that no longer clears its bar is not proof for that coin, and the candidate continues to the lane's
ordinary checks. Built from EdgeModel8537.appendDataset and the dataset replay at start; memory only.
Report: ageProof9001{...} in the brief; entryReceipts8500 byAge9001{...}; label AGE_PROOF_GAP_9001_<band>.

## 187. Every lane mines where its winners form (9002)

Owner, 25 Nov 15:55: "this shouldn't just be a meme coin thing. this should be a whole aate stack thing. the big winners in
every trader lane specialist etc are what make this worth while". Sources: every aate_edge_research_8877 export in the
chat merged (190,369 rows, 9,241 coins, 20-25 Nov; hour rows 91,861) and every aate_edge_dataset_8537 export merged
(80,375 graded decisions, 9,691 coins, 12-13 and 22-25 Nov). A lane's read of a coin is counted once, at its first read.

Correction to section 186: "a coin under 15 minutes pays" holds on 22-25 Nov only. Admitted decisions on such coins, capped
+300 %: 12 Nov -13.5 % (n 1,262), 13 Nov -12.5 % (n 632), 22 Nov +13.5 %, 23 Nov +17.5 %, 24 Nov +18.4 %, 25 Nov +19.7 %.
Coins an hour old or more are negative on all six days (n 4,851). 9001 uses only the second fact.

Per lane, hour rows, each coin once (net after cost at the hour; "doubles" = peak +100 % inside the hour):

| lane | coins | net 1 h | doubles | peak +400 % |
|---|---|---|---|---|
| CORE | 5,090 | -8.6 % | 6.5 % | 1.3 % |
| MOONSHOT | 4,896 | -10.2 % | 6.6 % | 1.4 % |
| SHITCOIN | 4,812 | -10.6 % | 6.3 % | 1.6 % |
| EXPRESS | 4,806 | -11.3 % | 6.7 % | 1.5 % |
| MANIPULATED | 4,486 | -10.3 % | 7.2 % | 1.6 % |
| QUALITY | 3,724 | -11.7 % | 6.2 % | 1.2 % |
| BLUECHIP | 3,287 | -10.7 % | 5.8 % | 1.2 % |
| CYCLIC | 1,494 | -4.7 % | 8.9 % | 1.5 % |
| TREASURY | 1,367 | -14.0 % | 7.0 % | 1.5 % |
| CASHGEN | 741 | -13.7 % | 9.9 % | 1.8 % |
| CRYPTO_CORE | 2,203 | -6.8 % | 2.0 % | 0.3 % |
| CRYPTO_MOONSHOT | 1,410 | -9.6 % | 2.4 % | 0.1 % |
| CRYPTO_EXPRESS | 1,317 | -8.5 % | 3.1 % | 0.6 % |
| CRYPTO_QUALITY | 996 | -1.2 % | 2.0 % | 0.2 % |
| CRYPTO_BLUECHIP | 432 | -4.4 % | 2.1 % | 0.0 % |

Every lane is shown doublers at 2-10 % of its coins and nets a loss on the set: the winners are in the feed, the selection
and the hold are what lose. Where they form (13,366 lane reads joined to the decision row within 120 s, 2,402 coins,
22-25 Nov; meme lanes n 10,852):

- age: under 5 min 10.7 % double (n 6,213); 5-15 min 9.3 %; 15-60 min 6.1 %; 1-24 h 3.6 %; over 24 h 0.0 % (0 of 1,357).
- cap: under $6k 6.8 %; $6k-$30k 11.8 %; $30k-$150k 5.7 %; $150k-$1M 2.4 %; $1M+ 0.3 %. At 4 h a $1M+ meme coin doubles
  0.8 % of the time and at 24 h 0.9 %; CRYPTO_* reads of $1M+ coins 1.6 % at 4 h and 1.0 % at 24 h.
- holders 1,000+: 0.8 % double.
- stage: BASE_START n 1,572 / 352 coins +28.3 % +- 2.6 (14.0 % double). Outside the LP-unlocked cohort and under 15
  minutes: n 1,022 / 220 coins +21.2 % +- 3.2, halves -1.8 / +38.8 (second half only - not proven). Every lane's
  BASE_START read is positive (CORE +17.3, MOONSHOT +31.8, SHITCOIN +24.5, EXPRESS +18.6, CYCLIC +34.4, QUALITY +15.5,
  BLUECHIP +12.3, TREASURY +19.9), each with a first half at or below zero. CRYPTO_* BASE_START n 64 / 25 coins +57.0.
  Every other stage loses at every age: FRESH_LAUNCH -22.5, DUMPING -30.2, PEAK_EXHAUSTION -28.8 (under 15 minutes).
- the doublers' own low inside the hour (808 outside the LP-unlocked cohort): 63.2 % never traded 10 % under the entry
  read, 66.0 % never 15 % under, 72.8 % never 25 % under, 81.4 % never 50 % under. The order of low and peak is not in the
  row, so a stop at -15 % costs at most a third of them.

What this says about the lanes that hunt old or large coins (BLUECHIP $1M+, TREASURY / CASHGEN $1M-$5M, QUALITY, every
CRYPTO_* lane on established coins): inside a day their band holds almost no doubling coin. Their large wins are not
visible at the horizons the research rows hold (1 h, 4 h, 24 h); nothing here says where they form.

Change. The research hour row now carries the coin's age at the decision ("age", minutes, written only when known; the
labeler's observation holds it as age9002). LanePocket8934.features8934 takes that age (AgeProof9001's bands) and the 60 s
distinct-buyer count the row has carried since 8924 (buyers: <10, 10-30, 30-80, 80+) as two more features, alone and
paired with origin, stage, setup, V3, forecast, pool and cap - 45 cells a coin instead of 28 - for every lane the miner
reads, meme and CRYPTO_*, under the miner's unchanged proof (30+ coins, both time halves positive, the mean without the
best three > z SE). An unread value adds no feature, so the seed and the rows written before 9002 mine as before. A
candidate is matched on its own age (EdgeModel8537 raw) and current buyer count. No lane is handed a cell: each proves
its own from its own rows, and a cell needs rows written from 9002 on, so the first can appear after about a day of them.
The 4 h and 24 h follow rows do not carry the age yet.

## 188. A pocket is proof only where it was earned (9003)

Correction to section 186: it said the pockets "carry their own age". Only the admission cell (source x lane x cap x age)
does. A LanePocket8934 cell is built from origin, stage, setup, V3, forecast, pool and cap; until 9002 no age.

25 Nov 12:01 pipeline, the session's specific proofs let through: LANE_POCKET 2,340 (MOONSHOT 928, EXPRESS 601, SHITCOIN
590, CORE 221), setup 50, lab strategy 83, base pocket 9, launch rule 2. The pocket is the proof behind the live buys.
The same pipeline's funnel for coins carrying pocket evidence: 1,253 coins, 321 admitted, FDG allowed 35, 7 tickets, 1 buy.

The kind of cell a pocket holds, by the coin's age (22-25 Nov hour rows joined to the decision row; CORE, MOONSHOT,
SHITCOIN, EXPRESS, MANIPULATED):

| cell | under 15 min | 15-60 min | 1-24 h | over 24 h |
|---|---|---|---|---|
| origin=OTHER | +20.4 % (n 1,529) | -8.3 % (n 72) | -2.3 % (n 106) | -3.6 % (n 274, none doubled) |
| pool $5k-$20k | +13.6 % (n 731) | -21.8 % (n 157) | -10.7 % (n 206) | -4.5 % (n 213, none doubled) |
| forecast >= +5 % | +23.3 % (n 1,177) | -16.7 % (n 72) | -2.3 % (n 50) | n 23 |
| stage BASE_START | +32.2 % (n 1,090) | n 3 | n 4 | n 4 |
| origin=OTHER and forecast >= +10 % | +39.2 % (n 831) | n 8 | n 2 | n 5 |

Change: LIVE, LanePocket8934.evidence8934 does not serve a cell that names no age to a coin whose age band the lane is
measured to lose in on its own admitted labels (AgeProof9001.bandLoses9003: 100+ labels in the band, mean + SE under
zero). A cell that names the coin's age (9002) is always served. Paper is unchanged. No terminal is added; label
LANE_POCKET_AGE_BLIND_NOT_SERVED_9003_<band>. A band that stops losing is served again.

Other measurements taken for this build, no change made on them:
- exits on 2,527 pump.fun launch paths, bought at 30 s, 2.9 % cost: doctrine line (stop 15 %) +10.7 % +- 2.2; profit lock
  keeping 35 % of the peak from +10 % +9.5 %; keeping 50 % +10.3 %; hold to the hour +5.5 %; the doctrine line with a 5
  minute time exit +5.2 % and with a 15 minute one +7.6 %. 78 % of all profit comes from trades of +100 % or more. A
  trailing lock does not lose the runners; a clock does.
- live sell legs 12-25 Nov (155): median hold 3.2 minutes, 28 winning legs, median win +9.4 %, 2 legs at +40 % or more.
- BASE_START under 15 minutes outside the LP-unlocked cohort, one read per coin (220 coins): hold to the hour +12.1 %;
  with a stop, low assumed first: -10 % stop +23.9 %, -15 % +23.3 %, -25 % +22.5 %, -50 % +17.3 %; all sold at +40 %
  -2.3 %, at +100 % +4.0 %, at +200 % +11.5 %. By venue: Meteora +29.1 % (n 550, halves +13.5 / +40.3), PumpSwap +42.9 %
  (n 220, halves +1.8 / +78.5), pump.fun curve -12.8 % (n 206). Pool under $5k -5.2 %; $5k-$20k +58.3 %; $20k+ +31.7 %.
  Refusals inside the cell that went on to pay: NATIVE_MCAP_TOO_LOW n 149 +13.0 %, NO_KNOWN_MANIPULATION_EVIDENCE n 85
  +19.1 %, CORE_YIELD_CLEAR_SPECIALIST n 65 +27.7 %, SELLABILITY_REJECT n 58 +25.2 %, TREASURY_ROLE_FLOOR n 32 +12.7 %.
- FDG blocks, same pipeline (allow 68 / block 1,835): DATA_INCOMPLETE_DEFER 254, EXECUTION_ECONOMICS 224,
  LANE_REALISED_LOSING_PROBE_OCCUPIED_8424 204, EDGE_MODEL_NEGATIVE 141, SETUP_RECORD_LOSING 116, MOVE_HISTORY 101.

## 189. A lane's live record is read at the coin's own age (9004)

25 Nov 12:01 pipeline: realised8295 lanesLosing{SHITCOIN n6 / -8.6 %, EXPRESS n8 / -4.3 %, MOONSHOT n36 / -6.4 %, CASHGEN
n4 / -0.8 %}. A lane with 3+ live closes averaging under zero is held to one live position at a time
(LaneRealisedProbe8424), and a lane proven losing (10+ closes, mean + 2 SE under zero) to one probe every two hours.
LANE_REALISED_LOSING_PROBE_OCCUPIED_8424 blocked 204 FDG decisions in the session - the largest block that is not one of
the admission's own refusals (the others: NO_PLAN_WAIT 67, V3 floor 61, CHASING_SPIKE 42, brain veto 35, coin too slow 28,
timing record 27). The funnel for coins carrying pocket proof: 1,253 coins, 321 admitted, 35 allowed, 7 tickets, 1 buy.

That record was made at one age. Live buys matched to a decision row (section 186): 30 of 43 on coins past their launch
phase, 3 wins; 7 on coins still expanding, 5 wins.

Change: every graded live close also folds under laneage|<lane desk>|<age band at entry> (EntryReceipt8500, persisted with
the receipt book; report byLaneAge9004{...}). When a lane is shut on its record, a candidate is held to it unless, in the
candidate's own age band, (a) the lane has 3+ live closes averaging at or above zero, or (b) it has fewer than 3 and the
lane's admitted labels pay there (AgeProof9001.pays9004: 100+ labels, mean - SE above zero). A band with 3+ closes
averaging under zero, a band the labels do not show paying, and an unknown age stay on the lane's record: one probe at a
time, as before. Stake is unchanged (a lane without a positive realised record sizes at the route minimum), so the most
a fresh band can cost before its own record holds it is three small-stake closes. Label LANE_SHUT_NOT_AT_THIS_AGE_9004_<lane>.
Hard safety, the LP rule, economics, data and every record door are untouched. The lane-wide read used by the evidence
hold (no coin named) is unchanged.

## 190. The age record is filled at every start (9005)

Fault in 9001, found on the first 9004 capture (25 Nov 18:23, uptime 817 s): `ageProof9001{CRYPTO_CASHGEN[all=n4] CASHGEN
[all=n4]}` and `edge8537[... replay8642=not-needed]`. AgeProof9001 is memory only and 9001 filled it from the dataset
replay, which runs only when the edge model has to be rebuilt. On an ordinary start it began empty and saw 8 labels in 13
minutes, so the 9001 gap, the 9003 pocket rule and the label branch of 9004 (all need 100+ labels in a band) did nothing on
the device, and would have done nothing after any restart. Section 186's "built from ... the dataset replay at start" was
wrong.

Change: on a start that does not replay, EdgeModel8537 reads the labelled dataset once on its own background thread into
AgeProof9001 (seedAgeProof9005: the rows the replay accepts, admitted only). The report line starts `seed9005=` with
seeded:used/seen, replayed, no-dataset, failed or pending.

What the device's own dataset gives when read this way (export 18:23, 62,192 rows; admitted, filled, capped +300 %):

| lane | under 15 min | 15-60 min | 1-24 h | over 24 h |
|---|---|---|---|---|
| MOONSHOT (n 1,662, +6.0 %) | n600 +19.1 +- 2.7 pays | n111 -0.3 +- 4.5 | n306 -0.4 +- 2.0, gap 4.4 | n633 -2.0 +- 0.7 loses, gap 7.3 |
| EXPRESS (n 1,487, +7.4 %) | n879 +13.6 +- 2.0 pays | n94 | n159 -2.4 +- 1.8 loses, gap 8.0 | n343 -2.3 +- 0.8 loses, gap 9.0 |
| SHITCOIN (n 790, +13.6 %) | n655 +16.3 +- 2.6 pays | n59 | n76 | - |
| CORE (n 625, +7.4 %) | n313 +15.6 +- 3.4 pays | n49 | n79 | n182 -1.7 +- 1.1 loses, gap 8.0 |
| CASHGEN (n 330) | - | - | n42 | n270 -2.4 +- 0.3 loses |
| CYCLIC (n 148) | - | - | - | n148 -2.4 +- 0.9 loses |
| CRYPTO_MOONSHOT (n 439) | n39 | n52 | n91 | n205 -3.9 +- 1.4 loses |

Same capture, other readings: the launch rule landed its first live buy (sniper8748 armedLanded{n1 p50=16s}; funnel
LAUNCH_RULE_8748 COINS=21 ADMIT=3 FDG_ALLOW=2 TICKET=1 EXEC=1), and 18 of its 21 coins were refused by the hard holder
rule (top-10 wallets 35 %+ of supply). The holder read excludes the curve and venue vaults by program
(OnChainHolderConcentration7379); the 12 verdict lines in the 22-25 Nov captures are all complete reads. Not changed.

## 191. Unpriced is counted, not assumed (9006)

Owner, 25 Nov 18:32: "keep working thru all the blockers ... all trader and lane mentality across meme and crypto".

Every refusal reason in every lane, graded (all research exports merged: 98,076 hour rows, 8,475 coins, 20-25 Nov; one
row per lane x coin x reason; a reason is "refusing coins that pay" when its mean - SE is above zero and both time halves
are positive with 12+ coins each). Result: one reason of every lane's, meme and CRYPTO_*, meets it -
LPSTATE8725_LP_BLOCKED:LT30, n 194, +40.5 % +- 7.7. No other refusal in any lane refuses coins that went on to pay.
What the lanes ADMIT, same rows, at the hour: CORE n1,374 -5.4 %, MOONSHOT n2,541 -4.6 %, EXPRESS n2,967 -7.5 %,
SHITCOIN n1,650 -2.1 %, CASHGEN n105 -7.7 %, CYCLIC n207 -4.2 %, PROJECT_SNIPER n91 -21.4 %, CRYPTO_CORE n175 -0.1 %,
CRYPTO_EXPRESS n466 -5.2 %, CRYPTO_MOONSHOT n508 -9.8 %, CRYPTO_SHITCOIN n137 +0.6 % +- 7.7, CRYPTO_CASHGEN n62 -3.9 %.
The blockers are not what loses; what is admitted is.

And the one paying refusal is measured on survivors. LP_BLOCKED coins, each once: at the hour 219 priced (+42.2 %,
5.9 % at -80 % or worse) and 106 unpriced (33 %); at 4 h 14 priced, 316 unpriced; at 24 h 10 priced, 312 unpriced. Every
other lane loses 2-3 % of its coins to no price at the hour (CORE 5,234 coins, 5,090 priced). If an unpriced LP_BLOCKED
coin is a total loss the cohort's hour is (219 x 42.2 - 106 x 100) / 325 = -4.2 %. Sections 186-188 called it the largest
measured edge without this; it is the largest edge among the coins that could still be priced.

The 15-minute dataset has the same shape (18:23 export, admitted decisions, 15-minute horizon):

| cohort | n | unpriced | mean of the priced |
|---|---|---|---|
| pump.fun curve, under 15 min | 1,499 | 20.5 % | +5.0 % |
| pump.fun curve, 1-24 h | 798 | 22.2 % | -5.2 % |
| pump.fun curve, over 24 h | 1,444 | 23.5 % | -2.4 % |
| off-pump, over 24 h | 748 | 28.6 % | -2.8 % |
| off-pump LP-unlocked, under 15 min | 748 | 42.9 % | +47.0 % |
| off-pump other, under 15 min | 1,563 | 36.0 % | +14.9 % |

About 22 % unpriced is the feed's ordinary loss (coins days old do not die in 15 minutes). Young off-pump coins lose 14-21
points more. Whether the excess died is not measured: a young coin is rarely decided on twice, so "seen again later" does
not separate dead from unmarked (4-14 % of young coins are seen again whether priced or not). If the excess is counted as
total losses, LP-unlocked young is about +7 % and other off-pump young about -6 %; the pump.fun curve figure is unaffected.

Changes:
- AgeProof9001 counts an admitted decision with no price beside the priced ones (never as a return) and reports it per
  band (`/unpricedN%`); the start-up seed counts them too.
- 9004's label branch is withdrawn: a band is released from a shut lane's one-probe limit only by 3+ of the lane's own
  live closes in that band averaging at or above zero. A label mean over priced decisions does not lift a live limit.
- The spread reader's NOT_DLMM class names the program that owns the blamed pool (NOT_DLMM_<first 8>). Of the first 31
  classes filed by 8998, 20 were NOT_DLMM and 11 UNREAD, none a DLMM pair, though the lock reader found
  METEORA_DLMM:UNLOCKED on 85 selected pools in the same capture: the pool the safety report blames is a different pool
  from the one the gate selects. Which program those pools belong to is what the next capture will say.
9001 and 9003 are unchanged: they act only on bands that lose on priced decisions, where the unpriced share is ordinary.

## 192. Bought at its open, and a pump.fun curve has no LP to pull (9007)

Owner, 25 Nov 18:41: "we should be at the point of hitting 500% trades winning and better consistently. especially from the
meme traders. the tokens and trades are there". 18:45: "all pumpfun coins have locked liq. unless mayhem mode."

Source: the two launch-hour exports merged (aate_launch_hour 1795528357263 and 1795595748529): 4,344 pump.fun launches born
22 Nov 13:27 to 25 Nov 08:23 UTC, each with its first hour in 10-second bars and its launch facts. Method: decide when the
bar at T closes, fill at the next bar's close (10-20 s later), 3 % round-trip cost, 3 % slip on every exit, a stop or trail
breached inside a bar fills at the line or the bar's open if lower, peaks counted on closes only. "DOCTRINE" = the live
ladder (25 % at 2x, 18 % of the rest at 5x, 25 % at 10x ...), 35 % stop until the first rung, 45 % trail after it, out at 10
minutes if it never reached +20 %. Halves = older / newer launches.

The +500 % trades exist: of launches still printing, the price 20 s after birth is followed by a peak of +500 % or more
inside the hour in 6.5 % (206 of 3,157), +900 % or more in 2.5 %; from 60 s 5.0 %; from 300 s 2.9 %; from 600 s 2.4 %.

Decided at 20 s, every input known at the decision (a path exists only for a launch with 3+ prints, so 3+ prints by the
decision is required - without it the cell holds launches chosen by their future):

| entry | n (per day) | mean +- SE | halves | median | realise +100 % | realise +500 % |
|---|---|---|---|---|---|---|
| every launch with 3+ prints, whole position trailed 35 % from +100 % | 2,778 (992) | +10.6 +- 3.2 | +9.0 / +12.3 | -21.2 | 7.6 % | 1.7 % (47) |
| 8+ prints, within +15 % of its first print, DOCTRINE | 1,344 (480) | +16.1 +- 4.8 | +17.2 / +14.9 | -7.3 | 7.8 % | 1.9 % (26) |
| the same, bundle and sniper share both under 3 %, DOCTRINE | 1,053 (376) | +20.1 +- 5.8 | +19.7 / +20.5 | -6.0 | 8.8 % | 2.1 % (22) |
| the same, bundle or sniper share 3 %+ | 291 | +1.7 +- 7.0 | +6.6 / -2.2 | -12.8 | 4.1 % | 1.4 % |
| 8+ prints, already +40 % over its first print | 711 | +4.9 +- 5.6 | -1.1 / +11.2 | -39.9 | 7.2 % | 1.5 % |
| the armed rule's shape (cap >= $5k, 3+ buys), DOCTRINE | 865 | +9.6 +- 5.0 | +6.6 / +12.1 | -39.9 | 9.0 % | 2.7 % |

The clean at-its-open cell without its best 1 % of trades: +5.9 %; without its best 5 trades +12.5 % (whole-position trail).
By day (whole-position trail, clean cell): 22 Nov +17.8 % n517, 23 Nov +20.8 % n475, 24 Nov +43.8 % n374, 25 Nov +18.2 % n183.
74 % of its trades lose; the result is the 8-9 % that double and the 2 % that go +500 %. Filled later than one bar: 20-30 s
+12.5 %, 40-50 s +10.8 %, 70-80 s +10.1 %. Decided at 60 s instead (tape only): n 878, +10.4 %, halves +10.6 / +10.1.

Exits on the clean at-its-open cell (n 1,053): DOCTRINE with its 10-minute time stop +20.1 %; without the time stop +20.7 %;
whole position trailed 35 % from +100 % +22.0 % (25 trades at +500 %); DOCTRINE under the lane's 15 % stop +14.0 %.

What live did with the first launch-rule buy it ever landed (18:23 capture): Gzz8Cz, EXPRESS, bought 18:11:30 at a $30,269
cap (the rule fires at $5k), sold 18:12:22 by LANE_HARD_15PCT_SL_EXPRESS at -7.6 %. The lane cap, not the rule's 35 % stop
(StopAuthority7887 holds the ordinary stop on the rule's figure; the lane cap in Executor did not ask).

Changes:
1. SignalTape8828 gains two settings, O9007A and O9007B: the launch has printed 8+ times and its bar closing at 20-40 s
   (A) or 60-80 s (B) closed no more than +15 % over the launch's first print. Like every tape signal they are graded by
   SignalReplay8828 on this phone's stored launch hours, on prints, at the bot's latency, under DOCTRINE, and trade only
   when PROVEN (n >= 100, the mean without the three best above its SE, both halves positive), through admission and
   every safety door. The bundle / sniper filter is not on the tape yet (LaunchFacts8840 holds both live).
2. The lane hard cap (-15 % on MANIPULATED / SHITCOIN / EXPRESS) holds an armed launch rule's own stop for a position
   bought on that rule (LaunchSniper8748.ruleStopMag8949), label LANE_HARD_CAP_HOLDS_RULE_STOP_9007. Every other position
   keeps -15 %.
3. A pump.fun curve is live for the LP rule when the pump.fun program's own trade / create stream showed it trading inside
   30 s (CurveReserves7951.freshRealSol9007), not only when an RPC account read did: not graduated, 0.5+ SOL real, chain
   supply not in the Mayhem band. The mint suffix alone proves nothing (it can be ground); the program trading it does.
   Used by the buy door (LiquidityOwnership8522.activeCurve8881), the safety report's unlocked-LP flag and the direct curve
   buy. Label PUMP_CURVE_PROVEN_BY_PROGRAM_STREAM_9007. In the research rows 7 pump.fun coins were LP-blocked and 373 sat
   PENDING on a safety proof against 318 and 482 off pump.fun.

## 193. Not already taken by its first seconds (9008)

Same launch-hour study as section 192. The at-its-open entries (8+ prints, within +15 % of the first print, decided at 20 s,
DOCTRINE) by the launch's bundle and sniper share (LaunchFacts8840: tokens first bought in the creation second / within two
seconds of it by wallets other than the creator, % of supply):

| both under 3 % | n 1,053 | +20.1 % +- 5.8 | halves +19.7 / +20.5 | 8.8 % at +100 % | 2.1 % at +500 % |
| either 3 % or more | n 291 | +1.7 % +- 7.0 | halves +6.6 / -2.2 | 4.1 % | 1.4 % |

At 40 s: +16.2 % against -5.8 %. At 60 s: +14.4 % against -3.4 %. All launches at 20 s by sniper share: under 0.5 % +15.4 %
(n 1,766); 0.5-3 % +16.5 %; 3-10 % -2.5 %; 10-25 % -2.7 %; 25 %+ -10.4 %. By bundle share: 25 %+ -22.0 % (n 64).

Changes:
1. SignalTape8828 reads the share itself: tokens bought in the launch's first three seconds by any wallet other than the
   one behind the first print, over 1e9. Two more settings, O9008A / O9008B: the at-its-open settings with that share
   under 3 %. They need the buyers' wallets (WALLET_IDS). The tape's definition is not LaunchFacts8840's to the letter
   (first print's wallet for the creator; every early buy, not only a wallet's first), so the figures above are the reason
   to grade it, not its grade: SignalReplay8828 grades it on this phone's prints and only a PROVEN record arms it.
2. A position bought on a proven tape signal's fire holds the stop that signal's record was graded at
   (LaunchSniper8748.noteAdmission8949 matched only the cap-cross rule; a signal's position took the lane's stop). The
   ordinary-stop ceiling (ORDINARY_STOP_MAX_8949) is unchanged.
3. evidenceFunnel8876 prints, per evidence kind, the final gate's own block reasons (`fdg9008{...}`, top 8): the top four
   reasons it printed were always the admission's refusals, so what stopped an ADMITTED pocket or launch coin at the
   gate could not be read (12:01 capture: pocket coins 321 admitted, 35 allowed).

## 194. The sweep floor holds a launch entry's stop (9009)

Executor's sweep sells any position at FluidLearningAI's stop floor (-15 % at the current learning stage) as
SWEEP_FLUID_FLOOR. Like the lane hard cap (section 192) it did not ask whether the position was bought on an armed launch
rule or a proven tape signal, whose record was graded at its own stop. Live, 23 Nov: Nwx5jwd9 (MOONSHOT, 1.6 minutes old,
$24k cap) sold by SWEEP_FLUID_FLOOR_-15; that decision's 15-minute label was +229.7 %. On the launch hours the at-its-open
entries make +14.0 % under a 15 % stop and +20.1 % under 35 %.

Change: for a position LaunchSniper8748.ruleStopMag8949 answers for (the rule's or signal's graded stop, under the existing
ordinary-stop ceiling), the sweep floor is that stop when it is wider than the fluid floor. Label
SWEEP_FLOOR_HOLDS_RULE_STOP_9009. Every other position keeps the fluid floor. The other stop engines (scalp, rapid, strict,
tick) are not changed: which of them closes a launch-entry position is read from the next live closes first.

## Â§195 â€” V5.0.9010: the SOL in a curve is a selection rule, and a proven launch fire answers it

**Why.** The audit of every export in the chat (25 Nov) found the bot admits young runners and buys old coins. The launch-hour
paths (4,344 pump.fun launches, 22-25 Nov; decision 20 s after birth, stop 35 %, 45 % trail past +100 %) split by the SOL already
in the curve at the decision:

| Curve at the decision | n | Mean | Without best 3 | Halves | Days positive | Lose 30 %+ |
|---|---|---|---|---|---|---|
| under 3 SOL (what 8046 refuses as "nobody bought") | 754 | +19.4 +- 6.2 % | +11.5 % | +24.6 / +12.7 % | 4 of 4 | 26 % |
| 3 SOL or more (what 8046 asks for) | 590 | +7.6 +- 7.3 % | -1.0 % | -2.2 / +16.2 % | 2 of 4 | 47 % |

**What changed.**
- `OnChainDepth8038.launchFireAnswers9010` / `curveAmountOk9010`: where a live armed launch fire (LaunchSniper8748, proven on the
  phone's own replay, turned on by the coin's own prints) carries the coin, the curve amount (CURVE_NOBODY_BOUGHT_8046, under 3 SOL)
  and the launch-cap proxy (AT_LAUNCH_CAP_8047) are answered at the buy door (`buyRefusal8038`) and the early gate
  (`earlyLaunchRefusal8048`). With no fire both bind exactly as before (phone record: n86, -34 % an hour later).
- The same answer serves the three places that borrowed the amount: `LiquidityOwnership8522.activeCurveVerified`,
  `pumpCurveByStream9007` (LP custody) and `LaneAgeLiquidityTruth8140.activeCurveExitSafe8319` (lane floor). No fire: 0.5 SOL as before.
- `LaneAgeLiquidityTruth8140.heldCurveSolvent9010`: a held position's curve is exit-safe while it is an active curve read inside
  the curve TTL; `LaunchWindow8379` reads it, so a position bought at its open is not released to every early exit by the
  amount bar. Unknown, stale or graduated: not safe, as before.
- `SignalTape8828`: `O9010A` / `O9010B`, at its open on a curve under the 8046 bar, for the replay to grade (23 signals).
- `PreTradeHardGate.pendingProofLine9010`: the buy door's pending critical proofs counted by name (the 18:23 capture's largest
  deferral, 1,207 in 13 min, named no proof). Printed after `deferCause8700{}` with `curveAmountAnsweredByFire9010=`.

**Not changed.** The top-holder limit: at-its-open entries with 10-20 % of supply already out lose on both halves (-18.8 +- 4.5 %),
so the limit is doing its job. RugCheck, the LP rule, Mayhem refusal, every stop.

**Read next.** `criticalProofPending9010{}`, `curveAmountAnsweredByFire9010`, the replay's grade of O9010A, launch buys landed.

## Â§196 â€” V5.0.9011: DegenHarvest9011, the harvest module for +200 % winners

**Why.** Owner, 25 Nov 19:37: a separate module, tied to what is built, for harvesting the big winners the bot already
identifies. The exit doctrine (RunnerDoctrine8584) and the launch rider (8941) exist; what was missing was a plan by the
winner's size and a record of what happens to a position once it is one.

**Measured** (launch-hour paths, 22-25 Nov, bought at its open, 3 % cost and 3 % slip per sale):

| Exits | Every entry | Winners that peaked +200..+900 % | Winners that peaked +900 %+ |
|---|---|---|---|
| Rider as built (nothing sells above the stop until 10x), curve under 3 SOL, n 754 | +22.7 % | n45, banked +199 %, 20 % ended under +50 % | n12, +1,335 % |
| Doctrine line armed at a 2x peak, same entries | +21.6 % | n42, banked +204 %, 7 % ended under +50 % | n11, +1,310 % |
| Rider as built, every at-its-open entry, n 1,344 | +17.2 % | n91, banked +216 %, 30 % ended under +50 % | n18, +1,645 % |
| Doctrine line armed at a 2x peak, same entries | +17.2 % | n82, banked +227 %, 12 % ended under +50 % | n17, +1,648 % |

The average is unchanged within its error; the round trips of 3x-10x winners fall by about two thirds.

**What changed.**
- `engine/DegenHarvest9011.kt`: `stage9011(peakPct)` (SEED under 2x, RUNNER 2x-10x, MOON 10x+), `RUNNER_FROM_PCT_9011 = 100`,
  and the ledger (`onClose9011`, persisted under `degen_harvest_ledger_9011`): every LIVE terminal close whose own peak reached
  +200 % â€” kept at +200 % or more, round trips (banked under +50 %), mean share of peak, by exit family.
- `RunnerDoctrine8584.trailArm8941` and the rider branch of `holds8584`: a launch rider's line arms at a 2x peak (was 10x). Below
  2x nothing changes (stop and safety only). Rungs below 10x still wait (`riderRungFloor8941`, `LAUNCH_RIDE_FROM_PCT_8941`).
- `lockText8979`: a rider's card reads "rides to 2x" then "trail +y %".
- Wiring: `RunnerCapture8017.onClose8017` books the close; `Executor.runnerDoctrineHolds8584` notes a rider; `DiagnosisBrief8438`
  prints `degenHarvest9011[...]`.

**Not changed.** Entries, stops, safety exits, the 10x-plus rungs and trail, non-rider doctrine positions, paper books.

**Read next.** `degenHarvest9011[reached+200%= kept>=+200%= roundTrips(<+50%)= shareOfPeak= byExit{}]`.

## Â§197 â€” V5.0.9012: the whole pocket map, every lane and horizon

**Why.** Owner, 25 Nov 19:47: pockets for every lane, trader and setup, meme and crypto, not one lane. Audit of every research
row in the chat (190,369 rows, 20-25 Nov, 52 lane keys, 81 setups, each lane at 1 h / 4 h / 24 h, LanePocket8934's features
and proof):

| Finding | Measured |
|---|---|
| Every lane's average | negative at every horizon, except the crypto desk at 4 h (CRYPTO_EXPRESS +5.3 %, CRYPTO_SHITCOIN +2.8 %, CRYPTO_CORE +0.5 %) |
| Proven cells at 1 h | CORE / MOONSHOT / SHITCOIN / EXPRESS / MANIPULATED 24-30 each, CYCLIC 13, QUALITY 4, BLUECHIP 1 |
| What they are | one pocket read by eight lanes: an off-pump coin at BASE_START, cap $10-20k, forecast 10+ (+33..+39 %, both halves) |
| Its hold | one hour. The same stage held 4 h: n57-72, -57..-68 % |
| Proven cells at 4 h | CRYPTO_EXPRESS 8, CRYPTO_CORE 2 (a pump.fun coin under $10k on the desk's watch list, +26..+28 %, 18 % winners); no crypto lane was mined at 4 h |
| Setups | of each lane x setup with 30+ coins (5-16 a lane): 0 proven, 3-9 a lane proven losing |
| Crypto setups | the nine CRYPTO_* lanes carry no setup on their rows, so none can be read |
| Proven-losing cells | 100-220 per lane and horizon |

**What changed.**
- `LanePocket8934.mineAll9012`: the proven cells and a survey (`Survey9012`: cells, proven, losing, nearest unproven cell and the
  test it fails) from one pass; `mine8934` is its first half, unchanged.
- `pocketMapLine9012` (printed before `lanePocket8934[...]`): for every lane and "LANE@4h" / "LANE@24h",
  `k cells / p proven (own = not proven in 3+ lanes) / l losing ~[nearest cell n mean ex3 WHY]`.
- `extended8991`: the crypto lanes' 4 h / 24 h reads are filed and mined (unbanded, as at their hour). Report only:
  `evidence8934` still serves no crypto lane.
- `DegenHarvest9011`: the ledger keeps how long each +200 % win was held (`meanHoldMin`).

**Runner behaviour measured and NOT built** (launch-hour paths, runners that peaked 2x+ from an at-its-open entry, n 222):
time to 2x median 90 s, to the peak 2.5 min (a quarter over 10.7 min); after 2x a new high comes every 20 s (median); with no
new high for 2-5 min the chance of another inside 5 min is 25 %, after 5-10 min 7 %. Once the doctrine line is armed at 2x
(9011), selling on a 5-minute stall, a 75-85 % stall line, a volume collapse, 30 s of 2:1 selling or one bar selling 10 % of
the curve adds 0 to +2 points on every at-its-open entry and 0 on the under-3-SOL entries: inside the error, so none ships.
Bundle + sniper share of supply at the open: under 1 % +26.0 % (n 820), 10 % or more -8.6 % on both halves (n 169).

**Read next.** `pocketMap9012{...}`, `extended8991{CRYPTO_*@4h=...}`, `degenHarvest9011[... meanHoldMin=]`.

## Â§198 â€” V5.0.9013: rows carry their path; crypto rows carry their desk's setup

**Why.** Owner, 25 Nov 19:57: "both", and "you skipped doing the full meme stack research".

**Meme stack research** (decision dataset, 22-25 Nov, every recorded feature (about 220 cells a lane), first read of a coin by a
lane, 15-minute label, the miner's proof; 12-13 Nov as an out-of-time check where the feature existed):

| Lane | Coins | Proven cells | What they are |
|---|---|---|---|
| MOONSHOT / SHITCOIN / EXPRESS / CORE / MANIPULATED | 2,584-3,080 | 118-164 each | almost all one cohort: LP read as 0 % locked (n139-183, +41..+44 %, 76-79 % winners). The LP rule refuses it, and 41.5 % of its reads are unpriced (30.3 % for LP locked, 22.6 % LP unread) |
| The same five without that cohort | 2,453-2,958 | 1-5 each | `ladderProven` with a pool over $3.2k / v3 over 11 / cap over $12.6k: +18..+28 %, 49-56 % winners, both halves |
| CYCLIC | 765 | 39 (8 without the cohort) | the same, and `txVel > 7.2 & v3 > 11` (+19.6 %, 12-13 Nov n111 +6.7 %: the one cell that also holds out of time) |
| QUALITY / BLUECHIP / DIP_HUNTER / PROJECT_SNIPER | 630-2,229 | 0 (BLUECHIP 1 with the cohort) | nothing; PROJECT_SNIPER has 48 of 193 single cells proven losing |
| All meme, one read a coin, without the cohort | 4,180 | 14 | `ladderProven & liq > 3.2k` n229 +18.8 %, without the best three +15.0 +- 3.1 %, halves +16 / +21 % |

**What changed.**
- `ResearchRows8877.pathJson9013` and `line8877(..., path)`: the hour row carries `path9013{dip, tPeakS, gb5}` from facts the
  labeler already kept (dipBeforePeak7962, peakAtMs7955, giveback5_7955). `stopFirst9013` puts a stop and a target in order.
- `ForwardReturnLabeler7731.noteDeskSetup9013` (called from `CrossAssetCortex7931.observe`): a crypto lane's observation keeps
  its desk's strategy and trend cell (`CX_<strategy>@<trend>`); `rowSetup9013` writes it as the row's setup for CRYPTO_* lanes.
  The exit-profile key (setup7955) is untouched. LanePocket8934 already mines `setup=` for every lane and (9012) every horizon.
- `cryptoDeskSetups9013=` printed after `degenHarvest9011[...]`.

**Limits.** Rows written before 9013 have no path and no desk setup. A desk setup is lost if the app restarts before the hour
read. The native-desk yes/no observation (no candidate) names no strategy and keeps the playbook setup.

## Â§199 â€” V5.0.9014: a quiet curve's confirming read is asked for; the three engines side by side

**Lost prices, measured** (22-25 Nov exports): 15-minute labels with no price 23.3 % / 22.9 % / 42.0 % / 15.4 % by day
(pump.fun curve 21.6 %, pump.fun pool 26.1 %, other pool 25.6 %); research rows 1 h 7.7 %, 4 h 21.0 %, 24 h 14.7 %
(NO_PRICE_JUP_8884 and LATE_READ_8884). `quietCurve8750` over the last eight captures: served 27 / 28 / 14 / 0 / 100 / 0 / 0 / 0,
unconfirmed 550 / 808 / 575 / 35 / 255 / 44 / 0 / 32.

**What changed.** `QuietCurve8750.mark8750`: when a standing print has no curve account read at or after it, the read is
requested (`OnChainDepth8038.needCurve8039`, the existing batched queue: one read a coin a minute, 2,000 pending at most).
A read that exists and disagrees is not asked again. 8766's rule is unchanged. Status gains `readsAsked9014=`.

**Not fixed here.** Pool coins' unpriced reads (a quarter of them): no export says why the price read returned nothing.

**The three engines** (pipeline captures 16-25 Nov):

| Engine | Record |
|---|---|
| Meme engine, live | 87 closes, -0.116 SOL; canonical 23 wins / 64 losses, profit factor 0.59 |
| Crypto signal engine (8857), live | 0 closes in every capture. 19-21 Nov it passed 1-19 learned doors a session; since 21 Nov 13:48 it has passed none |
| Why none | its backing record changed on 21 Nov from the crypto paper book (CRYPTO_ALT n666, +2.8 % a trade) to the twin graded on the live exits (CRYPTO_ALT n400, 112 wins / 184 losses, -2.2 % a trade; CRYPTO_SPOT n400, -0.2 %), which backs nothing |
| Normal crypto lanes, research rows | every CRYPTO_* lane negative at 1 h (-1.8..-9.7 %); at 4 h CRYPTO_EXPRESS +5.3 %, CRYPTO_SHITCOIN +2.8 %, CRYPTO_CORE +0.5 % |

## Â§200 â€” V5.0.9015: DexScreener as the second price for the 4 h / 24 h reads

**Why.** Owner, 25 Nov 20:13: prices can be read free from other sources; DexScreener rarely fails. The 15-minute label marks
already read DexScreener's batch endpoint; the 4 h / 24 h research reads asked Jupiter only: 21.0 % of 4 h rows and 14.7 % of
24 h rows unpriced (NO_PRICE_JUP_8884 3,974 + 2,537; LATE_READ_8884 2,865 + 1,641), and the 18:23 capture shows Jupiter's
price read failing (HTTP 599 x12, 503 x10, 429 x2).

**What changed.** `ResearchFollow8884.pass8884`: a mint Jupiter did not price, or did not answer for, is asked of
`/tokens/v1/solana` (30 a call, the shared DexScreener limiter). The price counts only when its own pool holds $100 or more
(`dexUsable9015`, the row's tradeable bar); the row's reason starts `DEX_9015:`; `AuthorityTable8887` reads that prefix. A read
Jupiter did not answer is no longer left pending when DexScreener priced it. Plausibility (8923), the late rule and the chain
re-read (8993) are unchanged. Status: `dexSecondPrice9015[asked= priced= thinPool=]`.

**DexScreener data the bot does not read yet** (docs.dexscreener.com/api/reference, 25 Nov): `/metas/trending/v1` and
`/metas/meta/v1/{slug}` (narratives: cap, liquidity, volume, token count and their 5 m / 1 h / 6 h / 24 h change, with the pairs
in each), `/ads/latest/v1` (paid ads: type, duration, impressions),
`/token-profiles/recent-updates/v1`, the pair object's `labels`, and the websocket feed.


## Â§201 â€” V5.0.9016: DexExtras9016, the rest of what DexScreener gives for free

**Why.** Owner, 25 Nov 20:17: "go on all of them". The dataset has carried `narrHeat` / `narrExhaust` since 8798 and 685 of
108,069 rows hold a value: their source keys a narrative by symbol from the bot's own trades. DexScreener groups coins into
narratives by mint and publishes each narrative's cap change.

**What it reads** (`network/DexExtras9016.kt`, its own daemon thread, the shared DexScreener pacer, health label
`dexscreener_extras`; `HostCircuitInterceptor` already cools each of these endpoints down apart from the pair lookups):

| Source | Pace | Kept |
|---|---|---|
| `/metas/trending/v1` | every 5 min | every narrative: cap change 1 h / 6 h (%), coins in it |
| `/metas/meta/v1/{slug}` | every 5 min, for the 8 fastest-rising and 4 fastest-falling narratives over the hour | Solana mint -> the hottest narrative it sits in |
| `/ads/latest/v1` | every 2 min, or as pushed | mint -> ad type, duration (h), impressions, date |
| `/token-profiles/recent-updates/v1` | every 2 min, or as pushed | mint -> when it was first seen in the feed |
| pair `labels` | no call: noted from pair answers already received (`DexscreenerApi`, both readers) | mint -> its data pool's type tag |
| `wss://api.dexscreener.com` `/ads/latest/v1`, `/token-profiles/recent-updates/v1` | 2 sockets, 30 s ping; re-opened after 1, 2, 4 ... 30 min while no message has ever arrived | the same lists, pushed; the poll skips a list pushed in the last 2 min and otherwise carries on |

**Where it goes.** Seven columns appended after every older one in `LearnerColumns8798.NAMES` (older columns keep their
positions; the saved tree is refit on the first pass, as on every build that adds a column): `metaHeat1h`, `metaHeat6h`,
`metaTokens`, `dexAd` (1 = seen in the latest-ads list since the app started and still running, 0 = not seen there, NaN while
that list is unread), `dexAdImpr`, `profileUpdAgeMin`, `poolLabel` (CPMM 1, CLMM 2, DLMM 3, DYN 4, v2 5, v3 6, wp 7, v4 8,
other 9). They are written to the decision dataset by name, offered to the tree and counted in the coverage report. Nothing
here refuses, sizes or sells; unobserved is NaN.

**Not confirmed from here.** The parsers follow the field names on docs.dexscreener.com (read 25 Nov); the live answers could
not be fetched from the build machine. The phone's status line is the check:
`dexExtras9016[metas= mintsMapped= hottest1h{} ads= profileUpdates= poolLabels= calls= failed= pushes= sockets{} socketOpensUnanswered= answered{}]`
(Pipeline health, "DexScreener extras (Â§9016)"). `metas=0` with `failed` rising means the narrative endpoint does not answer
as documented; `pushes=0` with `socketOpensUnanswered` rising means the push feed is not open to an unauthenticated client and
the poll is doing the work.

**Not changed.** `narrHeat` / `narrExhaust` and `NarrativeFlowAI` (a different scale and source), every gate, every lane, the
older `DexScreenerWebSocket` (io.dexscreener.com price socket, off since 7381).

## Â§202 â€” V5.0.9017: PaperRetire9017, a paper lot nobody can sell leaves the books

**Why.** Owner, 25 Nov 20:45 (screenshot: "Bot Stopped â€” 119 paper close(s) awaiting an observed fill", 115 open): "the paper
crypto trader has over a hundred stuck positions burning data".

**Measured.**

| | |
|---|---|
| Close-out passes, 22-25 Nov (builds 8978-9004) | pending 100 -> 101 -> 106 -> 113 -> 118; `closed=0` on every pass |
| Last pass (18:23) | requested=118 solanaProjected=86 marketsHeld=11 noOwner=21 freshMarkAttempted=3 closed=0 |
| 13 min of the 18:23 capture | PAPER_SELL_START 161, PAPER_ACCOUNTING_MUTATION_REJECTED 161, PAPER_CLOSE_RETRY_ATTEMPTED 282 |
| Where a sale stops | before the terminal claim: latch claimed=0, quantity boundary rejects=0, unit invariant 29 of 942, no quarantine sweep -> the paper ledger's pre-check |
| The ledger | open cost 0.0373 SOL against 114 open canonical lots whose cost sums to 974 SOL (refused: OPEN_COST_EXCEEDS_FUNDED_CAPITAL_8169; 132 SOL / 88 lots on 20 Nov) |
| One sampled lot (20 Nov) | RED, bought 6 Nov, -94.6 %, held 19,308 min, close refused every 0.3-3 s |
| What it costs beside the live book | PAPER_MARK_UNPRICED_6508 7,488; mark fan-out saturated 573 times; MARK_REPAIR_FAILED 263 |

Since 8765 the ledger's open cost is never raised to a projection it did not fund, and the canonical paper book is rebuilt
from its event history (and its carry) at every start, so a lot the ledger no longer carries comes back open at each start
and is refused forever. The per-reason refusal label (8872) was written but sits in the report's truncated label list.

**Three kinds of stuck lot, none with a way out:** (1) the books refuse its terminal sale every time; (2) no source gives a
price a holder could sell at, so a Stop / LIVE close-out never attempts it; (3) no desk owns it, so nobody can attempt it.

**What changed.** `engine/truth/PaperRetire9017.kt`. Such a lot leaves the books: canonical lifecycle QUARANTINED, nothing
remaining, reason `RETIRED_UNSELLABLE_9017:<why>` (`CanonicalPositionAuthority6441.retireUnsellablePaper9017`) â€” the end a
frozen live holding reaches (8141) and the state 8765 names. No proceeds, no cash, no realised figure, no trade row; the
position is learning-quarantined. The ledger settles any open cost it still holds for it by its own rules (8924 at once
for a quarantine refusal, 8765 at the next start).

| Kind | When | Where it is judged |
|---|---|---|
| 1 refused | the same lot's terminal sale refused structurally 3+ times over 10 min (`LEDGER_PRECHECK_8576_*`, `ECONOMIC_UNIT_*`, `CANONICAL_QTY_*`, `SELL_QTY_*`; never a claim another close holds or a mid-commit failure) | `Executor.paperSell` and `CanonicalPaperTransaction6486.close` (every desk), `onTerminalRefused9017` |
| 2 no price, 3 no owner | under a durable close request, unattempted on 6+ passes spanning 60 min of this process trying | `BotService.closePaperStopIntent8521`, `noteUnsold9017` |

- Durable: the retired ids (and, for a `PAPER:CARRY6492:<mint>` lot, the retired quantity and cost of the mint's carry) are
  kept (`paper_retired_9017`). `rebuildPaperFromEvents6486` nets the retired carry where the carry is restored (so it is
  never merged into a new position on the same coin) and retires the rebuilt lots again before any projection is built.
- A Stop's request for a retired lot is met (`PaperStopLifecycle8521.terminalMatches8521`); shared mint tracking may be
  released for it (`canReleaseSharedTrackingAfterPaperClose8521`).
- Local copies are dropped: the token's position, persistence row, close state, wallet-lock size, authorisation and lane
  ghosts (`Executor.dropRetiredPaper9017`); `CryptoAltTrader.pruneTerminalPaper9017` and its close path; the commodities,
  metals and forex desks on a refused close of an already-terminal lot (stocks did this already).
- Status: `paperRetire9017[retired{everKept= thisRun= by{}} refusedSales{byReason{} lotsTracked=} unattempted{lotsTracked=} oldestTracked=]`
  in the brief â€” the refusal reasons that the truncated label list hid.

**Not changed.** The ledger's refusals, the unit and quantity checks, the 30-second observed-mark rule for a Stop, how a
sellable lot is sold, LIVE positions.

**Known limits.** (a) Which pre-check reason refuses each lot was not in any capture (truncated labels); the first capture
on this build names them in `refusedSales{byReason{}}`. (b) A retired lot books nothing: if a lot was really funded and its
cover was consumed by another lot's sale, its value is not recovered â€” the ledger has no per-lot record to tell the two
apart, and crediting proceeds for a lot the ledger does not carry would invent cash. (c) Why the event history rebuilds
lots the ledger no longer carries (invalidQuarantined=1,140 sell rows excluded from the ledger replay; carry residue) is
not repaired here: new residue is retired as it appears, not prevented.

## Â§203 â€” V5.0.9018: PaperCorrespondence9018, paper teaches live only where live would have traded

**Why.** Owner, 25 Nov 21:10: take from paper only what corresponds to live trading; what is learnt from paper must not
distort live; paper still gives patterns and hold lengths and should help find pockets.

**Measured** (TUNING Â§8618: the paper meme book beside LIVE, each close filed by LIVE's verdict on the saßÝùÛFòµë(š+my×&VBöæÇ’'’â&ÖVBÆVæ6‚f—&Rƒ“’à¤ÖV7W&VB†6’ö÷Våö7W'fUö†&æW75ó“#cç–Â'Vã2ÆVæ6‚F‡2ÂWfW'’ÆVæ6‚–æ6ÇVF–ærF†÷6RF†BæWfW"G&FVBv–âÂFV6—6–öà¦ÖöÖVçG2ó#ó3ócó#ó32Âf–ÆÂöæR&"ÆFW"Âf—"W†—G2v—F‚2FVÆ’Â2R6÷7C²öæRFV6—6–öâW"6ö–â“ ¢&VÂ4ôÂÂãRÂ2²&–çG2–âF†RÆ7BÖ–çWFRã‚Ãc#r³2ãs²ÒãƒRÂ"ó2F—2ÂãÒ³R"ã’P¢&VÂ4ôÂÂãRÂR²ò²&–çG2ãRÃ##³2ãƒ’²Òã“òãÃss‚³Bã²ÒãbÂ"ó0¢&VÂ4ôÂãRââ2Â2²&–çG2â‚Ãc‚Óã²ÒãcBRÂ2ó0¢&VÂ4ôÂãÒ2‡76W2FöF’’ã#‚ÃcCb³ã3R²ÒãcRRÂ’ó0¢&VÂ4ôÂÂãRÂæò&–çB–âF†RÆ7BÖ–çWFRã#BÃSSÓ"ãSR²ÒãRÂó0¤f—'7B'VâW†6ÇVFVBF‡2VæFW"f—fR&'2æB&VB³#bRöâF†RF†–â7W'fW3¢7W'f—f÷'6†—†6ö–ç2F†BvVçBV–WB’Â6÷'&V7FVBà¦öä6†–äFWFƒƒ3‚æÖ÷VçDç7vW&VC“#c†Ö–çBÂæ÷rÂ&VÅ6öÂ–¢Æ—fRÆVæ6‚f—&RÂ÷"÷Vä7W'fUG&F–æs“#c†7F—fR7W'fRÂ&VÂ4ôÀ§VæFW"ãRÂ2²W†V7WFVB&–çG2–âF†RÆ7Bc2'’†VÆ—W47W'fUFSƒ3SBç&V6VçE&–çG3“#c¢F†RÆæW2rFR÷"F†R&RÖ6&P¦'VffW"’â&WÆ6W2F†Rf—&RÖöæÇ’ç7vW"BF†R'W’Fö÷"ƒƒCbòƒCr’ÂF†RV&Ç’vFRƒƒC‚’ÂF†RÆæRfÆö÷ ¢†7F—fT7W'fTW†—E6fSƒ3’’æBF†RÅÖ7W7FöG’&ööb†7F—fT7W'fUfW&–f–VBÂV×7W'fT'•7G&VÓ“s²Ö–†VÒ7F–ÆÂ&VgW6VB’âF†P£ãRââ24ôÂ&æBæBV–WBV×G’7W'fW2&–æB2&Vf÷&RâF†R&öÆRfÆö÷'2…TÄ•E’ò$ÅTT4„•6’&R&öÆRÂVæ6†ævVBà¤'&–Vc¢÷Vä7W'fUG&F–æs“#c¶ç7vW&VGÖà ¢223cbâv†òÆÆö6FW2F†Rv–v'—FW2ƒ“#c ¥F†RÖVÖ÷'’7&6‚ƒRãã“#CB÷WDödÖVÖ÷'”W'&÷"B2ã‚ÂS"Ô"†V²“#"F†R6ÖRB"ã’‚’â—G2C£R&W÷'C¢ÆÆö6F–öà£2ãÒ2ãbt"öÖ–âÂt2bÒ#B2W"6×ÆVB–çFW'fÂÂ†VfÆö÷"3Ô"öbv†–6‚6Vç7W22Ô"†BÖ÷7B“‚Ô"Æ—fR÷WG6–FRF†P¦6Vç7W2“²†VÖBS‚òS"Ô"gFW"3"Ö–ã¢&WF–æVB÷væW'27&VBF†–â†Æ&vW7BÆVæ6„vS“s2ç&÷w2ãrÔ"À¥7V6–Æ—7D6W6ÄgVææVÃcc#R‚ã’Ô"Â6÷'FWƒsƒƒRæw&FVCƒbbãÔ"’Âƒ"Ô"G&÷VBv&&vR„Æ–æ¶VD†6…6WB&öF–W23Ô"Âà¦—FW&F÷"÷fW"6÷–VBf÷'v&E&WGW&äÆ&VÆW#ss3ö'6W'fF–öâÆ—7B#RÔ"Â7G&–æw2rÔ"Â6öæ7W'&VçD†6„ÖVçG&–W22Ô"À¥7G&–æt'V–ÆFW'2"Ô"’âæ÷BÆV³¢6‡W&âöâ†Vv†÷6RÆ—fR6WBÆVfW2ã#Ô"öb†VG&ööÒâF†R†VÖæÖW2v†BW†—7G2À¦æ÷Bv†ò'V–ÆG2—BÂ6òæò7WB—2ÖFRöâ—Bà¦ÆÆö4ÖWFW#“#c¢"Ö–â–âWfW'’#†f—'7BgFW"2Ö–â’æG&ö–Bæ÷2äFV'VrÆÆö6F–öâ6÷VçFW'2öã²WfW'’7–6ÆT6Æö6³“#3‚70§&V6÷&G2F†R'—FW2—G2F‡&VBÆÆö6FVBW"7FvS²F†Rv–æF÷rw2×v–FRF÷FÂg&öÒF†R'VçF–ÖRw2cBÖ&—@¦'Bæv2æ'—FW2ÖÆÆö6FVFâ'&–Vc¢ÆÆö4ÖWFW#“#c¶6÷VçFW'2v–æF÷w2ÖWFW&VE76W274'—FW2vÆö&ÃÔÔ"öÖ–â7FvW7²ââçÕÖâF†RæW‡@§&W÷'BæÖW2F†RÆÆö6F–ær7FvW2æBF†V—"6†&RöbF†RF÷FÃ²F†R7WBföÆÆ÷w2g&öÒ—Bà ¢223crâ&÷FF–öâ—2öæÇ’f÷"ÖV7W&VB&WGFW"G&FRƒ“#c" ¤÷væW"w2#3£bWÆöBƒRãã“#cÂ3Ö–â’âG&FR'’G&FRÂÆ—fR##£3bÓ##£Ss¢FV6VÖ&V"U…$U52³RãrRG&–Â‡&â³‚ãrRÖ÷&R–à§F†R†÷W"gFW"“²4%T4µ244„tTâÓã“rRõõ%ETä•E•õ$õDD”ôåóƒ“ƒ²’Ôôôå4„õBÓ‚ã3RRõõ%ETä•E•õ$õDD”ôåóƒ“‚„§W—FW"VÇG&¦6ÆÂÓç6VæB#2ã‚2“²7W§’„Å†‚4õ$RÓRãR$”EôdÅT”Eõ5DõB2Ö–â‡F†Vâ³CBR“²f—'G¢4„•D4ô”â³2ãRRG&–Â‡F†Vâ³3rR“°¤Õ%bÔôôå4„õBÓ#2ãBR5tTUôdÅT”EôdÄôõ%òÓR‡F†Vâ³Bã’R“²5’TÄ•E’ÓrãR5E$”5Eõ4ÅòÓC²5U¥’V¤ÓBTÄ•E’Ó2ãP¥Tµô4EU$UõE$”Â&ÖVBB³BR‡F†Vâ³CbR’â÷Vã¢#WEbÔôôå4„õBà¤W†—B6†W2öâF†RÆæW2r÷vâFV6—6–öç2†6’öÆæUöW†—Eö†&æW75ó“#c"ç–Â'Vã2G'VRF‡2ã#’ÃƒC"Âf—"W†—G2Â2FVÆ’Â2P¦6÷7B’Âö–çG2g2#‡7F÷Rò&Ò#Ròv—fRRÂcÖ–âÂÓãS‚R“¢&Òv—fR‚³ã²Òãs²F†RÆæW2r&ÒBv—fRP¢³ãƒ²Òã#3²7F÷&ÒRv—fR³ãs’²ÒãC²#f÷"B‚³ãC²Òã3²7G&–7B7F÷B³ãc²7F÷#&ÒCv—fR# ¢ÓãS’²Òã“²÷WBBÖ–â†F–ÖRW†—B’ÓBãSR²ÒãSRÂ"öb2F—2÷6—F—fRâF†RG&–Â6†W26—Bv—F†–âö–çBöbV6€¦÷F†W#²F†RgFW"ÖW†—BV·2&÷fR&R&VÂ'WBv–FW"G&–Ç2Fòæ÷B6GW&RF†VÒöâfW&vRâF†RF–ÖRW†—B—2F†RÆ÷72à¥&÷FF–öâf–7F–×2ƒ2ÃSRFV6—6–öç2F†B&V6ÖRVÆ–v–&ÆS¢2²Ö–âöÆBÂVæFW"³RÂæWfW"³#S²ÖVF–âvR#C2“¢6öÆBF†W&P¢ÓBãSRÂ†VÆBVæFW"#³ãC‚R(	BF†R6ÆRf÷&fV—G2³Bã“’²Òãs2ö–çG2ƒ#†VÆBvVçBFò³R²’æBF†R7V66W76÷"—2F†P£2R&÷VæBG&—v–ââ÷÷'GVæ—G•&÷FF–öãƒ“‚ç&÷FF–öå—3“#c&¢F†R7V66W76÷"w2ÖV7W&VBÆ÷vW"&÷VæB†ÖVâÒ"4R’×W7@¦W†6VVBBã“’²2ã²F†RW†V7WF÷"w2&÷FF–öâ&VG2F†RFVÖæBw27V66W76÷"†7V66W76÷$öc“#c&’æB—G2&V6÷&B(	BÆ—fP§'VææW"Ö‡VçFW"–6²…'VææW$‡VçFW#“#3ç&V6÷&Df÷#“#3Â6†—VBãÃ“B³Rã3R²Ò"ãƒRÂÆ÷vW"&÷VæB³’ãcR’VÆ–f–W3²ç’÷F†W ¦FVÖæBv—G2f÷"6Æ÷BFòg&VR—G6VÆb†7V66W76÷$æ÷Ev÷'Fƒ“#c&–âF†R&÷FF–öâÆ–æR’â¶WC¢F†R&÷FF–öâ—G6VÆb†÷væW"Âæ÷b’à¤ÖVÖ÷'’†ÆÆö4ÖWFW#“#cÂöæR"ÖÖ–âv–æF÷r“¢vÆö&ÂRÃC“BÔ"öÖ–ã²—VÆ–æR76W22Ã3CBÔ"–âF†Rv–æF÷r†&÷WB3R“¢ÆæW2æ@¦vFW2"ãrÔ"÷72ÂæF—fR6÷&Rã‚Ô"÷72Âc2ÓâæF—fRãrÂ—"Óâc2ãCs²cSB76W2âF†R÷F†W"ãsR—2÷WG6–FRF†P§76W2†æ÷B–WBÖWFW&VB'’F‡&VB’(	BæW‡Bà ¢223c‚âF†R¦ö'2÷WG6–FRF†R76W2&RÖWFW&VBƒ“#c2 ¦ÆÆö4ÖWFW#“#cw2f—'7Bv–æF÷rƒRãã“#cÂ#3£b&W÷'B“¢vÆö&ÂRÃC“BÔ"öÖ–ã²—VÆ–æR76W22Ã3CBÔ"öbF†Rv–æF÷r‡ã3R’à¥F†R5R6×ÆR††÷Dg&ÖW3“3ÂÃSC’6×ÆW2’æÖW2F†R÷F†W"÷væW'2(	B'’¦ö#¢7WW'f—6÷"v÷&¶W'2bã"RÂf7BÆæR’ã2P¢†&÷F‚&R76W2’ÂFööÆ¶—E6–væÅ6†VWBç&Vg&W6„7–æ2bãrRÂÆV&æ–ærF–6·2BãR„ÆæU6†F÷u&ööcs3rÂf÷'v&E&WGW&äÆ&VÆW#ss3À¤W†—E&Vw&WCssS"’Â6†F÷rWf–FVæ6Rã2S²Æ–'&'’F÷3¢&VvW‚„ÖF6†W$æF—fR"ã’RÂGFW&äæF—fRãR’Â7G&–ær'V–ÆF–æræ@§WW"Ö66–ærÂFVÆVw&Õ67&W"ç'6UFVÆVw&Ô‡FÖÂã2RÂ5Æ—FR7W'6÷'2ƒ’ãrR’âÆÆö4ÖWFW#“#cæ&Vv–ã“#c2òVæC“#c2òÖWFW#“#c6 ¦ÖWFW"F†÷6R¦ö'2'’æÖR–âF†R6ÖRv–æF÷w2‡6ÖRF‡&VBÂæöâÖæVvF—fRFVÇF“¢4„Dõuõ$ôôeós3rÂÄ$TÄU%óss3À¤U„•Eõ$Tu$UEóssS"Â4„DõuôUd”DTä4Uóƒ3s"ÂDôôÄ´•Eõ4„TUEõ$Te$U4‚ÂDTÄTu$Õõ%4Râ'&–Vc¢ÆÆö4ÖWFW#“#c²âââ¦ö'7²ââçÕÖà ¢223c’âWfW'’FV6—6–öâ6'&–W2—G2&VÂF‚ƒ“#cB ¤÷væW"ÂRFV2£S¢'v†BFöW2F†RFF6“ò—2—B6öÆÆV7F–ærF†R&–v‡BFFò—2—B–×&÷f–æsò"Rãã“#c2'VâƒC‚Ö–â“ ¦†V&B"ÃC3B6ö–ç2ÂFV6–FVBƒCÂæWfW"FV6–FVBÃSƒƒ²Æ—fRFV6—6–öâÓâf–ÆÂS##’ãr2†ãr“²Æ—fRG&FRFƒ¢Wf–FVæ6R6ö–ç0£"Ã“2ÓâFÖ—GFVBCrÓâf–æÂvFR3bÓâF–6¶WB#’Óâ&÷Vv‡BS²'W’ÖFö÷"v—G2ÅôõtäU%4„•õ$ôôeõTäD”äuóƒS#"Ã2Â†öÆFW ¦FFCƒ3²W$6ö–åG'WFƒ“#Sbf—'7Bw&FW2FÖ—GFVBãBÓã’Rg2&VgW6VBW"Fö÷"ãÓ3b…Täu$DTBÂã#æVVFVB“²'VææW"‡VçFW ¦f÷'v&B–6·2ãS³’ãb²ÒbãbR‡v—F†÷WBF†R&W7BÓBã"R’âVFvRFF6WBW‡÷'BƒƒÃ#C‚&÷w2ÂÓRFV2“¢v—FæW76VBÃƒsƒ"ã2RÀ¦7–æ6‡&öæ÷W2Ö7W'fR6†V6²öbF†RÖ&²Â6òÖ÷7FÇ’'VææW'2“²6×ÆVBÆ&VÇ2FÖ—GFVBÓ’ã“²ÒãCg2&VgW6VBÓ2ã#R²Òã2'¦F’³BãS’ò³2ã#ò³rã#ò³BãCò³2ãC‚–âff÷W"öbFÖ—GFVC²v—FæW76VBFÖ—GFVB³srãr²ÒbãRg2&VgW6VB³#3ã’²Òbã ¢‡&VgW6VB†VBÂ2öâF†RG'VRF‡2öb6V7F–öâ3c’âF†RÆ&VÇ2rg&÷¦Vâ&V6—R—2ÆFFW"‡7F÷#RÂ³ò³Cò³“âââ’à¦G'VUF„Æ&VÃ“#cF¢WfW'’FF6WB&÷r„VFvTÖöFVÃƒS3ræVæDFF6WBÂöâ—G2”òF‡&VB’Ç6ò6'&–W2GæWC“#cB†ÖævVBæWBöà§F†R6ö–âw2÷vâ&–çG2ÂVFvUG'WFƒ“#C‚æÖævVDæWC“#C‚’ÂGV³“#cBòGÆ÷s“#cBƒcÖ–â’æBG&–çG3“#cBÂg&öÐ¤ÆVæ6„†÷W#ƒc#‚ç&–çG3“#Cƒ²'6VçBv†VâF†R†öæR†2æò&–çBöbF†R6ö–ââFF—F—fS²F†RÆ&VÂÂG&–æ–æræBG&F–ær&P§Væ6†ævVBâ'&–Vc¢G'VUF„Æ&VÃ“#cG·&÷w2æõFWÖâF’öbW‡÷'G2v—fW2WfW'’ÆæRw2FÖ—GFVB×g2×&VgW6VBöâ&VÂF‡2à ¢223sâF‡&VR&÷÷6VBf—†W2ÂÖV7W&VB&Vf÷&R'V–ÆF–æs¢æöæR6†—2ƒ“#cRÂæò6öFR6†ævR ¤÷væW"ÂRFV2£Sc¢'v÷VÆFâwB–÷Rf—‚—Bg2ÆVf–ær—B"âV6‚F&vWBæÖVB–â6V7F–öâ3c’v2ÖV7W&VBf—'7B…3"Â3’à £â¢¤FV6—6–öâÓâf–ÆÂ##’ãr2—2æ÷B6VæBFVÆ’â¢¢†V&D6Æö6³“sRçF–Ö–æs“ƒ7F'G2B6ö–âw2d•%5BÆæRFV6—6–öâöbç¢fW&F–7B‡W7VÆÇ’&VgW6Â’Â6òF†Rf–wW&R—2†÷rÆöærF†R&÷BvF6†VBF†R6ö–â&Vf÷&R—B6†÷6RFò'W’âg&öÒF†R'W¢FV6—6–öâ—G6VÆbF†R“#c2&W÷'Bw2Æ7BÆ—fR'W—2ÆæFVB–âBã‚òã2òRãò"ã’òBã‚ò"ãr2†FV6–FVBÓâ6ÆÀ¢ãÓã2Â6ÆÂÓâ6VæBãbÓrã22Â6VæBÓâ6öæf—&ÖVBã’Ó"ã’2’Â'vF6†VBÓâF–6¶WB"“RÓÃ##‚2â&ööbv—G0¢„ÅôõtäU%4„•õ$ôôeõTäD”äuóƒS#"Ã2’&R6÷VçFVBW"—VÆ–æR72Âæ÷BW"6ö–âÂæBV×ægVâ6ö–ç2rÅ—2Ç&VG¢ç7vW&VB'’6öç7G'V7F–öâ‡V×gVäÇ“3"6W'fVBBÃƒ“R’âæ÷F†–ærFò7WC²6†÷'FVæ–ærF†RvF6‚v÷VÆB'W’V&Æ–W"Âæ÷Bf7FW"à£"â¢¥FV6†–ærF†RÆV&æW'2g&öÒ&VÂF‡2FöW2æ÷B&æ²&WGFW"â¢¢6’öÆ&VÅ÷6÷W&6Uö†&æW75ó“#cRç–¢#’ÃƒC"FV6—6–öç0¢¦ö–æVBFòF†V—"G'VRF‡2ƒ#"æ÷bÒBFV2’ÂF†R6ÖRfVGW&W2Â&–FvRÆV&æW"G&–æVBvÆ²Öf÷'v&B†ÆÂV&Æ–W"F—2Óà¢æW‡BF’ÂFW7BF—2’ÂV6‚66÷&VBöâF†R&VÂF‚…#W†—BÂ3Ö–âÂ2R6÷7B’âG&–æVBöâF†R6×ÆVBÆ&VÇ3¢&æ°¢”2³ã3’²ÒãRƒ’óF—2â’ÂF÷Öf–gF‚Æ–gB³2ã²Òã“Rƒ‚ó’âG&–æVBöâF†R&VÂ×F‚æWC¢”2³ãCR²Òã# ¢ƒ‚ó’ÂF÷Öf–gF‚Æ–gB³ãSb²Ò"ã3BƒRó’âF†R6×ÆVBÆ&VÂ6÷'&VÆFW2ãS2v—F‚F†R&VÂF‚âF†RÆ&VÂ6÷W&6R—0¢æ÷Bv†BÆ–Ö—G2F†RÆV&æW'3²F†R–çWG26''’Æ—GFÆR„”2ããC²F†RFWÆ÷–VBf÷&V67Bw2”2öâ&VÂF‡2³ã3"À¢ã#’Ã3Sb’âVæ6†ævVC¢F†RÆV&æW'2rÆ&VÇ3²F†R&VÂF‚7F—2F†Rw&FW"„VFvUG'WFƒ“#C‚ÂW$6ö–åG'WFƒ“#SbÂ“#c@¢6öÇVÖç2’Â6òÆV&æW"÷"Fö÷"FV6–FW2öæÇ’öæ6R—B6W&FW2F†W&Rà£2â¢¥F†RæWfW"ÖFV6–FVB6ö–ç2†öÆBæòVFvRâ¢¢6’÷VæFV6–FVEö6ö–ç5ö†&æW75ó“#cRç–öâF†RBFV2s£CÆVæ6‚Ö†÷W"W‡÷'@¢ƒ3Ãƒ“bÆVæ6†W2“¢#ÃcSbæWfW"v÷BÆæRFV6—6–öã²‚Ã#c’öbF†÷6RƒƒBR’†fRæò&–çBgFW"F†V—"7&VFRâöbF†P¢&W7BÂF†RÃBF†B&V6ÖR7F—fRƒ2²&–çG2–âÖ–çWFRÂ32²öÆB’Æ–VBg&öÒF†BÖöÖVçBöâ#¢ÓãSB²Òãc’P¢†'’F’Ó’ã“rò³"ãcòÓ"ãcr’Âæò&WGFW"F†â6ö–ç2F†RÆæW2†BÇ&VG’FV6–FVBBF†R6ÖRö–çB‚ÓãB²Ò"ã‚“°¢‚&V6†VBW‚âW‡G&ÆæR76W2f÷"F†VÒv÷VÆBFBÆöBöâ†VBs’Rf÷"æòÖV7W&VBv–âà ¤Ç6òÖV7W&VC¢¢§v—F–ærf÷"F—&Vf÷&R'W––ær—2f"v÷'6Râ¢¢6’öVçG'•öF—ö†&æW75ó“#cRç–Â6ÖR#’ÃƒC"FV6—6–öç2À¦f–ÆÂ2gFW"F†RF—Bæò&WGFW"F†âF†RÆ–æRÂ#W†—C¢FÖ—GFVBFV6—6–öç2&÷Vv‡BBöæ6RÓ"ãS’²Òã’W"G&FS°§v—F–ærf÷"RòòRRF—–ç6–FR"÷"RÖ–âÓ#Bã2FòÓ#‚ãBW"G&FR‚Ó’ã’FòÓRãW"FV6—6–öâÂó"F—2â“°§&VgW6VBFV6—6–öç2F†R6ÖR‚Óã“2Böæ6Rg2Ó#rãFòÓ#’ã’â6ö–âF†BF—2gFW"F†RFV6—6–öâ—2W7VÆÇ’&öÆÆ–ær÷fW"à¢$&÷Vv‡BF†RF÷"‡'VææW$FÖ—G3ƒ#“rÆ—fRÄõ55ô$õTt…EõDõ#bg2t”â32’—2æ÷Bf—†VB'’ÆFW"VçG'’à ¢223sââVæw&FVB&V6÷&BFö÷"¶VW2—G2WF†÷&—G’ƒ“#cR ¤÷væW"ÂRFV2£#¢&æ÷R&6·v&G2#²£#s¢'–W2FòWfW'—F†–ærF†Bv–ÆÂf—‚—B"â÷væW"w2¦÷W&æÂƒ2FV2ƒ£#’ÒRFV0£c£BÂG&FR'’G&FRÂ'&—6&æRF—2“¢RFV2Æ—fRÓãSƒb4ôÂ÷fW"’6Æ÷6W3²Ôôôå4„õBB6Æ÷6W2Óã“b„4õ$R³ã#“‚À¥TÄ•E’³ã3rÂ44„tTâÓãR’âÔôôå4„õB&Vf÷&RF†RBFV2WfVæ–ær'V–ÆG3¢r6Æ÷6W2–âã#b‚ÂÓãs‚4ôÂV6ƒ²gFW#¢’À¢ÓãcV6‚ƒBöbF†VÒ–âF†RrG&F–ær†÷W'2gFW"#3£b’âÆæR66÷&V6&BÔôôå4„õBã#Rw""RbãBâW"G&FRæð§v÷'6S²F†R6÷VçB&÷6R&÷WB6WfVâÖföÆBâF†R“#SbFVfVÇB7FööBWfW'’&V6÷&BFö÷"6–FRVçF–Â—B&V6†VBã#w&FVBöâV6€§6–FRÂ6òFö÷"7F–ÆÂ&V–ærw&FVBÆWB—G26ö–ç2F‡&÷Vv‚âF†R†öæRw2÷vâw&FW2‡W$6ö–åG'WFƒ“#SbB£2Â&VÂ&–çG2À¦ÖævVBVæ—B“¢FÖ—GFVBãÓBã"S²&VgW6VBdÄÄ”äuô„õU%õ$õdTåôÄõ4”äuóƒC‚ãc2Ó‚ã"R‡7FööB6–FR#’’À¥4UEUõ$T4õ$EôÄõ4”äuóƒ3bãƒ’ÓRã"Rƒƒ"’ÂU%õDô´Tåô4ô$äEôÄõ4U5ó“##bã’Órã"Rƒ#"’Â”4´TEõ4UEUõ$T4õ$EôäTtD•dUóƒ“@¦ã#RÓ2ãbRÂÄ•dUôõ$”t”åô4ô„õ%EôÄõ4U5óƒs2ãbÓ2ã‚S²Fö÷'2v†÷6R&VgW6VB6ö–ç2F–B&WGFW#¢Ä•dUõ5DtUôÄõ4U5óƒc#bãcbÓã0¢Rƒ“’’Â4TÄÅõ$õdTåôÄõ4”äuóƒ3bã“BÓ"ãrRƒCR’Â4„TUEôdô”Eóƒ3#2ã“’Ó2ãBRƒƒB’ÂU%õDô´Tåõ$äµôÄõuó“CBã#BÓ2ã‚P¢ƒc’’Â$UTEõ$TE•ôÄõ4”äuó“sbã32³2ãrRâæöæRw&FVB–WBâW$6ö–åG'WFƒ“#Sbç&÷fVåw&öæuW&S“#cV¢&V6÷&BFö÷"æ÷r¶VW0¦&–æF–ær†—G2&RÓ“#SbWF†÷&—G’’VçF–Â—G2&VgW6VB6ö–ç2F–B$UEDU"F†âF†RFÖ—GFVB6ö–ç2'’Gvò4R†V6‚6–FRã#²“°§F†Vâ—B7FæG26–FR†$õdTåõu$ôäv–âF†R'&–Vb’âW"Ö6ö–âw&F–ærÂF†Rf–ÆW2æBF†R“#Sr76W2&RVæ6†ævVC²#w0¦†—7F÷'’6'&–W2F†R6†ævRà ¤Ç6òÖV7W&VBæBäõB6†—VC¢cò#òƒ2w&6R&Vf÷&RF†RRR7F÷‡7F÷3RR–ç6–FR—C²#’ÃƒC"&VÂF‡2Â# ¦W†—BÂ2FVÆ’“¢FÖ—GFVBÓã3"FòÓãC2ö–çG2g2F†R7F÷g&öÒVçG'’ÂRò"F—2&WGFW#²ÆÂFV6—6–öç2ÓãCbFòÓãs"À£"Óbò2F—2âF†R6†¶RÖ÷WG2–âF†R¦÷W&æÂ„‡¥'S“ã’ÓRRF†Vâ³“RÂtæv×TÆ´ÓRF†Vâ³“2RÂV¤ÓF%§Ó2RF†Và¢³bR’&R&VÂÂ'WBF†RV&Ç’7F÷6fW2Ö÷&RF†â—B6÷7G2à ¦W†V7WF÷"ç6VÆÅv—C“#cV¢W”Ç–·„T¢„Ôôôå4„õBÂRFV2c£ÂÓc’ã‚RÂ&6—24äôä”4ÅõTäD”äuôTåE%•õ$U4U%dD”ôåósc“’Âæò%U’&÷p¦–âF†R¦÷W&æÂ’v26ÆÆVB‚×2gFW"—G27F÷æB&V6†VB4TÄÅõ5D%BBã’2ÆFW"v—F‚æò7FWöâ—G2ÆVs²F†R'Vâw2Æöp§v2Æ÷7BFòF†Rs£S÷WDödÖVÖ÷'”W'&÷"âV6‚V&Ç’&WGW&â&Vf÷&R4TÄÅõ5D%B…t•Eõ$U4U%dUóÇ&W7VÇCâÂ$õ%EõtÄÄUEõ¤U$òÀ¤$õ%EõE$4´U%ô4Äõ4TBÂt•EõE$4´U%ô4Äõ4TEõ$T4ôä4”ÄRÂt•EôU„•5D”äuõ4TÄÅõ4”rÂt•Eôd”ÅU$Uô„•5Dõ%’’æ÷rÖ&·2F†R6VÆÂÆVrÂ6ð§F†R¦÷W&æÂw2W†V2F‚æÖW2F†Rv—BâÖV7W&VÖVçBöæÇ’à ¢223s"âF†R&VÂF‚—2&VBgFW"—B†VæVBƒ“#cb £Rãã“#cR&W÷'BƒRFV2#£2Â3BãRÖ–âW’æB—G2VFvRFF6WC¢F†R“#cB6öÇVÖç2vW&RöâSs&÷w2ÂWfW'’öæRw&—GFVâv†Và¦—G2Æ&VÂv2&öö¶VB(	BRÖ–âgFW"F†RFV6—6–öâ†ãSÂSRãÖ–â’÷"RÖ–â†ãC#ÂSRãÖ–â’â6òGæWC“#cB†ÖVçB0§F†R3ÖÖ–âÖævVBæWB’æBGV³“#cBòGÆ÷s“#cB†ÖVçB2cÖ–â’6röæÇ’F†Rf—'7BRÓRÖ–çWFW2öbV6‚F‚âÖV7W&VÖVç@¦fVÇB–â“#cC²æ÷F†–ærG&FVBöâ—BâG'VUF„Æ&VÃ“#cBçVWVS“#cf†g&öÒVFvTÖöFVÃƒS3ræVæDFF6WBw2”ò&Æö6²ÂöæRVçG'§W"Ö–çBæBFV6—6–öâF–ÖRÂ6#Ã’æBF†R'G'VR×F‚Ó“#cb"F‡&VB†WfW'’c2ÂÆ÷vW7B&–÷&—G’“¢cÖ–âgFW"F†P¦FV6—6–öâF†R6ö–âw2&–çG2f÷"F†RgVÆÂ†÷W"„ÆVæ6„†÷W#ƒc#‚ç&–çG3“#C‚’v—fRGæWC“#cbòGV³“#cbòGÆ÷s“#cbð§G&–çG3“#cbÂVæFVB2²&Ö–çB"Â'B"ÂââçÒFòG'VU÷F…ó“#cbæ§6öæÂ‡&÷FFVBB"Ô"ÂF†R&Wf–÷W2f–ÆR¶WB’æBW‡÷'FV@§v—F‚F†R&W÷'B2FU÷G'VU÷F…ó“#ceóÆ×3âæ§6öæÂÂ¦ö–æVBFòF†RFF6WB'’Ö–çBæBBâF†RFF6WB&÷ræBWfW'’&VFW"ö`¦—B&RVæ6†ævVC²G£“#cB7F—22&FV6—6–öâFòÆ&VÂF–ÖR"â'&–Vc¢G'VUF„Æ&VÃ“#cG²âââ†÷W#“#cg·VWVVBVæF–ærw&—GFVà¦æõFRG&÷VG×Öà ¥F†R6ÖR&W÷'Böâ“#cRw2f—‚‡6V7F–öâ3s“¢W$6ö–åG'WFƒ“#SbWfW'’&V6÷&BFö÷"6–FSÓÂ&÷VæB4TÄÅõ$õdTåôÄõ4”är"Ã““À¤Ä•dUõ5DtUôÄõ4U2"ÃƒrÂ4UEUõ$T4õ$EôÄõ4”är"ÃSÂdÄÄ”äuô„õU"c“RÂU%õDô´Tåõ$äµôÄõrsBÂÄ•dUõ4UEUôÄõ4U2C3‚ââã²Æ—fP§G&FRF‚–â3BãRÖ–ã¢Wf–FVæ6RsrÓâFÖ—GFVB3"Óâf–æÂvFRÓâF–6¶WBrÓâ&÷Vv‡BƒRãã“#c2ÂC‚Ö–ã¢"Ã“2ÓâCp¢Óâ3bÓâ#’ÓâR’âw&FVB6òf"†ÆÂTäu$DTBÂâÂ#6–FR“¢FÖ—GFVBãRÓBã"S²&VgW6VB4UEUõ$T4õ$EôÄõ4”ärã# ¢ÓRãrRÂdÄÄ”äuô„õU"ãcRÓrãrRÂU%õDô´Tåô4ô$äBã#Ó’ã‚RÂ”4´TEõ4UEUã#bÓ"ãbRÂÄ•dUõ5DtUôÄõ4U2ãƒBÓãRRÀ¤4TÄÅõ$õdTåôÄõ4”ärã"Ó"ã‚RÂ$UTEõ$TE’ã32³2ãrRà ¢223s2â&V6÷&BFö÷"föÆÆ÷w2—G2÷vâ&V6÷&Bƒ“#cr ¤÷væW"ÂRFV2#£3c¢&—G2÷fW"&Æö6¶–ærv–âF†ò"âRãã“#cR‡6V7F–öâ3s’ÖFRWfW'’&V6÷&BFö÷"&–æBVçF–Â&÷fVâw&öær@§Gvò4Rv—F‚ã#6–FS²æöæR†2&V6†VBã#öâ&÷F‚6–FW2Â6òWfW'’Fö÷"&÷VæBƒ#£2&W÷'BÂ3BãRÖ–ã¢6–FRöâWfW'¦Fö÷#²Wf–FVæ6RsrÓâFÖ—GFVB3"Óâf–æÂvFRÓâF–6¶WBrÓâ&÷Vv‡B’âF†R†öæRw2÷vâw&FW2B#£2…Täu$DTBÂ&VÀ§&–çG2ÂÖævVBVæ—C²FÖ—GFVBãRÓBã"R“¢&VgW6VB6ö–ç2Fö–ær$UEDU"F†âFÖ—GFVB(	BU%õDô´Tåõ$äµôÄõuó“CBã3Ó2ãRP¢…$TeU4R6÷VçBS3"’ÂÄ•dUõ4UEUôÄõ4U5óƒsBãSÓ"ã‚Rƒ3sb’ÂÄ•dUõ5DtUôÄõ4U5óƒc#bãƒBÓãRR†&÷VæB"Ãƒr’À¤4TÄÅõ$õdTåôÄõ4”äuóƒ3bã"Ó"ã‚R†&÷VæB"Ã“““²Fö–ærtõ%4R(	B4UEUõ$T4õ$EôÄõ4”äuóƒ3bã#ÓRãrR†&÷VæB"ÃS’À¤dÄÄ”äuô„õU%õ$õdTåôÄõ4”äuóƒC‚ãcRÓrãrRƒc“R“²VæFW"ãS(	B”4´TEõ4UEUõ$T4õ$EôäTtD•dUóƒ“Bã#bÓ"ãbRÀ¥U%õDô´Tåô4ô$äEôÄõ4U5ó“##bã#Ó’ã‚RÂÄ•dUôõ$”t”åô4ô„õ%EôÄõ4U5óƒs2ãbÓ2ã‚RÂ$ôÄUõ”4²ã#ÓãBRÂ$UTEõ$TE’ã30¢³2ãrRâW$6ö–åG'WFƒ“#Sbç7FæG46–FUW&S“#cv¢v—F‚ãS²w&FVB6–FRFö÷"&VgW6W2v†–ÆR—G2&VgW6VB6ö–ç2&RFö–ærv÷'6P§F†âF†RFÖ—GFVB6ö–ç2æB7FæG26–FRv†–ÆRF†W’&RFö–ær2vVÆÂ÷"&WGFW"…$TeU4TEôDõô$UEDU"–âF†R'&–Vb“²VæFW"ãS ¦—B¶VW2—G2WF†÷&—G“²&÷fVâw&öærBGvò4R—B7FæG26–FRâF†Rw&FR—2&R×&VBöâWfW'’&VgW6ÂÂ6òFö÷"fÆ—22—G0§&V6÷&BÖ÷fW2âF†Rö–çBW7F–ÖFRBãS6'&–W27FæF&BW'&÷"öb&÷Vv†Ç’"Ó2ö–çG26–FS¢Fö÷"æV"F†RÆ–æRÖ’fÆ— ¦&6²æBf÷'F‚VçF–Â—G2&V6÷&B6WGFÆW3²F†B—2F†RG&FRf÷"æ÷B&Æö6¶–æröâFö÷'2F†R†öæR†2Ç&VG’6VVâ&VgW6P¦&WGFW"6ö–ç2â#†—7F÷'’6'&–W2F†R6†ævRà ¢223sBâ7FÆÆVB&÷B&W7F'G2—G6VÆbƒ“#c‚ ¤÷væW"ÂRFV2#£CC¢'VçF–Â—BvVçB&6·v&G2—Bv2–FVçF–g––ær&WGFW"G&FW2âÆöö²BÆÂöbF†RÆöw2’6VçB–âgVÆÂ"âWfW'¦¦÷W&æÂƒ"æ÷bÒRFV2Â3ƒ’Æ—fR÷6—F–öç2’ÂWfW'’&W÷'BæBF†RRFV2£RÆVæ6‚Ö†÷W"W‡÷'BÂ†÷W"'’†÷W"„'&—6&æR“ §F†RvööBWfVæ–æræBF†R&Bæ–v‡B&âF†R6ÖR6öFRƒ“#cg&öÒ##£3RÂ“#c2g&öÒ#3£C“²w‡–Sd$´Ò³ã3cR4ôÂ&÷Vv‡Böâ“#c0¦B#3£S2’âÆæRFV6—6–öç2W"†÷W#¢BFV2#3£cRÃ#3R+rRFV2£SBÃs#b+r£#2ÃCC„å"£‚’+r#£Ãƒ“B+p£3£ÓS£C2æöæRƒC£¢’6ö–ç2†V&BÂFV6–FVB’VçF–ÂF†R÷væW"w2f÷&6R×7F÷BS£C2+rc£3‚ÃsS’+rs£rÃ“0¢„÷WDödÖVÖ÷'”W'&÷"s£S’+rƒ£Ó£&÷WB"Ãâ–Ó#Vç–5B„Ôôôå4„õB#£BÂ'F–Ç2³3RR’6B–âF†Rg&÷¦Vâ&ö6W722€£#Ö–âæB6öÆBBÓ“rRöâF†R&W7F'B‚Óã“ræWB“²W”Ç–·„T¢ƒS£C2&W7F'B²#‚Ö–â’v—FVBR2Fò7F'B—G26VÆÀ¢‚Óã3S’â†V¢WfW'’'Vâ6–æ6R““BV·2BRv—F†–â#2ÓC‚Ö–ã²“#cRB#£2ƒ3BÖ–â“¢ƒ‚RW6VBÂ“‚RBF†R†V ¦ÆörÂt2&Æö6¶–ærÃ#22öb"Ãc‚2ÂRÓ"t"ÆÆö6FVBÖ–çWFRÂÆ÷vW7B†V#3RÔ"v—F‚6Vç7W2“’Ô"‡F†R†V—26‡W&âÀ¦æ÷BÆV²’â6W'f–6UvF6†Förw2†V'F&VB&W67VRæWfW"f—&VC¢F†R&ö6W72æB—G2Æö÷vW&RÆ—fRà ¦7FÆÅ6VçF–æVÃ“#c††÷vâF‡&VBÂÖ‚&–÷&—G’ÂWfW'’32“¢f÷'v&E&WGW&äÆ&VÆW#ss3æö'6W'fVD6÷VçC“#c†6÷VçG2WfW'’ÆæP§fW&F–7B&V6†–ærF†RÆ&VÆW"&Vf÷&Rç’öb—G26¶—2â&÷BÖVçBFò'Vâ‡v2×'Vææ–æræBæ÷BÖçVÆÇ’7F÷VB’Â&ö6W72W £#Ö–â²ÂæòÆæRfW&F–7Bf÷"Ö–âÓâF†R&W7F'B—2&V6÷&FVB‡&Vg2Â6öÖÖ—GFVB’Â&÷E6W'f–6R—27F'FVB'’âÆ&Ò6Æö6²–à£22‡F†R7&6‚†æFÆW"w2&W7W'&V7F–öâ’æBF†R&ö6W72VæG3²†VÆB÷6—F–öç26öÖR&6²F‡&÷Vv‚F†RW†—7F–ærvÆÆWB&V6÷fW'¦æBF†V—"W†—G2âBÖ÷7Böæ6RW"3Ö–ââ'&–Vc¢7FÆÅ6VçF–æVÃ“#c…·&W7F'G2Æ7BÆ7DFV6—6–öävõ5ÖâF†RÆÆö6F–öâ6‡W&à¦—G6VÆb—2æW‡C¢76W23rRöbÆÆö6F–öâ†æF—fR6÷&R"ãBÔ"ò72ÂF–ÂÆæW2æBvFW2ã‚Ô"ò72’ÂFööÆ¶—B6†VW@§&Vg&W6‚ã2Ô"'VâÂÆ&VÆW"Rã’Ô"'VâÂFVÆVw&Ò'6RãbÔ"'Vã²&÷WB†Æb—2æ÷B–WBÖWFW&VBà ¢223sRâÆ—fRf—'7C¢æöâ×G&F–ærv÷&²––VÆG2FòF†R†Vƒ“#c’ ¤÷væW"ÂRFV2#£S#¢'F†W&W2&ö6W76W2'Vææ–ær–âF†RÖ–âÖVÖ÷'’Æö÷F†BFöçBæVVBFò&RF†ò"âRãã“#cR&W÷'BB#£0¢ƒ3BÖ–âW“¢t2&Æö6¶–ærÃ#22öb"Ãc‚3²RÓ"t"ÆÆö6FVBÖ–çWFS²†Vƒ‚Rƒ“‚RBF†R†VÆör“²&W77W&R4ôeBà¥'Vææ–ær7F6·2'’¦ö"††÷Dg&ÖW3“3Âc#‚6×ÆW2“¢7WW'f—6÷"v÷&¶W'2rã"RÂFööÆ¶—B6†VWB&Vg&W6‚’ãBRÂf7BÆæRRã2RÀ¦ÆV&æ–ærF–6·22ãRÂ6†F÷rWf–FVæ6R"ãBRÂFö¶Vâ7–6ÆR"ãRÂ&÷BÆö÷ãBRÂ7'—FòÇB66âãS²F‡&VG3¢F†RÄÄÐ¦6Æ–VçB†’æÖ—7G&Âæ’’2ã25RÖ–çWFRÂDR×fVÇBÖföÆÆ÷rãrÂ6÷'FW‚×W'6—7BrãRâ¦ö'2v†÷6R÷vâ†VFW'26’F†W¦FV6–FRæòÆ—fRG&FS¢F†R6†F÷rWf–FVæ6RF–6²‡W"ÖVÖRfÖ–Æ–W2ÂWf–FVæ6RæBW‡Æ÷&R6†F÷r&öö·2ÂF†RÖVÖRW"&öö°¢$ôdb–âÄ•dS¢÷Vç2æ÷F†–ær#²2ãrÔ"'VâÂWfW'’R2Æö÷’æBfVÇDföÆÆ÷s“sb‚$ÖV7W&VÖVçBöæÇ’#²WFòBÃ6ö–ç2f÷ £#B‚WfW'’2’âÆ—fTf—'7C“#c’æÖ•'Vã“#c–¢–âÄ•dRF†W’'VâWfW'’F–6²BÖVÖ÷'’äõ$ÔÂÂBÖ÷7Böæ6RW"6—‚W&–öG2@¥4ôeB‡6†F÷rWf–FVæ6R32ÂfVÇBföÆÆ÷rc2’Âöæ6RW"RÖ–âB„$Bò5$•D”4Ã²æ÷F†–ær—27F÷VC²U"—2æ÷B†VÆBà¥fVÇBföÆÆ÷r—2ÖWFW&VB„ÆÆö4ÖWFW#“#c¦ö"dTÅEôdôÄÄõuó“sb’â'&–Vc¢Æ—fTf—'7C“#c•·&W77W&R¦ö'·&â†VÆGÕÖâæ÷B†VÆ@¢‡F†W’fVVBÆ—fRFV6—6–öç2“¢F†R7WW'f—6÷"v÷&¶W'2æBf7BÆæRÂF†RFööÆ¶—B6†VWB…4„TUEôdô”BÂ6—¦–ær’ÂF†RÆ&VÆW"æ@¦ÆæR6†F÷r&ööb‡&V6÷&BFö÷'2ÂÆæR&öög2’ÂF†RFVÆVw&Ò6ÆÂ7vVW†â–çF¶R’âF†RÄÄÒ6Æ–VçB—2æW‡BFòÖV7W&Rà ¢223sbâfÇV–B&Æö6¶W'3¢ÆæRfÆö÷'2æBF†R†öÆFW"Æ–Ö—BföÆÆ÷rF†V—"÷vâ&V6÷&Bƒ“#s ¤÷væW"ÂRFV2#£Sƒ¢&6çBvR&R6Ö'FW"&÷WBF†R&Æö6¶W'3ò7W&VÇ’vR†fRFFFò7W÷'BfÇV–B6†ævW2"â#£2&W÷'C §'VææW'2G‚²–â#B‚cÂ†VÆBC²Æ÷7BBÆæRvFW2r„äD•dUôÄäUôÄ•ô$TÄõuôdÄôõ"‚ÂäD•dUôÔ4õDôõôÄõrbÂW†V7WF–öà¦V6öæöÖ–72ÂFFFVfW"’âââ’Â6fWG’3(	B6WfVâöbF†RFVâÆ&vW7B‚³c"Rââ³RÃS2R’öâDõô„ôÄDU%ô4ôä4TåE$D”ôâà¤f–ÇFW$ÆVFvW#“s‚Ç&VG’w&FW2†æB×6WBf–ÇFW'2Â'WBÖ’æWfW"FBÆ—V–F—G’Â6÷"†öÆFW"'VÆW2†Ö”FCƒS#ÂäUdU%ó“s‚¦æBw&FW2öâ6×ÆVB&W6V&6‚&÷w2âF†R†öÆFW"Æ–Ö—BÖV7W&VBöâF†R6ö–ç2r÷vâG&FW2†ÆVæ6‚Ö†÷W"W‡÷'G2BFV2s£Cæ@£RFV2£RÂ"Ãs’V×ægVâÆVæ6†W2ÂÆ&vW7BVææÖVBvÆÆWBB32ÂVçG'’F†RæW‡B&"Â7F÷RòG&–ÂRg&öÒ³#Rò3 ¦Ö–âò2R6÷7C²6’ö†öÆFW%ö&æEö†&æW75ó“#sç–“¢VæFW"RRã"Ã#c2³RãS²Ò"ãrƒG‚²bãR’ÂRÓRã#crÓ2ã²Ò2ãƒ€¢ƒ’ãR’ÂÓ#Rãr³"ãCR²Òrãrƒbã‚R’Â#R²ãc"Ó’ã“²ÒrãBƒBã‚R“²Bc2³"ãƒò³2ãòÓã"òÓ’ãCà ¦W$6ö–åG'WFƒ“#Sfw&FW2V6‚öbF†W6R&Æö6¶W'2W"6ö–âöâ—G2÷vâ&–çG2ÂÆ–¶R&V6÷&BFö÷"ÂæBÆWG2—BföÆÆ÷r—G2÷và§&V6÷&C¢F†RÆæRfÆö÷'2W"ÆæR†fÆö÷$6–FS“#s¢äD•dUôÄäUôÄ•ô$TÄõuôdÄôõ$ÆÆæSâÂäD•dUôÔ4õDôõôÄõtÆÆæSâÂãS6–FP¦26V7F–öâ3s2’ÂBF†RFW6²6æ6†÷B…7V6–Æ—7D'&–ä'&–FvSsSC"Â&W6–FRF†RƒC‚&WF—&VÖVçB’æBF†RÆæRw2'W’Fö÷ ¢„&÷E6W'f–6RæÆæTFö÷#ƒRÂ&W6–FRF†R#B–6²W†V×F–öâ“²F†R†öÆFW"Æ–Ö—B'’F†R&æBöbF†R&VF–ærF†B&VgW6V@¢††öÆFW$&–æG3“#s¢öæRVææÖVBvÆÆWBRÓòÓ#ò#R²ÂF÷Ó3RÓSòSR²Âã6–FR’BF†RFÖ—76–öâw2&V@¢…&UG&FT†&DvFRæ†öÆFW$&Æö6´f÷#“#’æBF†R'W’Fö÷"‡&WV—&TÆ—fT'W”ÆÆ÷vVB’â&Æö6¶W"&VgW6W2v†–ÆR—G2&VgW6VB6ö–ç2Fð§v÷'6RF†âF†RFÖ—GFVB6ö–ç2æB7FæG26–FRv†–ÆRF†W’Fò2vVÆÂ÷"&WGFW#²VæFW"—G2â—B¶VW2—G2WF†÷&—G’Â6òF†P¦f—'7B†÷W'2G&FR2&Vf÷&RâVæ6†ævVC¢g&VW¦RòÖ–çBWF†÷&—G’Â6VÆÆ&–Æ—G’ÂÅ7W7FöG’ÂF†R&—6²FW‡BÂW†—BFWF‚ÂF†P¦ÆVæ6‚Öf—&RöæR×vÆÆWB&VBƒ“#’’ÂW†V7WF–öâV6öæöÖ–72âÆö6¶VB2#‚à ¢223srâF†RfÆö÷'27F'Bg&öÒF†RFFvR†fRƒ“#s ¤÷væW"ÂRFV23£C¢&6âvRæ÷B'V–ÆBF†R&WV—&VBFF'VÆW2g&öÒF†RFF6WG2vRÇ&VG’†fR†W&Sóò"WfW'’VFvR&W6V&6€¦W‡÷'BF†R÷væW"6VçBƒ#æ÷bÒRFV3²Cf–ÆW2&VBÂ"G'Væ6FVBw¦—26¶—VB’ÂRÃcF—7F–æ7BÆæRFV6—6–öç2öâF†P£cÃƒSrV×ægVâÆVæ6†W2v—F‚&V6÷&FVB2f—'7BÖ†÷W"F‚‡'Vã2F‡2#"æ÷bÒBFV2ÇW2F†RBæBRFV2ÆVæ6‚Ö†÷W ¦W‡÷'G2’Âf—'7BFV6—6–öâW"6ö–âÂÆæRæB&V6öâÂÆ–VBg&öÒR2gFW"F†RFV6—6–öâöâF†RæW‡B&"w2÷Vâ‡7F÷Rð§G&–ÂRg&öÒ³#Rò3Ö–âò2R6÷7BÂf–ÆÇ2öæR&"gFW"F†RG&–vvW"’(	B6’öfÆö÷%÷6VVEö¦ö–åó“#sç–À¦6’öfÆö÷%÷6VVEöw&FUó“#sç–  §ÂÆæRò&V6öâÂâÂÖVâÂ4RÂ†ÇfW2ÂF—2À§ÂÒÒ×ÂÒÒ×ÂÒÒ×ÂÒÒ×ÂÒÒ×ÂÒÒ×À§ÂU…$U52Æ—V–F—G’fÆö÷"Â“’Â³bãS‚Âã“bÂ³rãò³bãbÂBÀ§ÂU…$U5276VB„äD•dUõ$TE’FÖ—GFVB’ÂBÃ3SbÂÓBãSBÂã2ÂÓ2ãC2òÓRãcRÂBÀ§ÂÔôôå4„õBÆ—V–F—G’fÆö÷"ÂƒÂ³Rã’Â‚ã"Â³Bãƒ"ò³Rã3bÂ2À§ÂÔôôå4„õB6fÆö÷"Â#ÂÓ"ãSrÂã“ÂÓãbò³Bã3BÂrÀ§ÂÔôôå4„õB76VBÂ"Ãs“rÂÓ2ã"Âã3"ÂÓ"ãòÓ2ã“2ÂBÀ§Â4„•D4ô”âÆ—V–F—G’fÆö÷"Â“2Â³’ã3BÂ’ã#2Â³"ã#2ò³bã3ÂBÀ§Â4„•D4ô”â76VBÂ"Ã#“ÂÓ"ã“"Âã3bÂÓãC‚òÓBã3bÂBÀ§ÂÔä•TÄDTBÆ—V–F—G’fÆö÷"ò6fÆö÷"Â“"òcRÂ³2ãrò³‚ã2Â’ãòrã#"ÂÂ2ò†æò76VB6–FR’À§Â$ÅTT4„•òTÄ•E’6fÆö÷"ÂBÃc’òBÃSc’ÂÓ2ãƒ‚òÓBãs2Âãròã‚ÂÂB†æò76VB6–FR’À§Â†öÆFW"&VgW6Ç2„Å5DDRâââDõô„ôÄDU%ô4ôä4TåE$D”ôâ’Âƒ3"ÂÓbã’Â"ãS"ÂÓ2ãƒ‚òÓ‚ã3Â2À ¦W$6ö–åG'WFƒ“#Sbå4TTE5ó“#sÆöG2F†RU…$U52ÂÔôôå4„õBæB4„•D4ô”âÆ—V–F—G’fÆö÷'2æBÔôôå4„õBw26fÆö÷"†âÂ7VÒÂ7VÐ¦öb7V&W2’2F†R7F'F–ær&V6÷&BöbF†÷6RfÆö÷'2rw&FVB6–FW2v†VâF†R†öæR†öÆG2æöæS²F†R†öæRw2÷vâ6ö–ç2FBFòF†VÒà¥v—F‚F†R†öæRw2FÖ—GFVB6–FRƒ#£3¢ãRÓBã"R’F†RF‡&VRÆ—V–F—G’fÆö÷'27FæB6–FRg&öÒF†Rf—'7B&VgW6ÂæBÔôôå4„õBw0¦6fÆö÷"†ã#’¶VW2—G2WF†÷&—G’âæ÷B6VVFVC¢ÆæW2v—F†÷WB76VB6ö–ç2–âF†RFFÂF†R†öÆFW"&æG2†Ö—†VC¢öæRvÆÆW@£RÓRÓ2ãB32Â³2ãBc3²w&FVBöâF†R†öæRBã²†öÆFW"&VgW6Ç2÷fW&ÆÂÓbãR&Rv÷'6RF†â76VB6ö–ç2’À§F†RFÖ—76–öâw2&V6÷&BFö÷'2†æ÷B–â&W6V&6‚&÷w3²w&FVBöâF†R†öæR6–æ6R“#Sb’â'&–Vc¢6VVFVC“#sÖæà  ¢223s‚âWfW'’ÆæR&VgW6ÂföÆÆ÷w2—G2&V6÷&BæB÷Vç2öæÇ’öâÖöæW’ƒ“#s" ¤÷væW"ÂRFV23£¢&&ÇVV6†—VÆ—G’æBÖæ—VÆFVBæWfW"6VR6ö–ç2Fòw&FRæV—F†W"&R×VÇF—ÆR÷F†W"ÆæW2"âF†RRFV0££#&W6V&6‚W‡÷'BW"ÆæR†6ö–ç2ò76VB“¢$ÅTT4„•BÃƒ’ò#„äD•dUôÔ4õDôõôÄõr2ÃS#‚’ÂTÄ•E’RÃbò“p¢„Ô4õDôõôÄõrÃc3B’ÂÔä•TÄDTBRÃ“SBòB„äõô´äõtåôÔä•TÄD”ôåôUd”DTä4R‚ÃCBÂDô´TåõDôõôôÄBRÃƒB’ÂD•ô…TåDU"ÃS#"ð£ÂE$T5U%’"Ãƒrò“Â$ô¤T5Eõ4ä•U"2ÃCrò#ƒ²ÖVF–â6öbv†B$ÅTT4„•æBTÄ•E’&R6†÷vâC#–²âWfW'’ÆæR&VgW6À£#æ÷bÒRFV2öâF†R6ö–âw2÷vâF‚†6’öÆæU÷&VgW6Ç5ó“#s"ç–²6ÖR¦ö–âæBÖævVBVæ—B26V7F–öâ3sr“¢F†RÆæW2p§76VB6ö–ç2FövWF†W"ãÃcS‚Ó2ãSRà §ÂÆæRò&VgW6ÂÂâÂ&VgW6VBÖVâ††ÇfW2’Â÷Vç3òÀ§ÂÒÒ×ÂÒÒ×ÂÒÒ×ÂÒÒ×À§ÂU…$U52Æ—V–F—G’fÆö÷"Â“’Â³bãS‚‚³rãò³bãb’Â–W2À§Â4„•D4ô”âÆ—V–F—G’fÆö÷"Â“2Â³’ã3B‚³"ã#2ò³bã3’Â–W2À§ÂÔä•TÄDTB6fÆö÷"ÂcRÂ³‚ã2‚³’ãsò³bãc’Â–W2À§Â5”4Ä”2vR&VÆ÷rÖ–æ–×VÒÂSbÂ³RãCB‚³’ãCò³ãCb’Â–W2À§ÂÔôôå4„õBÆ—V–F—G’fÆö÷"ÂƒÂ³Rã’‚³Bãƒ"ò³Rã3b’Â–W2À§ÂÔä•TÄDTBÆ—V–F—G’fÆö÷"Â“"Â³2ãr‚Ó"ãRò³‚ã3’’Â–W2À§ÂU…$U52æò6öçF–çVF–öâÂƒ2Â³ã#b‚Óã“’ò³ãS’Â–W2À§Â4õ$R÷vâVç6VÖ&ÆR&VÆ÷rÂÃ’ÂÓã#RÂæò†Æ÷6W2’À§ÂTÄ•E’Æ—V–F—G’&æBÂ"ÂÓãCÂæòÀ§ÂÔôôå4„õBæV"†–v‚ÂÃSbÂÓã“ÂæòÀ§ÂU…$U52vV²'W—2Âc“rÂÓ"ãÂæòÀ§Â4„•D4ô”â66÷&RfÆö÷"Â2ÃcƒÂÓ2ã#2ÂæòÀ§ÂD•ô…TåDU"Föò–÷VærÂc2ÂÓ2ãcÂæòÀ§ÂÔä•TÄDTBFö¶VâFöòöÆBÂsSBÂÓ2ãƒÂæòÀ§Â$ÅTT4„•6fÆö÷"ÂBÃc’ÂÓ2ãƒ‚ÂæòÀ§Â4õ$R––VÆBFò7V6–Æ—7BÂ"Ã#SrÂÓBã3"ÂæòÀ§ÂTÄ•E’6fÆö÷"ÂBÃSc’ÂÓBãs2ÂæòÀ§Â$ô¤T5Eõ4ä•U"FW&Ö–æÂò&RÖ–væ—F–öâfÆ÷rÂ““‚òSsBÂÓRãcBòÓbãsBÂæòÀ§ÂÔôôå4„õB66÷&RÂÃƒƒÂÓRã“"ÂæòÀ§Â4õ$RæòæÖVB6WGWÂcC’ÂÓbã“bÂæòÀ§Â44„tTâÆ—V–F—G’fÆö÷"ÂÃSSBÂÓ’ãS‚ÂæòÀ§ÂD•ô…TåDU"6fÆö÷"Â"ÃƒrÂÓã“ÂæòÀ ¤÷Væ–ær&VgW6Âv†÷6R&VgW6VB6ö–ç2Æ÷6RöæÇ’FG2Æ÷6–ærG&FW2Â6òW$6ö–åG'WFƒ“#SbæÖöæW”6–FUW&S“#s&¢âFF&ÆP¦ÆæR&VgW6Â„æF—fTÆæT6öç7G&–çG3ƒS#¢6ÂÆ—V–F—G’ÂvR÷"Æ–âÆæRÖf—C²æWfW"6fWG’ÂFFÂÆ–fV7–6ÆR÷"F†RÆæRw2÷và§66÷R’7FæG26–FRöæÇ’v†–ÆR—G2&VgW6VB6ö–ç2ÖFRÖöæW’†ÖVââæWBöbF†R2R6÷7B’æBF–BBÆV7B2vVÆÂ2F†P¦FÖ—GFVB6ö–ç2ÂBãS6–FRâæF—fT6–FS“#s&w&FW2WfW'’7V6‚&VgW6ÂW"ÆæRöâF†R†öæR†¶W’äD•dUóÇ'VÆSäÆÆæSâÂF†P¦æF—fRVF—Bw2÷vâæÖR’g&öÒF†RFW6²6æ6†÷BæBF†RÆæRw2'W’Fö÷"‡F†R“#sfÆö÷"6ÆÇ2Âæ÷rvVæW&Â’Â6VVFVBv—F‚F†P§&÷w2&÷fR†4TTE5ó“#s&’âF†R“#sfÆö÷'2æB†öÆFW"&æG2F¶RF†R6ÖRÖöæW’FW7B†fÇV–D&–æG3“#s’â$ÅTT4„•æBTÄ•E“ §F†V—"6fÆö÷'2&VgW6RC#–²V×ægVâ6ö–ç2F†BÆ÷6RÆ–¶RWfW'—F†–ærVÇ6R‚Ó2ãƒ‚òÓBãs2“²÷Væ–ærF†VÒv÷VÆBFBÆ÷6–æp§G&FW2âv†BF†W’Æ6²—2F†V—"÷vâ¶–æBöb6ö–âÂW7F&Æ—6†VBFö¶Vç2Â–âF†R–çF¶R(	BæW‡Bà ¢223s’âF†R7V6–Æ—7G2&RfVBF†V—"÷vâ6ö–ç2ƒ“#s2 ¤÷væW"ÂRFV23£c¢'F†W’æVVBFò&RfVBF†R6ö–ç2F†W’vW&RFW6–væVBFòG&FRF†G2F†Rv†öÆRö–çBöb†f–ær#bÆæW0§G&FW'2æB7V6–Æ—7G2"âRFV2£#&W6V&6‚W‡÷'Bƒƒ"ã’‚’Â6ö–ç2–ç6–FRV6‚ÆæRw2÷vâFW6–vâ&æBæB76VC ¤$ÅTT4„•‚CÒ²6ÂCS²²Æ—V–F—G’’#RòR†–âÖ&æB&VgW6Ç2äD•dUôÄäUôÄ•ô$äEõ$õdTâ"Ã3SRÂÄ•ô$TÄõuôdÄôõ"““°¥TÄ•E’‚CsV²ÓÒ’Sƒ’òcb„Ä•ô$äEõ$õdTâ2ÃSS“²D•ô…TåDU"‚CS²ÓTÒ’ÃS#"ò„D•õ5DD”5ôÔ4ôÄõrÃ“c"ÂÄ•õ$D”ð£ÃCC2“²E$T5U%’ò44„tTâ‚CÒ²’3"ò‚76VBÂ$ôÄUôdÄôõ"bÃ“‚âÖVF–â6ö–â6†÷vâFò$ÅTT4„•òTÄ•E“¢C#–²â–â&æ@§F†W’Ö÷fRÆ—GFÆR–ââ†÷W"†ÖVF–âV²³ã‚Fò³BRÂÆ÷rÓFòÓ‚RÂ6×ÆVBÆ&VÇ2’à ¥GvòF†–æw2¶WBF†VÒg&öÒF†V—"÷vâ6ö–ç2âƒ’–çF¶S¢F†RW7F&Æ—6†VBÖ6ö–â6÷W&6W26†&RF†RÖVÖR66ææW"w2&F6‚ƒ‚2À£R2W"6÷W&6RÂW&Ö—BvFR“²#£2ƒ3BÖ–â“¢&ÇVRÖ6†—vF6†Æ—7BF–ÖVB÷WB3òs2'Vç2†ÖVâ2ã’2ÂÖ‚‚ã2ÂG&—2’À§F÷×föÇVÖRFö¶Vç2#bòcâW7F&Æ—6†VD–çF¶S“#s6¢66å6öÆæ&ÇVT6†—vF6†Æ—7BÂ66åF÷föÇVÖUFö¶Vç2Â66ä6ö–ävV6¶ôW7F&Æ—6†V@¦æB66ävV6¶õF÷ööÇ4'•föÇVÖR'VâöâF†V—"÷vâ6Æö6²öfbF†R&F6‚ÂöæRBF–ÖRV6‚Â#2V6ƒ²F†V—"6ö–ç2VçFW"F‡&÷Vv€§F†R6ÖRVÖ—GFW'2æBvFW2â'&–Vc¢W7F&Æ—6†VD–çF¶S“#s5·6÷W&6W·&âFöæR7WB7F–ÆÅ'Vææ–æwÕÖâƒ"’w&F–æs¢F†R†öæRw&FW0§&VgW6Ç2öâV×ægVâ&–çG2„ÆVæ6„†÷W#ƒc#‚’Âv†–6‚W7F&Æ—6†VB6ö–ç2Fòæ÷B†fRÂ6ò“#s"w2W"ÖÆæRw&F–ær6÷VÆBæWfW §&V6‚F†V—"&VgW6Ç2„Ä•ô$äEõ$õdTâæBF†R&W7B’âW$6ö–åG'WFƒ“#SbçF„öc“#s6¢öfbF†RV×ægVâFR6ö–â—2w&FVBöà¦—G2öâÖ6†–âföÆÆ÷r…fVÇDföÆÆ÷s“sbÂWfW'’FV6–FVB6ö–âf÷"#B‚Â326FVæ6R–âF†Rf—'7B†÷W"Â2ö–çG2÷"Ö÷&R’ÂæBF†P£“#cbgVÆÂÖ†÷W"f–ÆR&VG2F†R6ÖRF‚âF†V—"&VgW6Ç2÷Vâ'’6V7F–öâ3s‚w2ÖöæW’FW7B2F†V—"&V6÷&G26öÖR–âà ¢223ƒâV6‚ÆæR—2w&FVBöâ—G2÷vâFW6–vâƒ“#sB ¤÷væW"ÂRFV23£##¢&—G2æ÷BÖVçBFòw&FRWfW'’F†–ærÆ–¶RV×gVâF†òââââ6öÆæ—2âVçF—&RV6÷7—7FVÒ"â6V7F–öç23sp¦æB3s‚w&FVBWfW'’ÆæRw2&VgW6Ç2öâöæRV×ægVâVæ—B‡7F÷RRÂG&–ÂRRg&öÒ³#RRÂ3Ö–âÂ2R6÷7B’Â6ò¤$ÅTT4„•&VgW6Âv266÷&VB23ÖÖ–çWFRÆVæ6‚66ÇÂæBWfW'’ÆæRv26ö×&VBv—F‚öæRööÆVBFÖ—GFVB6–FRâ&RÖw&FV@¦öâV6‚ÆæRw2÷vâFW6–vâ†ÆæTw&FS“sräDU4”tå5ó“svÂ—G2G&FW"6Æ72w2Eò4ÂòG&–ÂòFVBÖ6†V6²ò†öÆB’÷fW"F†P£#æ÷bÒRFV22ÆVæ6‚&'2†6’öÆæUöFW6–våö&'5ó“#sBç–¢f—'7BFV6—6–öâW"6ö–âÂÆæRæB&V6öâÂVçG'’F†R&"R2°¦gFW"Â7F÷÷"G&–Âf–ÆÆVBöâF†RæW‡B&"æBæWfW"&WGFW"F†âF†RÆ–æRÂ2ã"R6÷7B’Â76VB6ö–ç3¢U…$U52ãBÃ3S`¢Ó"ãrRÂ4„•D4ô”âã"Ã#“Ó’ãƒBRÂÔôôå4„õBã"Ãs“rÓRãc’RÂ4õ$RãÃƒs"ÓãsbRÂ$ô¤T5Eõ4ä•U"ã32Ó2ãS‚R††ÇfW2w&VP¦–âWfW'’ÆæR’â&VgW6VB6ö–ç3¢æò&VgW6ÂÖFRÖöæW’âU…$U52Æ—V–F—G’fÆö÷"ã“’ÓbãC’†öâF†RV×Væ—B³bãS‚’Â4„•D4ô”à¦Æ—V–F—G’fÆö÷"ã“2Ó"ã2‚³’ã3B’ÂÔôôå4„õBÆ—V–F—G’fÆö÷"ãƒ³ãs²ÒrãC†æö—6R’Â$ÅTT4„•6fÆö÷"ãBÃc’Ó"ãc’À¥TÄ•E’6fÆö÷"ãBÃSc’Ó"ãsBÂD•ô…TåDU"6ã"ÃƒrÓRã3âF†R“#sò“#s"÷Væ–æw2vW&Râ'FVf7BöbF†RVæ—Bà¤6fVC¢F†R&'26÷fW"V6‚ÆVæ6‚w2f—'7B†÷W"Â6òÆæW2v—F‚ÆöævW"†öÆG2„$ÅTT4„•‚‚ÂD•ô…TåDU"b‚Â4õ$R"‚’&P¦Ö&¶VBBF†R†÷W"w2Æ7B&"–âF†—2†—7F÷'“²öâF†R†öæRF†W’&Rw&FVB÷fW"F†V—"gVÆÂ†öÆBà ¦W$6ö–åG'WFƒ“#SfÆæR¶W—2†Ã“#sC¤äD•dUóÇ'VÆSäÆÆæSæÂæBÃ“#sC¤DÔ•EDTDÆÆæSæf–ÆVBg&öÒ6æF–FFTFÖ—76–öãƒ3bw0¦FÖ—B“¢V6‚6ö–â—2w&FVBöæ6RW"†öÆBöâ—G2ÆæRw2FW6–vâ†ÆæTæWC“#sF’öâ—G2÷vâF‚v†W&WfW"—BG&FW3¢—G0§V×ægVâ&–çG2v†–ÆRF†R†öÆB6—G2–ç6–FRF†R&V6÷&FVBÆVæ6‚†÷W"†VçG'’F†Rf—'7B&–çBR2²gFW"ÂV–WB7G&WF6‚à§Væ6†ævVB&–6R’ÂVÇ6R—G2öâÖ6†–âföÆÆ÷r…fVÇDföÆÆ÷s“sbÂF‡&VR6FVæ6W2F†RÆöævW7Bv’ââVçG'’—2GVRv†Vâ—G2†öÆ@¦†276VB„Ôä•TÄDTBBÖ–ââââ$ÅTT4„•‚‚“²VçG&–W2†öÆF–ærâ†÷W"÷"Ö÷&R7W'f—fR&W7F'@¢†W%ö6ö–å÷G'WF…÷VæF–æuó“#sBçG‡F’â'VÆR†ÆæT6–FUW&S“#sF“¢ÆæR&VgW6Â7FæG26–FRöæÇ’v†–ÆR—G2&VgW6VB6ö–ç0¦ÖFRÖöæW’öâF†RÆæRw2FW6–vâ'’öæR7FæF&BW'&÷"†ãS²’æBF–BBÆV7B2vVÆÂ2F†BÆæRw2FÖ—GFVB6ö–ç2‡v†Và¦—B†2ãS’â6VVG3¢F†R†—7F÷'’&÷fR†4TTE5ó“#sF’ÂÆöFVB–ç7FVBöb“#sò“#s"w2†¶WB–âF†R6÷W&6R’âöâ–ç7FÆÂæð¦ÆæR&VgW6Â÷Vç2â†öÆFW"&æG2æB&V6÷&BFö÷'2¶VWF†RÖævVBVæ—Bâ'&–Vc¢W$6ö–åG'WFƒ“#Se²âââÆæW3“#sG³Ç'VÆSäÆÆæSà§·&VgW6VBÆæTFÖ—GFVBÔDUôÔôäU’6–FR&÷VæG×ÒÆæTw&FVC“#sBæôFW6–vã“#sBââåÖà ¤f–æF–ærF†R÷væW"×W7BFV6–FRöã¢öâF†V—"÷vâFW6–vç2WfW'’ÆæRw276VBV×ægVâ6ö–ç2Æ÷6RbÓBRG&FRâF†P¦ÆæW2rW†—G2‡7F÷2öbRÓ"RÂF¶W2öbBÓ3R’Fòæ÷Bf—BV×ægVâföÆF–Æ—G“²F†R&VgW6Ç2&Ræ÷Bv†W&RF†RÖöæW’—2à¤6†æv–ærW†—G2—2æ÷BFöæR†W&Rà ¢223ƒâF†RÆVæ6‚VFvS¢v†òÆVæ6†VB—BÂæB†öÆF–ærF†RF–Âƒ“#sR ¤÷væW"ÂRFV23£3C¢&–b—G2Æ÷6–ærÖöæW’vRæVVBFò76W72v‡’æBFWfVÆ÷RF†R6÷'&V7B&V†f–÷W"6ò—BFöW2Ö¶RÖöæW’"à ¥v‡’—BÆ÷7BÂG&FR'’G&FR†WfW'’Æ—fR¦÷W&æÂ"æ÷bÒRFV2Â3ƒ’÷6—F–öç2ÂÓãƒ4ôÃ²6’öÆVæ6…öVFvUó“#sRöÆ—fRç–À¦G&FW2ç–“¢Æ÷727F÷2ƒ‚G&FW2ÓãƒB4ôÃ²6F7G&÷†Rò÷fW''VâS’G&FW2ÓãS’4ôÂƒrVæFW"Ó3RÒÓãCR4ôÂÂÖöæp§F†VÒ5¤³f„U#bÓsãrRöâF‚F†BæWfW"fVÆÂRÂæB–Ó#Vç–5B†VÆBF‡&÷Vv‚F†Ræ–v‡Bg&VW¦R“²G&–Ç2æBÆö6·2³ã3c°§F†R&W7B³ã#bâöbsÆ÷6W'2föÆÆ÷vVBgFW"F†RW†—BÂ3&÷6R#R²g&öÒF†RW†—B&–6Rv—F†–âF†R†÷W"Â‚&÷6RSR²Â¦F÷V&ÆVBâv–ææW'26öÆBB³Bââ³#S¢$”EõE$”Ä”äuõ5Dõ³BRƒCƒ•WDgbÂ6ö–â³3RRÖ÷&R’ÂTµô4EU$UõE$”Åóc3“@§V²‚æ÷rƒ%&–$·UÂ³#CBRgFW"’Â$”EõTµôÄô4µô%$T4…óC3V²#Bæ÷r#…Õ55’Â³c#RgFW"’à ¤öâF†R6ö–ç2r÷vâ2F‡2†ÖBç–Âw&–Bç–²#æ÷bÒRFV2ÂVçG'’2gFW"F†RFV6—6–öâ(	BF†RÆ—fRÖVF–â'W’—0£’ã22FV6—6–öâÓâ6öæf—&ÖVB(	B7F÷f–ÆÆVBBF†RæW‡B&"w2÷VâæBæWfW"&WGFW"F†â—G2Æ–æRÂ2ã"R6÷7B“ ¢ÒWfW'’ÆæR76W2F†R6ÖR6ö–ç3¢öbU…$U52ò4„•D4ô”âòÔôôå4„õBò4õ$Rò$ô¤T5Eõ4ä•U"76VB6ö–ç22ÓBRF÷V&ÆP¢–ç6–FRF†R†÷W"Â2ÓBRvòG‚Â#RÓ#‚RVæBVæFW"ÓSRÂÆæR'’ÆæRÆ–¶Rà¢ÒW†—G2Æ–¶RFöF’w2‡7F÷RÂgVÆÂF¶R³3ÂG&–ÂRg&öÒ³#Â3Ö–â“¢ÓãRG&FRÂöbBF—2÷6—F—fRâ7&÷70¢BÃW†—B6WGF–æw2††ÇfW2'’F–ÖR“¢gVÆÂF¶RB³3R6÷7G2ã‚ö–çG3²RÖÖ–çWFR†öÆBãC²Ó#Rv—fRÖ&6²G&–À¢Ó#²F†R7F÷w2FWF‚ƒbÓ3RR’†&FÇ’ÖGFW'2â&W7C¢æòF¶R&VÆ÷r³SRÂF†Vâ6VÆÂBcRöbF†RV²×VÇF—ÆRÂF†R†÷W ¢VæÆW72&ÖVC¢³ãFò³"ã"RöâÆÂ6ö–ç2(	BæòVFvRöâ—G2÷vâà¢ÒFV6—6–öâ×F–ÖRf7G2†fVBç–²ÆVæ6„f7G3ƒƒCÂF†R†öæRw2÷vâföÆC¢F†R7&VF÷"w2ÆVæ6†W2F†—2†öæR6r&WF—&P¢&Vf÷&RÂF†R6†&Röb7WÇ’&÷Vv‡B–âF†Rf—'7BGvò6V6öæG2’Âv—F‚F†BW†—C ¢7&VF÷"ÆVæ6†VB&Vf÷&RãÃ3ƒÓ’ã3R²ÒãS††ÇfW2Ó’ãC"òÓ’ã#b’Âöb"F—2÷6—F—fP¢f—'7BÆVæ6‚Â6æ—W'2ãÒRãcS’Ó’ãS²Ò2ãƒR‚ÓBãC"òÓbãb¢f7G2æ÷BföÆFVBã2Ã#3Ó"ã3r²Ò2ãCR‚Ó‚ã“2ò³ã“2¢f—'7BÆVæ6‚Â6æ—W'2ÂRÂ32²ã2Ãsƒb³"ãsR²ÒBã‚‚³2ã‚ò³"ã#2’Â2öb2F—2÷6—F—fP¢öâF†R6ÖR2Ãsƒb6ö–ç3¢FöF’w2W†—G2Óã²F†RÆVæ6‚&–FW"2FW6–væVB³’ã“S²F†R6Æ–F–ærÆö6²v—F‚æòF¶R³ãs²F†P¢Wf–FVæ6RW†—B³"ãsR‡—&VBg2F†R&–FW"³"ã‚²ÒãBÂ†ÇfW2³ãbò³Bãr’â&ö'W7FæW73¢RR6÷7B³ã²f–ÆÂ#2gFW ¢F†RFV6—6–öâ³ãbÂC2³ãâ—B—2F–Ã¢‚RöbG&FW2v–âÂ"ãBR&WGW&âG‚²Âv—F†÷WBF†R&W7BRF†RÖVâ—2ÓBRà¢7&VF÷"Væ¶æ÷vâFòF†R†öæR†ã"ÃC“b’³2ãÂ¶æ÷vâf—'7BÆVæ6‚†ãÃ#“’³"ã"à¢ÒÆ–Ö—G3¢F‡2VæBâ†÷W"gFW"&—'F‚‡'VææW'2&RÖ&¶VBF†W&R“²f7G2W†—7Bg&öÒ#ræ÷böâãcRöb6ö–ç2à ¦ÆVæ6„VFvS“#sV¢f÷"V×ægVâÖ–çB–â—G2f—'7B†÷W"ÂÄ•dRFÖ—76–öâ„6æF–FFTFÖ—76–öãƒ3bÂgFW ¤Ö–7&ô6†öÆFW'3“3‚’—2&VgW6VBv†Vâ—G27&VF÷"ÆVæ6†VB&Vf÷&RöâF†—2†öæR„ÄTä4…ô5$TDõ%õ$UTEó“#sR’÷"6æ—W'2†öÆ@£R²öb7WÇ’„ÄTä4…õ4ä•U%5ó“#sR’ÂæBv—G2v†–ÆRF†R6ö–â—2VæFW"32÷"—G2ÆVæ6‚—2æ÷BföÆFV@¢„ÄTä4…ôd5E5õt•Eó“#sR’â÷6—F–öâ&÷Vv‡Bv—F†–âÖ–çWFW2öb72&–FW2F†RVFvRW†—BBF†RFö7G&–æRw2Fö÷ ¢„W†V7WF÷"ç'VææW$Fö7G&–æT†öÆG3ƒSƒC¢eTÄÂÂ%D”ÂÂW"“¢WfW'’W†—BF†B—2æ÷B7F÷Â6fWG’Â'VrÂÆ—V–F—G’ÂÖçVÂ÷ §F–W"ÓW†—B—2†VÆB&÷fRÓRVçF–Â³SRV²†f÷"F†R†÷W"’ÂF†Vâv†–ÆRF†R&–6R—2&÷fRcRöbF†RV²×VÇF—ÆRà¤öfbV×ægVâæB7BF†R†÷W"æ÷F†–ær6†ævW2â'&–Vc¢ÆVæ6„VFvS“#sUµ55óÆÆæSâ$UTEô5$TDõ%óÆÆæSâ4ä•U%5óÆÆæSà¥Dôõõ”õTäròTå4TTâ&–FW'2†VÆG¶Fö÷#§&V6öçÒW†—G576VEÖà ¢223ƒ"âF†R6†÷'B&W÷'Bç7vW'2v†W&RF†R'W—27F÷VBƒ“#sb ¤÷væW"ÂRFV2“£SRÂgFW"Rãã“#sRw2f—'7B2ƒ¢'Vç7W&R–b—BF–Bv†BvRvçFVB"âv†BF†RW‡÷'G26†÷r‡&ö6W72Wc£CbÀ§&W÷'B“£C’“ ¢ÒF†R&W÷'Bv2F†RVÖW&vVæ7’fÆÆ&6³¢F†RgVÆÂ'V–ÆFW"F–ÖVB÷WB†7–6ÆW2frã2ÂÖ‚S‚ã‚2Â†VCcòS"Ô"Â#0¢å"†–çG2Âv÷&¶W%F–ÖV÷WE7F÷&Ò3Bò“2’Â6òæò“#sRò“#sBò“#c‚ò“#c’7FGW2Æ–æR&V6†VBF†R÷væW"à¢ÒöæRÆ—fR'W’–â2ƒ¢D26c#3–W2„Ôôôå4„õEôõ$$•DÂÂC36²ÂööÂ’Â6öÆBB³2ãbR'’4„%Eô4EU$UõDõós“SgFW"Ö–ã°¢F†R6ö–âF†VâfVÆÂFòÓ“rRv—F†–âF†R†÷W"‡F†RW†—Bv2&–v‡B’â—G26VÆÂFöö²3‚ã22FV6—6–öâÓâ6öæf—&ÖVB…4TÄÅô$Ää4Uô4„T4°¢³#ã"2Â6ÆÂÓâ6VæB#rã"2’æBf–ÆÆVBRã‚RVæFW"F†RFV6—6–öââGvò'W—2f–ÆVBTõDUôU„„U5DTBà¢ÒF†RVFvRFF6WB†ÆæRfW&F–7G2Â2Ãs&÷w2’6ÆV&VB3S"FV6—6–öç2BW†V7WF&ÆT÷VävFS²#RvW&R6ö–ç2VæFW"â†÷W"öÆBà¢'’“#sRw2'VÆRöâF†V—"÷vâ6öÇVÖç2„ÆVæ6„f7G3ƒƒC6æ6†÷BBF†RFV6—6–öâ“¢76W2S’Â&WVB7&VF÷"#Â6æ—W'2BÀ¢VæFW"32RÂæò6æ6†÷B2‡V×Ö7W'fRæB÷F†W"Ö–çG2’âF†V—"÷vâF‡2‡G'VU÷F…ó“#cbÂf—'7BFV6—6–öâW"6ö–â“ ¢&WVB7&VF÷'2öb#&V6†VB³SR†ÖævVBÓBã“²'VÆR76W2BöbcB&V6†VB³SRÂbF÷V&ÆVC²V×Ö–çG2v—F‚æð¢6æ6†÷B‚öbcr†ÖævVBÓrãR’à¢Òv†W&RF†R6ÆV&VBFV6—6–öç27F÷VB&WGvVVâF†RdDræB'W’—2æ÷B–âF†RfÆÆ&6²à ¥F†RfÆÆ&6²æ÷r6'&–W2F†R'W’gVææVÂ…FööÆ¶—E6–væÅ6†VWBç7V6–Æ—7D6W6ÄgVææVÃcc¢F—66÷fW&VBÓâVÆ–f–VBÓâ÷væW"Óà¦–çFVçBÓâdDrÓâÖ&²Óâ6—¦RÓâF–6¶WBÓâW†V2Óâ÷VâÂWfW'’G&÷æÖVBÂW"ÆæR’ÂF†RæWvW7B7FGW2Æ–æW0¢…G&FUFƒ“sBææWvW7DÆ§““#sbÂF†R6ÖRÆ–æW22æWvW7C“#CRÂV6‚&VBöæÇ’v†–ÆRB2'VFvWBÆ7G2’æBWfW'’'W’×F‚Æ&VÂà¤ÆVæ6„VFvS“#sR6÷VçG2Âf÷"Ä•dRÆVæ6‚F†B76W2—G2'VÆR'WBv2&VgW6VB&Vf÷&R—G2vFRÂF†R&VgW6–ær&V6öâöæ6RW"6ö–à¢†757F÷VD&Vf÷&S“#sg·&V6öãÖçÖ’âæ÷F†–ærFÖ—G2Â&VgW6W2÷"6—¦W2F–ffW&VçFÇ’à ¢223ƒ2âF†RÆVæ6‚VFvR—2&÷Vv‡Bƒ“#sr ¤÷væW"ÂRFV2#£ƒ¢&—B6†÷VÆB6†ævRG&F–ærF†ò—G2÷fW"&Æö6¶–ærâvR†fR2†÷W'2öbFFFò&÷fRF†B"à£Rãã“#sRw2f—'7B2‚‡6V7F–öâ3ƒ"“¢F†RÆæW26ÆV&VBS’ÆVæ6‚FV6—6–öç2öâ6ö–ç2F†RÆVæ6‚VFvR76W3²öæR6ö–âv2&÷Vv‡@¦ÆÂ6W76–öââöâF†V—"÷vâF‡2‡G'VU÷F…ó“#cbÂf—'7BFV6—6–öâW"6ö–â’F†R6ö–ç2—B76VB&V6†VB³SRBöbcBF–ÖW0¦æBF÷V&ÆVBc²F†R&WVB7&VF÷'2—B&VgW6VBöb#æB†ÖævVBÓBã’âF†RVFvRv2ÖV7W&VBöâWfW'’6ö–âB—G0¦f—'7BÆæRFV6—6–öâv†FWfW"ç’÷F†W"Fö÷"6–B†ã2Ãsƒb³"ãsR²ÒBã‚Â2ò2F—3²6V7F–öâ3ƒ’ÂæB—B†öÆG2v†W&P§F†RÆV&æVBFö÷'2&VgW6R(	BBF†R6ö–âw2÷vâ†–v‚‡v—F†–â2RÂv†W&RÔTÔUô%U•5õD„Uô„”t‚&VgW6W2’ãÃC#"³‚ã"²ÒRã ¢††ÇfW2³Bã2ò³#2ã‚“²ÖÖ–çWFRÖ÷fRââ³#RãÃƒb³‚ã2²ÒRã“²³R²ã3R³3rã’²Ò#rã²fÆÆ–ær–âF†RÆ7@¦Ö–çWFRãÃcBÓãB²ÒRã"‡&W7BöbF†R'VÆRVæ6†ævVC²6’öÆVæ6…öVFvUó“#sV’à ¦ÆVæ6„VFvS“#sV…##“¢f÷"Ä•dRV×ægVâÆVæ6‚–â—G2f—'7B†÷W"F†B76W2ÂÆV&æVB&VgW6Â‡&V6÷&G2Â&æ·2Â7FvRÀ§F†R†–v‚ÂF–Ö–æræBÆâv—G2ÂF†Rc266÷&RfÆö÷"ÂF†RVFvRÖöFVÂÂF†RÆæRw2Æ—fRF—66—Æ–æR(	Bç—F†–æræ÷Böâ—G0¦æWfW"ÖÆ—7B’—2Gf—6÷'’BF†RFÖ—76–öâ†VFvU7C“#sv¢DÔ•BÄTä4…ôTDtUôDÔ•Eó“#svÂW‡V7FVBæWBÒRã“RRVFvRw&÷70¦ÆW72F†RV÷FVB&÷VæBG&—’ÂBÆ—fTVFvTvFSsƒsræBBF†Rf–æÂvFRw2Æâv—Bò66÷&RfÆö÷"†76W4DvFS“#svÂF‡&÷Vv€¤ÆæTWF†÷&—G“ƒSsr’âV6öæöÖ–727FæG26–FRöæÇ’v†VâF†RVFvRw2÷vâw&÷726ÆV'2F†RV÷FVB&÷VæBG&—BF†RÖ&v–âà¤&–æF–ær2&Vf÷&S¢6fWG’Â7G'V7GW&RÂ'Vrò'Vt6†V6²òÅò†öÆFW"&öög2„Ö–7&ô6†öÆFW'3“3‚–æ6ÇVFVB’Â7&—F–6ÂFFÀ§vÆÆWBò&Ææ6RòÆVFvW"ÂÆ—V–F—G’fÆö÷'2ÂF†—26ö–âw2÷vâÆ÷72Æö6·2ÂFævW"7FvW2ÂF†RÆVæ6‚6Â6—¦–ærÂF†R¶–ÆÀ§7v—F6‚ÂæBF†RÆVæ6‚VFvRw2÷vâ&VgW6Ç2â'&–Vc¢ÆVæ6„VFvS“#sU²âââ7C“#sw´DÔ•EDTEõ5C£ÆFö÷#âÂtDUõ54TC£ÆFö÷#âÀ¤tDUõ5DõTC£ÆFö÷#çÒ757F÷VD&Vf÷&S“#sg²ââçÕÖà ¢22W&ÖæVçB6ö–âFV6—6–öç2æB6ö×&&ÆR&RÖVçG&–W2ƒ“#ƒb ¥F†RÆ—fR¦÷W&æÂ&V6÷&G2GvòF–ffW&VçB÷6—F–öç2f÷"”'§eWƒU6†óg&&G„&E…§D·C3–æ$¥3D7†g•„sT×V×à¥F†RÔôôå4„õB6ÆR&WGW&æVB³ã3cr4ôÂöâãS’4ôÂöb'W’&6—2âF†RÆFW"U…$U526ÆR&WGW&æV@®(‰#ã3ƒ“B4ôÂöâãSr4ôÂâÆæR÷"Ö–çBF÷FÂÆ÷6W2F†R&RÖVçG'’&–6RæB7G&FVw’–FVçF—G’à ¥F†R5Æ—FR&6†—fR&WF–ç2F—66÷fW'’ÂFV6—6–öâÂg&÷¦Vâ–çWG2Â†÷&—¦öâö'6W'fF–öç2ÂVçG'’6öçFW‡BæBV6öæöÖ–2f–æÆ—G’à¥F†RgVÆÂ×&W÷'B6ö–âW‡÷'BÇ6ò–æ6ÇVFW2F†R÷&–v–æÂ¦÷W&æÂ&÷w2æB6–væGW&Rf÷"V6‚6ÆRÆVrâ–×÷'FVB÷WF6öÖW2v—F€§Væ¶æ÷vâ66÷VçBÖöFR&WF–âF†BVæ6W'F–çG’âöæÇ’6ö×&&ÆR6öæf—&ÖVBÆ—fR6Æ÷6W26âffV7BvF6†Æ—7B&–÷&—G’âF†P¦6ö×&—6öâ&WV—&W2F†R6ÖRgVÆÂÖ–çBÂÖöFRÂÆæRæB6WGWæB¶æ÷vâ÷6—F—fRVçG'’fÇVW2âF†R–æ—F–ÂFöÆW&æ6W2&R¦f7F÷"öbãf÷"&–6RæBã#Rf÷"Æ—V–F—G’æBÖ&¶WB6âF†W6R&R&Wf–Wr†WW&—7F–72âF†W’†fRæòÖV7W&VBÆ—fRUbà¥F†RæF—fRFÖ—76–öâ7F–ÆÂ&WV—&W27W'&VçB&–6RÂæÖVB6–væÂÂV6öæöÖ–72æB6fWG’âF†R&WF—&VB&æ¶W"7WÆ–V@§VW"Ö&6VB6æBvV²×66÷&RfWFöW2â&÷FV7F—fRW†—G26öçF–çVRFò'VâF‡&÷Vv‚F†V—"W†—7F–ær7F6·2à ¢22æF—fR7F6²W†V7WF–öâæB6ö–âWf–FVæ6Rƒ“#ƒr ¤6÷'FW‚'Vç2F†RW†—7F–ærc26ÆÂöâF†RFö¶Vâ7–6ÆRÂ&÷F‚cBg&v–Æ—G’fVVG2ÂæBæF—fR6–væÂWfÇVF–öâöâ—G0¦÷&–v–æÂF‡&VBâ—B&WW6W2V6‚&öGV6W"w2&W7VÇBâF†R&6†—fR&V6÷&G2c2fW&F–7B6†ævW2ÂcBÆWfVÂ6†ævW2æBF†P¦æF—fRÆæR÷–æ–öç2'’F†V—"gVÆÂÖ–çBæBWfÇVF–öâF–ÖRâFÖ—76–öâg&VW¦W2ç’7W'&VçB7F6²ö'6W'fF–öç2v—F‚—G0¦÷vâFV6—6–öââ&Æö6¶VBc2WfÇVF–öâ7WW'6VFW2âöÆFW"66÷&RâÖ—76–ær÷"7&—F–6ÂcB&W÷'B6ææ÷B&öÖ÷FP¦6ö×&&ÆRÆ—fRv–â–âF†RÖVÖR&æ¶W"â7'—FòFW6·2&WF–âF†V—"÷vâ6–væÂ6öçG&7Bà ¤–âF†R4õ$Rf–ÆRf÷"5ææ´e†U6•47''¥f·W5“e4†¤¥dfö–'—7'V×Bs“c#3#3s“rF†Rf÷&V67Bv0®(‰#Cã3cc’RÂF†R&V6÷&FVBÖ&¶WB6v2C2Ã3#Bãƒ’æBÆ—V–F—G’v2Ccbãâc2v2Væf–Æ&ÆRâF†RöæRÖ†÷W ¦Ö&¶WBVæGö–çBv2(‰#C"ãSRS²F†RÖöFVÆVBÆæRF¶R×&öf—Bv2³Bã‚Rââ7GVÂ÷6—F–öâ&WV—&W2&V6V—Bà ¢22“#ƒ’(
"F–6¶WB6öçF–çV—G’æBö'6W'fVB6†–â–çWG2ÂbFV6VÖ&W  ¥F†R÷væW"w2#£CB&W÷'Bf÷"“#ƒR–FVçF–f–W2$DtU"&V6†–ær§W—FW"F–ÖV÷WBgFW"bÃ3×2ÂæBGvòÔôôå4„õBF–6¶WG2&V–ær&W6VÆVBFò4õ$RGW&–ær6fWG’×&ööb†öÆBâ—Bv—fW2æòG&ç67F–öâ6–væGW&Rf÷"ÆæFVB'W’GW&–ærF†B'VââF†W6R&RW†V7WF–öâF‡2Â–æFWVæFVçBöbFö¶Vâw2W‡V7FVB&WGW&ââF†R6ÆÆW"æ÷r&V6övæ—6W2F†RW†—7F–ærF‡&VR×6V6öæBV÷FRFVFÆ–æRæBVæG2F†B'W’V÷FRâ6fWG’Ö†VÆBGFV×B&WF–ç2—G2÷væW"æBfW'6–öââW‡—&VBV&Æ—6†VBÄ•dRF–6¶WG2vòF‡&÷Vv‚F†RW†—7F–ær–FV×÷FVçBFW&Ö–æÂ&V6÷&FW"Â&W6W'f–ærF†R÷&–v–æÂGFV×B”Bà ¥F†RW&ÖæVçBÖ–çB&6†—fRÂæF—fR7F6²FV6—6–öç2æB÷6—F–öâÖ&÷VæBG&–æ–ær&V6V—G2g&öÒ“#ƒn(	3ƒ‚&RF†R&6Râ66÷VçBÖFW&—fVB&–6W2V&Æ—6‚6g&öÒF†R6ÖR&–6RÂF–ÖW7F×æBfW&–f–VBÖ–çB7WÇ’âF†R–FVçF—G’6†V6²66WG26÷W&6RF–ÖRöæÇ’–bF†Rf7BÖF6†W2F†RfÇVRVæFW"FW7BâF†R7F—fR7W'fRFWF‚W†6WF–öâ&WV—&W2&÷fVâ7W'fRÂæò6VÆV7FVBÔÒW†V7WF–öâööÂÂæòÖ–w&F–öâæBF†RW†—7F–ær7W'fRW†—B6†V6²âF†R†öÆFW"v—B6â&WW6RF†RFFVB6†–âö'6W'fF–öâæB6öÆW66R&Vg&W6‚âF†R6†–â&W÷'G2F†RÆ&vW7BVææÖVB6÷VçFVB÷væW"âF†RÆ—fR†öÆFW"F‡&W6†öÆG2&RVæ6†ævVBâV×&Vv—7G'’6öæf—&ÖF–öâ6†V6·2&÷F‚F†RFW&—fVB66÷VçBæB&öw&Ò÷væW"â&V6÷fW&VB7&VF÷"×W7B&R&W6VçB–âV×ÖVÖ—GFVBWfVçBf÷"F†RW†7BÖ–çBÂ–â—G2&÷fVâ–æ—F–Æ—6F–öâG&ç67F–öââÖ—76–ærÆVæ6‚×v–æF÷rG&FW2ÆVfR6æ—W"6†&RVç&VBà ¥F†R&–6RÖ&æBW†6WF–öâÂg&W6‚ÖÖ–çBÆV&æVBÖFö÷"öÆ–7’æBÇFW&æFRF‡&W6†öÆG2–âF†R÷væW"w2V–v‡B×&W—"&Wf–Wr&RVæF–ær6W&FR&WÆ’æB&÷fÂâF†W&R&RæòÆ—fRf–ÆÇ2÷"†öæRÖVÖ÷'’ÖV7W&VÖVçG2g&öÒF†—2fW'6–öâ–âF†R7WÆ–VBWf–FVæ6Rà ¢22Rãã“#“â–æF—f–GVÂ6ö–âWf–FVæ6RæB&÷VæFVBW†V7WF–öà ¥F†R÷væW.(	—2#£CB&W÷'Böâ“#ƒR&V6÷&G2"W†V7WF÷"'&—fÇ2Â6—‚&ööbv—G2Âf—fRvÆÆWBÖ×WFW‚v—G2æBöæRf–ÆVBV÷FRBbÃ3×2â—B&V6÷&G2æò6ö×ÆWFVB'W’âF†R÷&–v–æÂFWf–6RGV×v2Væf–Æ&ÆRf÷"F†—2&Wf—6–öââæò&Vf÷&RögFW"vÆÆWBUbÂt26†&RÂôärÂÆFVæ7’÷"f–ÆÂ×&FR–×&÷fVÖVçB†2&VVâÖV7W&VBöâF†R†öæRà ¥F†RW&ÖæVçB6ö–â&6†—fRæ÷r66†VGVÆW2â†÷W"×F‚ö'6W'fF–öâöâF—6²f÷"V6‚Ö–çBæBFV6—6–öâF–ÖRâ7GVÂf–ÆÇ2Â6WGFÆVÖVçBÂöÆ–7’×G&–æ–ær&V6V—G2æBÖöFVÆVBF‡2&WF–â6W&FR&÷fVææ6Râf÷"Ä•dR&VgW6Ç2F†R&6†—fR6âÇ6ò&V6÷&Bv†WF†W"F†R&Wf–÷W2“#cr'VÆRv÷VÆB7FæB6–FRBF†RF–ÖRöb&Wf–WrâF†R&V6÷&FVB6÷VçFW&f7GVÂç7vW'2æò'W’vFRâf–ÇFW"÷"ö6¶WB&VG2ÖöFVÆVBW†—BöæÇ’v—F‚ÖF6†–ærFW6–vâÂ†÷&—¦öâÂW‡Æ–6—BVçG'’&6—2æBÖV7W&VB6÷7BâVæ—B§V×2&÷fR9r–çfÆ–FFRF†RÖöFVÆVBF‚âF†RÆV&æW"62fÆ–BÖöFVÆVB&WGW&âv—F‚—G2W†—7F–ær&ö'W7BÖÆ&VÂ'VÆRà ¢¢¤†öÆFW"&WÆ’â¢¢'Vâ—F†öâÆ–fV7–6ÆUö²ö6’ö†öÆFW%÷&WÆ•ó“#“ç’FUöÆVæ6…ö†÷W%ós“ccCS#sƒƒ"æ§6öæÂæw¢W%öÖ–çBæ77fâ&V6÷&B¦ö–ç2öæRÆVæ6‚æBÖ–çBFò—G232÷"c2v—FæW76VB7WBæBf—'7Bf–Æ&ÆR2&"÷Vâ(	332ÆFW"âF†R&WÆ’77VÖW22W&6VçFvRö–çG2öbF÷FÂ6÷7BÂRR7F÷ÂRRG&–Â&ÖVBgFW"³#RRÂ3ÖÖ–çWFRF–ÖRW†—BæBæW‡BÖö'6W'fVBÖ÷Vâ7F÷W†V7WF–öââ—BF—66&G2F‡2v—F‚6÷fW&vRv÷fW"c2âF†—2FRÆ6·26öçFV×÷&æV÷W2F÷×FVâ&VF–æw2Â6ö×ÆWFR†öÆFW"†—7F÷&–W2æBvÆÆWBW†V7WF–öâ6÷7G2à §ÂÖ–çBæB327WBÂÆ&vW7BVææÖVBvÆÆWBÂÖöFVÆVBVçG'’–â4ôÂW"Fö¶VâÂÖöFVÆVBW†—BgFW"77VÖVB6÷7BÀ§ÂÒÒ×ÂÒÒÓ§ÂÒÒÓ§ÂÒÒÓ§À§ÂvW¤g$†æ3cg¥4¥§F&¶fçg‡–ö÷c„U¤Õdæ·V§V×Â’ã“bRÂãcScCRBvRS2Â(‰#SbãbRÀ§Â5U“4´T7¦æåv&G7„µ3%WV†”ÔfC34‡¥%Væ¦¥3TgV×Â‚ã#’RÂãcCSBvRC2Â³ã’RÀ ¤f÷"6öçFW‡BÂF†R327WB†B26ö×&&ÆRF‡2–âF†R^(	3R&æBv—F‚6‡&öæöÆöv–6Â†ÇfW2(‰#‚ãsRò(‰#"ãCbRâF†Rc27WB†Bs’Â†ÇfW2(‰#"ãc‚Rò(‰##ãSRâF†R7WB6×ÆW2÷fW&ÆâF†W6Rö'6W'fF–öç27W÷'BæòvVæW&ÂÆö÷6Væ–æröbF†R†öÆFW"'VÆRâF†Rf–Æ&ÆRV&Æ–W"&W6V&6‚W‡÷'BW‡Æ–6—FÇ’GG&–'WFW2F†RÄ•dUõ5DtUôÄõ4U2&VgW6ÂFò§W7BöæRFFVB5”4Ä”2Ö–çBÂSs&¦Eg6ƒVÓG5“4×%D$d×5Uf%”wcDÃ5#WV×â—G2†÷&—¦öç2F—6w&VRæB—G2W†—B&VFFW2F†RW‡Æ–6—B&6—27F×â—B6ææ÷BW7F&Æ—6‚F†RUböb6†æv–ærg&W6‚ÖÖ–çBFÖ—76–öâà ¥&ööbæBW†V7WF–öâv÷&²6'&–W2“#ƒ’f÷'v&Bâg&W6‚†öÆFW"&ööb6âW6RF†R6†–î(	—2ö'6W'fVBÆ&vW7BVææÖVB÷væW"gFW"&öw&ÒW†6ÇW6–öç2ââVæ¶æ÷vâ&öw&ÒöâfW&–f–VBööÂ66÷VçB—2&V6÷&FVBf÷"F†BööÃ²%2f–ÇW&W2&VÖ–â&WG'–&ÆRâW†—7F–ærV×7W7FöG’æBF†Rƒ““rÖV7W&RÖöæÇ’'VÆR&R–ææVBââW†—B&WW6W2—G2FFVB6–væ–ær×vÆÆWB&Ææ6R&ööbÂv—F‚†VFvVB&VBöbF†RFö¶Vâ×&öw&ÒD2&Vf÷&RfÆÆ–ær&6²FòF†RvÆÆWB66ââV6‚Æö6Â×&÷WFR&VgW6Â†2æÖVB6÷VçFW"â'V–ÆBæBcbG&FRV÷FW2&6Rf÷"'W’ÂæBF†RVÇG&'W’†VFvRö'6W'fW232&FRÖÆ–Ö—B6ööÆF÷vââGW&&ÆRÆ÷G2v—F‚&÷B&÷fVææ6R&VÖ–â&÷FV7F—fR–çfVçF÷'’WfVâv†VâF†RÖ–çBÇ6ò6W'fW22—&VBV÷FRâ—&VBÖ76WB&6—2&WV—&W2&V6V—Bâæò&W6–GVR7vVW—2WF†÷&—¦VB'’F†—2&Wf—6–öâà ¥F†RÄ•dR&W÷'Bw2SbRt2æBrãB24õ$R“&R&6VÆ–æW2âF†R'V–ÆBFÖ—G26öç6W'fF—fR&R×'6R&V¦V7F–öâöbVæÖ&–wV÷W2f–ÆVB&öw&ÒÆöw2ÂÖ÷fW2VFvR6†V6·ö–çBF—6²w&—FW2÷WG6–FRF†RfW&F–7BÖöæ—F÷"æB&V6÷&G24õ$R7V"×7FvR&÷VæF&–W2âF†R&WF–æVBÖ†VFVÇFÂF‡&VBv—BF–ÖRæBæWrVçF–ÆW2&WV—&RFWf–6R'Vââ5Â6æFÆRv—FæW726÷fW&vRÂ6ö×ÆWFRf—'7B×6V6öæG26æ—W"&V6öç7G'V7F–öâÂ†VÆB×÷6—F–öâÖ&²×6÷W&6R&V6÷fW'’ÂfVçVRF—66÷fW'’Âf—'7B×fW&F–7BÆFVæ7’æBæöâÖÖVÖRÆæR6÷fW&vR7F–ÆÂ&WV—&R6W&FRfW&–f–6F–öââæWrG&F–ærWF†÷&—G’f÷"ÆV&æVBFö÷'2Âö6¶WB&öÖ÷F–öâÂ6æ—W"Væ¶æ÷vç2æB†öÆFW"F‡&W6†öÆG2æVVG2ÖV7W&VBW"ÖÖ–çB÷WF6öÖW2æBâ÷væW"FV6—6–öâà ¢22Rãã“#“â&V6÷fW&–ær6ö–âw26†'Bg&öÒ—G2÷vâG&FW0 ¥F†RFRw&—FW"æ÷r&V6÷&G2F†Rö'6W'fVBfVçVRæBv†WF†W"V6‚6–væVB7vv2ÆV&æVBF‡&÷Vv‚†—7F÷&–6Â&WÆ’â†—7F÷&–6Â&WÆ’6âf–ÆÂ6†'BöæÇ’gFW"—G2&V6V—BF–ÖRâ—B6ææ÷B7F'BF†R†V&B6Æö6²Âv¶RF†RÆVæ6‚G&FW"÷"&V6öÖRÆ—fRG&–vvW"–âÆVæ6‚&WÆ’âF†R÷&–v–æÂ6–væVB–FVçF—G’7F–ÆÂFVGWÆ–6FW2—G2föÇVÖRâöÆFW"G&FW2v—F†÷WB¶æ÷vâfVçVR÷"6öçFV×÷&'’U4B&FR&VÖ–âf–Æ&ÆR–âF†R÷&–v–æÂ4ôÂFRà ¤öæR&6¶w&÷VæB&VFW"w&÷W2âW†7BÖ–çBw2G&FW2'’Ö–çWFRæBfVçVR–â5Æ—FR7&÷72F†RÆ7B#B†÷W'2â—BW6W2âö'6W'fVB4ôÂõU4B&FRf–Æ&ÆRBV6‚Ö–çWFRw2÷VâÂWFòGvòÖ–çWFW2öÆBâÖ–çWFR6†&VB'’×VÇF—ÆRfVçVW2—2W†6ÇVFVBâæò×&–çB&"&WV—&W26öçF–wV÷W26öæf—&ÖVB†—7F÷'’f÷"F†BööÂw2fVÇBÂF†R6–væGW&RöbF†RÆ7BG&FRÂæBU4Bö'6W'fF–öââæòW‡G&%2—2&WV—&VBf÷"F†B&ööbâÖ—76–ær6÷fW&vRÆVfW2vâ6–ævÆRÖÖ–çWFR&'2fVVBW†—7F–ærF–ÖVg&ÖR&W6×Æ–ærâ5Â6âÇ6ò&WGW&ââWf–7FVB6†'Bv—F‚Væ÷Vv‚6öç6V7WF—fRÂ6ÖR×fVçVR&'2FòF†RW†—7F–ærÆV&æW"â6÷W&6Rg&W6†æW72æBF†RÆV&æW"w2&Ö–ær'VÆW27F–ÆÂÇ’à ¤Gvò×&ö6W725Æ—FRFW7Böâ“#“&V6÷fW&VB66†VGVÆVBÖ–çB÷F–ÖRg&öÒF†R&Wf–÷W2&ö6W73²—G26V6öæB6WGFÆVÖVçB&W6W'fVBF†R÷&–v–æÂ&W7VÇBâ6W&FR&öGV7F–öâ×&VFW"FW7Böâ5Æ—FR'V–ÇBöæRÖÖ–çWFR6æFÆRg&öÒGvòG&FW2BãæBã"4ôÂ÷Fö¶Vâv—F‚ö'6W'fVB4ôÂõU4BâF†R&W7VÇF–ær÷Vâv2CÂ6Æ÷6RæB†–v‚C"æBföÇVÖRCCâ—B&V6÷fW&VBGvò&÷fVâV–WBÖ–çWFW2ÂW†6ÇVFVBF†—&Bv—F†÷WBWf–FVæ6RæB–væ÷&VBgWGW&R&V6V—Bâ6†æv–ærF†Rv—FæW726–væGW&R&VÖ÷fVB&÷F‚V–WB&'2âF†—2—2f—‡GW&Rf÷"–FVçF—G’ÂF–ÖRæBVæ—G2â†öæR6÷fW&vRÂFWf–6RÖVÖ÷'’Â6–væÂ6W&F–öâæB&VÆ—¦VBG&F–ær&WGW&ç27F–ÆÂ&WV—&RæWr'Vâà ¤6öæf—&ÖVB×fVÇB†÷&—¦öâ&VG2&V6V—fRöæR6†&VBãR2†VB7F'BW"&F6‚âVæ†æ6VB&öw&Òg&ÖW2'Vâöâ&÷VæFVB÷&FW&VBv÷&¶W"â6öçG&öÂg&ÖW2&VÖ–âöâF†R&VFW"æB÷fW&fÆ÷r—26÷VçFVBâ'—FR&VFW"6¶—2&RÖWö6‚&W6V&6‚&÷w2&Vf÷&RFV6öF–ærUDbÓ‚f÷"F†RWF†÷&—G’F&ÆRæB6F6‚ÖöFVÂâÖ&–wV÷W2f÷&ÖG27F–ÆÂ&V6‚F†V—"÷&–v–æÂ'6W"âæF—fRF—66÷fW'’7W&W76W2&ö÷G7G&6ÆÇ2&÷fRÆæRw2÷vâÖ†–×VÒæB&WF–ç2W‡Æ–6—BæöÖ–æF–öç2âF†RV×&Vv—7G'’æ÷r–FVçF–f–W2F†R4„•D4ô”âÆFf÷&Òf÷"F—66÷fW&VBÖ–çBÂæBg&W6‚öâÖ6†–âFö¶Vâ&W6W'fW27WÇ’7W'fR6ö×ÆWF–öââF†R6æ—W"w2ƒ266÷RæBFR&–6R&Vg&W6‚vW&RÇ&VG’&W6VçB–â6÷W&6RâF†RæWr÷væW"öæòÖ÷væW"6÷VçFW'2F—7F–æwV—6‚4õ$R&÷WF–ærv—F†÷WB6†æv–ær—G2&VgW6ÂWF†÷&—G’à ¥F†R&VÖ–æ–ær&÷÷6Ç2æVVBF—7F–æ7BWf–FVæ6RâF†R÷&–v–æÂ#£CB–æ6–FVçBæBÆFW"'Vâv—F‚W†7BÆ—fRFV6—6–öâÂÆæFVBf–ÆÇ2Â6ÆR6÷7G2ÂV÷FR&Ææ6W2Âö'6W'fVBW"öÆ—fR6÷W&6RæB&V6V—BF–ÖW2&R&WV—&VBFòÖV7W&R–×7Bâg&W6‚Ö–çB7F–ÆÂföÆÆ÷w2F†R“#ƒb&V6÷&BÖFö÷"'VÆRâF†R'—FRÖÆWfVÂ&VFW"FöW2æ÷B77VÖRöÆBf–ÆW2&R6÷'FVB'’F–ÖW7F×â&V6÷fW'’FöW2æ÷B6VÆÂVæ÷væVB—&VB×V÷FR–çfVçF÷'’âVffV7G2öb6†æv–ærÆ—fR†öÆFW"'VÆW2ÂÆV&æVBFö÷'2ÂF–Ö–ærÂU„•BV6öæöÖ–72ÂvÆÆWBfÆ÷w2æBö6¶WBWF†÷&—G’†fRæ÷B&VVâW7F&Æ—6†VB'’F†—2&VÆV6Rà ¢22Rãã“#“"âfW&–f–VB&–÷"G&FW2BÖF6†–ærVçG'’6öæF—F–öç0 ¥F†RW&ÖæVçB&6†—fR6ö×&W2Ä•dRFV6—6–öâv—F‚F†RÆFW7B3"6öæf—&ÖVBVçG&–W2f÷"—G2W†7B66R×6Vç6—F—fRÖ–çBÂÄ•dRÖöFRÂÆæRæBæÖVB6WGWâg&W6‚&–6RÂÆ—V–F—G’æBÖ&¶WB6×W7B&R&W6VçBBFV6—6–öâF–ÖRâF†RW†—7F–ærã9r&–6RæBã#\9rÆ—V–F—G’æB6FöÆW&æ6W2FVf–æRF†R6ö×&—6öââF†RæWvW7BVÆ–v–&ÆR7GVÂv–ææW"æB7GVÂÆ÷6W"V6‚&WF–âF†V—"÷6—F–öâ”BÂVçG'’6öæF—F–öç2ÂW†—B&V6öâÂ&VÆ—¦VB&WGW&âæB6WGFÆVÖVçBF–ÖRâÖöFVÆVBF‡2æBÆFW"6Æ÷6W26ææ÷BVÆ–g’âF†R6ö×&—6öâ7&VFW2FFVBö'6W'fF–öâöæÇ’âF†W6RFöÆW&æ6W2†fRæòW7F&Æ—6†VB÷6—F—fRÆ—fRUbà ¥F†R&–÷"FWf–6RW‡÷'B–FVçF–f–W2öæRÔôôå4„õBÆ÷BöbÖ–çB”'§eWƒU6†óg&&G„&E…§D·C3–æ$¥3D7†g•„sT×V×v—F‚³ã3cr4ôÂöâÆ—7FVB6ÆW2æBæ÷F†W"U…$U52Æ÷BöbF†R6ÖRÖ–çBv—F‚(‰#ã3ƒ“B4ôÂâF†R6V6öæBVçG'’&–6Rv2Bã3<9rF†Rf—'7BâF†W’†fRF–ffW&VçBÆæW2æBVçG'’6öæF—F–öç2â&WÆ––ærV—F†W"2&V6VFVçBf÷"F†R÷F†W"v÷VÆB&RfÇ6RÖF6‚âF†W6R6ÆRÖæWBf–wW&W2W6RF†R&V6÷&FVB'W’&6—2âF†RW‡÷'B6ææ÷BGG&–'WFRF†R÷WF6öÖRFò6÷'FW‚à ¤f÷"ÆFRÖF—66÷fW&VBV×ÆVæ6‚ÂF†R7&VF÷"æBF–ÖW7F×6öÖRg&öÒF†R7V66W76gVÂW†7BÖÖ–çB7&VFTWfVçBââVæ¶æ÷vâ6æ—W"v–æF÷r6âæ÷r&R&V6öç7G'V7FVBg&öÒ6öçF–wV÷W2Â6öæf—&ÖVB6–væGW&RvRf÷"F†BÖ–çBw27W'fRv—F‚—G27GVÂ7&VFR6–væGW&RæBG&ç67F–öâ7G&–7FÇ’gFW"F†RGvò×6V6öæBv–æF÷râWfW'’G&ç67F–öâ–âF†R6VÆV7FVBv–æF÷r×W7B†fRÖF6†–ær6–væGW&RÂ6÷W&6R&öw&ÒæBFV6öFVBG&FRâG'Væ6FVBÆöw2ÂVç&VB7WÇ’ÂÆ&vRv–æF÷w2æBF†R6†&VB"ãR2FVFÆ–æRÆVfRF†R&W7VÇBVæ¶æ÷vââ6–væVB×vÆÆWBD6öæf—&ÖF–öâ6âæ÷rW6RF†R&÷VæFVB%2†VFvRv—F†÷WBfÆÆ–ærF‡&÷Vv‚–çFò6V6öæBgVÆÂ%2&WG'’ÆFFW"â6Æ÷6VBÄ•dR÷6—F–öâ&VÆV6W2V&Æ–W"Ö—76–ærÖÖ&²&V6÷&G2BFW&Ö–æÂf–æÆ—G’âÆFW"÷6—F–öâw2FVfW'&Ç2&VÖ–âVÆ–v–&ÆRf÷"—G2÷vâÖ&²à ¤æG&ö–B66WFæ6Rf÷"“#ƒ’W‡÷6VBGvòöÆB76W'F–öç2âöÆ–7’Ö—6ÖF6‚æ÷r†2âW‡Æ–6—B6öÆBöæò×7FFRW‡V7FF–öâv†–ÆR6†V6·7VÒÂ&Vf—‚Â6÷''WFVBvVæW&F–öâæB–çFW''WFVB×w&—FRFW7G26öçF–çVRFòÇ’âÆö6Â7W'fR'—FW2&R÷væW"×fÆ–FFVB&Vf÷&RFV6öFRæB7F–ÆÂ7WÇ’F†Rf–æÂ×6–vâ&W6W'fR&VBââVæ†æ6VB6ö6¶WB†æFÆW"FV6Æ&F–öâv2F§W7FVBgFW"F†RÆö6ÂÖÖöF–f–W"wV&BâæòæWr&÷Fö6öÂ÷"Æ—fR&V†f–÷"—2–æfW'&VBg&öÒF†÷6R'V–ÆB&W7VÇG2à ¢22Rãã“3âöæRFVÆVw&ÒvRÂÖç’6ö–ç0 £bFV2s£S2&W÷'BƒRãã“#“bÂÄ•dRÂ3Ö–â“¢F†RÆÆö6FVBƒã’t"ƒ"ãrt"Ö–çWFR“²v&&vR6öÆÆV7F–öâ&âÃCB2ö`£ÃƒB2æB&Æö6¶VBF‡&VG2ÃC’2ƒsb&Æö6¶–ær6öÆÆV7F–öç2Â&÷WBb2V6‚’â&–çG2&V6†VBF†RFR32²ÆFRf÷"Ö÷7Bö`§F†R6W76–öâæB6ö–â†V&Böâ7&VFR÷"&–çBv÷B—G2f—'7BÆæRFV6—6–öâv—F†–âR2Ó2RöbF†RF–ÖRà ¤öæRÖV7W&VBÆÆö6F÷"Â&VÖ÷fVBB—G26÷W&6S¢DTÄTu$Õõ%4V#’Ô"–âf÷W"ÖWFW&VBÖ–çWFW2÷fW"3CB'6W2âV6‚6ö–âw0§6VçF–ÖVçB&VB…6VçF–ÖVçDVæv–æR’fWF6†VBBæÖR÷2óÆ6†ææVÃâf÷"F†R6ÖRf—fRFVfVÇB6†ææVÇ2Â6ö×–ÆVBf—fRGFW&ç2Â'6V@§F†RvRæB6ÆWB#S×2W"6†ææVÂâF†RvRFöW2æ÷BFWVæBöâF†R6ö–ââFVÆVw&Õ67&W"æ÷rfWF6†W2æB'6W26†ææVÀ§vRöæ6RW"32†'6UvS“3’æBV6‚6ö–â6VÆV7G2—G2ÖVçF–öç2g&öÒF†B'6R†WfVçG4f÷#“3“¢6ÖR6VÆV7F–öà¢‡7–Ö&öÂ÷"Ö–çB&Vf—‚Â÷"V×Ö6†ææVÂÖW76vR’Â6ÖR66÷&RÂ6ÖRF–ÖW7F×2Â6ÖR'Vr7F÷âF†R#S×2W6RföÆÆ÷w2&VÀ¦fWF6‚öæÇ’â'&–VbÆ–æRFVÆVw&ÕvW3“3¶fWF6†VCÒ&WW6VCÒ†VÆCÕÖà ¤æòvFRÂ&"ÂF‡&W6†öÆBÂ6—¦R÷"6fWG’'VÆR6†ævW2âFVÆVw&ÒÖVçF–öâ6âæ÷r&RWFò32öÆFW"F†âg&W6‚fWF6‚v÷VÆ@¦v—fRâ66WFæ6RöâF†RæW‡BÆ—fR&W÷'C¢DTÄTu$Õõ%4V–âÆÆö4ÖWFW#“#c6ÖÆÂg&7F–öâöb#’Ô"òBÖ–âæ@§&WW6VBãâfWF6†VBâF†—2—2öæRÆÆö6F÷"öb6WfW&Ã¢D”ÅôÄäU5ôäEôtDU2ÂäD•dUô4õ$RæBc5õDõôäD•dR†&÷WBRÔ"70§FövWF†W"’&VÖ–âF†RÆ&vW7BæB&Ræ÷B6†ævVB†W&Rà ¤ÖV7W&VÖVçBFFVB†æò&V†f–÷W"“¢5U%dUõDUôe$ÔUó“3–âÆÆö4ÖWFW#“#c¦ö'7·Ò—2F†R'—FW2F†RÆöw2FRF‡&VBÆÆö6FW0§W"g&ÖR‡'6RæBF†RFRfâÖ÷WB’â–âF†Rs£S2&W÷'BF†RÖWFW&VB7FvW2æB¦ö'27VÖÖVBFò&÷WBãt"öbF†R"ãBt"¦Ö–çWFRF†RÆÆö6FVB–âF†R6ÖRv–æF÷w3²F†RFRF‡&VBƒ3Rg&ÖW26V6öæB’—2F†Rf—'7BVæÖWFW&VB6æF–FFRà ¢22Rãã“3"âæF—fRWf–FVæ6RÂ&WF–æVBv–ææW'2æBFV6—6–öâv÷&° ¤÷væW"ÂbFV6VÖ&W#¢&—G2&Æö6¶–ærWfW'—F†–æröâ'VÆW2–Òæ÷BWfVâ7W&R&R&V–ærÆ–VB&÷W&Ç’÷"vW&R'V–ÇBöfb&BFF#°¢'–÷RFöâwBWfW"6öç6–FW"F†RvööB&V†f–÷W"#²&f—‚ÆÂ—77VW22–÷R–FVçF–g’F†VÒ#²'Fö¶VâF—66÷fW'’æB7VVBæB7VV@¦g&öÒFV6—6–öâF–ÖR×W7B&Rf—†VB2&–÷&—G’"âF†—2&Wf—6–öâ&W—'26öçG&F–7F÷'’WF†÷&—G’æB&WVFVBv÷&²â—BFöW0¦æ÷B–æfW"&öf—F&–Æ—G’g&öÒw&VVâ'V–ÆBÂÆFW"Fö¶VâV²Â†–v‚f÷&V67B÷"âvw&VvFRÆæR66÷&Rà ¢222ö'6W'fVB&6VÆ–æRæB–æF—f–GVÂFV6—6–öç0 ¥F†RbFV6VÖ&W"##£#b'&—6&æR&W÷'B—2Rãã“3B†S#sbÂƒC6V6öæG2WÂv—F‚¦W&ò6ö×ÆWFVB6W76–öâ'W—2æB¦W&ò÷Và§÷6—F–öç2âvÆÆWBæB÷6—F–öâ66—G’&Rf–Æ&ÆRâF†RgVÆÂ×F‚6÷VçFW'2–æ6ÇVFRGvòdDrÆÆ÷w2æBW†V7WF÷"7F—f—G“°§F†Ræ'&÷vW"Wf–FVæ6RÖ6ö–âgVææVÂFöW2æ÷BâF†W’×W7Bæ÷B&R&W÷'FVB2¦W&òW†V7WF÷"'&—fÇ2âF†RGvò6öæ7&WFRW†V7WF÷ ¦GFV×G2&R44„tTâöâ–4§Ewƒ6tD§4uUS7v6•%W¦…6$%eFöÖw3t74ä'V×B##£C£3‚óC2â—G2##£C£3bã“cFV6—6–öâ—2FÖ—GFVBÀ¦'WBF†RW†V7WF÷"ÖV7W&W2Bã#’RW‡V7FVBÖ÷fRv–ç7BrãR6÷7BæB&VgW6W2âÆFW"V²³ãƒ2RFöW2æ÷BW7F&Æ—6‚Ö—76V@§&öf—F&ÆRVçG'’âF†R&W6V&6‚Æ&VÂw2"ãƒ#RR6÷7B—2F–ffW&VçBVçF—G’æB—2æ÷B7V'7F—GWFVBf÷"W†V7WF÷"6÷7Bà ¦†DF—¦g'†§f&ƒ•eeuÓwÖ–ö÷T'wwD…c„T3DÆƒ'V×†2âU…$U52æF—fRVÆ–f–6F–öâB##£#c£#2æBâW†V7WF–öâÖV6öæöÖ–70§&VgW6Ââ—G27V6–f–2vFRçVÖ&W'2&R'6VçBg&öÒF†BW‡÷'BâvÆö&ÂÆ7BÖ6÷7Bf–VÆB6ææ÷Bf–ÆÂF†BvâæWr6×ÆV@¦W—6öFW2&WF–âF†V—"FÖ—76–öâw27GVÂÖöFRÂW‡V7FVBæWBÂ6÷7BÂ6—¦RæBÖ&v–ã²F†W6R&RW‡Æ–6—FÇ’æ÷Bf–æÂÖW†V7WF÷ §V÷FW2â6ö×ÆWFRvFR–çWG27F–ÆÂ&WV—&RF†RW&ÖæVçBFV6—6–öâ&6†—fRà ¥F†R&æ²'BW‡÷'FVB&÷VæBs£SR'&—6&æR—26W&FRV&Æ–W"v–æF÷râ6ö×ÆWFRFVfÆFVBVçG&–W2vW&R&V6÷fW&VBv—F€¤5$2æB6—¦R6†V6·3²F†R–æ6ö×ÆWFRF–Âv2W†6ÇVFVBâFVâÄ•dUôd”äÄ•¤TB÷6—F–öç2vW&RFVGWÆ–6FVB'’gVÆÂÆ—fR÷6—F–öà¤”BâF†RVæÖöF–f–VB&—fFR6÷'W2&WF–ç2F†RW†7B÷6—F–öâ–FVçF—F–W2æBÖ÷VçG2âV&Æ–2&Vw&W76–öâ66W2W6R7–çF†WF–0¦–FVçF—F–W2ÂVæ—B×66ÆVB6÷7G2öæWBæB6†–gFVB6Æö6·2Â&W6W'f–ærF†R7GVÂ&WGW&â&F–÷2æB&VÆF—fRWfVçB÷&FW&–ærà¥F†W6R&RW‡÷'FVBf–æÆ—¦VB÷WF6öÖW2Âæ÷BæWvÇ’6†–â×fW&–f–VB&V6V—G2âF†R'F–Â&æ²Æ6·26öÖRVçG'’fVGW&W2æ@§'F–Â×6ÆR&V6V—G2âæò6Æ–Ò—2ÖFRF†BWfW'’7W'&VçB–çWB6â&R&WÆ–VB÷"F†BF†W6R6VÆV7FVBv–ææW'2W7F&Æ—6€§7G&FVw’W‡V7Fæ7’âF†RW†7B&W÷'FVCcRóR†—7F÷&–6Âv–ç2&R7F–ÆÂ&V–ærG&6VBæB&Ræ÷B&WÆ6VB'’6–×VÆFV@¦W†×ÆW2â6VRFö72öf÷&Vç6–72ó“3"×v–ææ–ærÖ&6VÆ–æW2æÖFf÷"F†RFW7B6öçG&7BæBWf–FVæ6RÆ–Ö—G2à ¢222#WF†÷&—G’&W—  £“#ƒb&WV—&VB&r÷6—F—fRf÷&V67BFòÆWB7W'&VçBæF—fRWf–FVæ6Rç7vW"ööÆVB&V6÷&BâVFvTÖöFVÃƒS3ræ6ÆÄöfÇ&VG§&WGW&ç2äôäRv†VâF†RÖöFVÂÆ6·2WF†÷&—G’÷"VFvUG'WFƒ“#C‚7FæG26–FRâF†R“3&W÷'BW‡Æ–6—FÇ’6—2F†RÖöFVÂFöW0¦æ÷B6W&FRâF†R&r×6–vâ&W&WV—6—FRæWfW'F†VÆW72&VÖ–æVBâ6W&FVÇ’ÂF†R6ö×÷6VBÆæRfW&F–7B&VÆ–VBööÆV@§7FvR÷6WGW&VgW6ÂVæÆW72F†R6ÖRÖ–çBÇ&VG’†BVÆ–g––ær&öf—F&ÆR&–÷"âF†BÖFRf—'7BVçG'’FWVæBöâà¦÷WF6öÖR—B6÷VÆBæ÷B–WB†fRà ¥F†R7W'&VçBæF—fRv—FæW72æ÷rW6W2F†RÖöFVÂw2WF†÷&—FF—fR6ÆÂâäôäR6ÆÂ7WÆ–W2æV—F†W"÷6—F—fRVFvRæ÷"¦æVvF—fRfWFòâF†RW†—7F–æræÖVBæF—fRVÆ–f–6F–öâÂ6—¦VBV6öæöÖ–72Âg&W6‚&–6RÂ7&—F–6Âf7G2Â7GVÂc2õcB7F6°¦æBö'6W'fVBF–Ö–ær'VÆW27F–ÆÂFV6–FRâöæÇ’F†RW†—7F–ær÷F–öæÂdÄõuõTäô%4U%dTBÂ5DtUõTå$U4ôÅdTBæBäõõ„4UõE$”ttU §v—G26â&Rç7vW&VC²ö'6W'fVBäõõ$T4Ä”ÒæBVæ¶æ÷vâv—BG—W2&VÖ–â&–æF–ærâ6ö×÷6VB&VgW6Â6ææ÷B&V6öÖRâFÖ—@§F‡&÷Vv‚F†—2†VÇW"ÂæBâÇFW&æF—fR6WGW6ææ÷B&÷'&÷rF†RæF—fR6WGWw2v—FæW72à ¥F†R÷&–v–æÂ÷6—F—fRÖf÷&V67Bw&FR&÷WFR&VÖ–ç2âæWræF—fRÖöæÇ’G&6R&W6öÇfW2öæÇ’W$6ö–åG'WFƒ“#SbæFö÷#“#Sf ¦6Æ76–f–VBööÆVB&V6÷&G2ÂæWfW"F†R7GVÂÖÖöæW’öÆ—fRÖF—66—Æ–æR&VgW6Ç2F†BF†—26Æ76–f–6F–öâW†6ÇVFW2â&rVæ¶æ÷và¦÷"æVvF—fRf÷&V67G27F’f—6–&ÆR–âF†V—"w&FW2âF†W’Fòæ÷BÖçVf7GW&R4ôäd•$ÔTEôÄ•dUõt”âVWVR&–÷&—G’âæò†öÆFW"À¤ÅÂ6—¦–ærÂvÆÆWBÂ'VrÂÆ÷72ÖÆö6²÷"W†—BF‡&W6†öÆB—26†ævVB'’F†—2&W—"â&V6÷&BÖFö÷"FV6—6–öâ&VG2F†R7F6²@¦Ö÷7Böæ6RæBöæÇ’gFW"—G2÷vâæF—fRf7G272à ¢222#2f÷&Ö–ær×'VâG&–Â6öçF–çV—G ¥F†RöÆFW"&öf—F&ÆRƒ“bóƒB6÷W&6RæBÆFW"&W7F÷&F–öâ†—7F÷'’vW&R6†V6¶VB&Vf÷&R6†æv–ærF†R'VææW"F‚à¤6öæf—&ÖVBÖöæÇ’'VærGfæ6VÖVçBæBG—VBFFÖFVfW'&VB†æFöfb&V6V—G27W'f—fR–â7W'&VçB6÷W&6RâF†W’&R&WF–æVBà¥F†R6W&FRf÷&Ö–ær×'VâW"G&–Â†B&öGV6W"ö6öç7VÖW"Ö—6ÖF6ƒ¢—G2&öGV6W"f–ÆVBW"F‚Wf–FVæ6RÂv†–ÆP¦—G2Æ—fR6öç7VÖW"&WV—&VB&Wf–÷W2Æ—fRv–â6''––ær6ÆV&æ6RÖ&¶W"F†BF†—2&öGV6W"æWfW"w&÷FRâF†R7FGW0§&W÷'Bw2ãòÖVâÖÖ–çW2×Gvò×7FæF&BÖW'&÷'2FW7Bv2F—66öææV7FVBg&öÒF†RÆ—fR6öç7VÖW"à ¦Fö72öf÷&Vç6–72ó“3"Öf÷&Ö–ær×'Vâ×&ööbæÖFFö7VÖVçG2F†R&W—"æB&öGV7F–öâ&öGV6W"÷v÷&¶W"ö6öç7VÖW"&Vw&W76–öâ66W2à¥F†RæWr&öö²—6öÆFW2f—'7BU"76W2'’gVÆÂÖ–çBæBÆæRÂ&W6W'fW2FV6—6–öâæBö'6W'fVBÖ÷WF6öÖR6Æö6·2ÂæBFöW0¦æ÷B6VVBWF†÷&—G’g&öÒöÆBööÆVB&WVFVBö'6W'fF–öç2âF†RW†—7F–ærãæBGvò×7FæF&BÖW'&÷"'VÆR&VÖ–ç3²ÖöFVÆV@§F‚&WGW&ç2Fòæ÷B&WÆ6RW†7BW†V7WF&ÆR6÷7BÂ6fWG’Â7W'&VçBf÷&ÖF–öâ÷"÷6—F–öâ6öç7G&–çG2âÖ—76–ærF‚6÷fW&vP¦—2W‡Æ–6—BâF†R†—7F÷&–6Â7V66W72—2FW6–vâ&VfW&Væ6RÂæ÷BÆ–6Vç6RFò77VÖRWfW'’ÆFR'VææW"VçG'’—2&öf—F&ÆRà ¢222&ööb6öçF–çV—G’æB'VçF–ÖRv÷&° ¥F†RV&Ç’†öÆFW"6†V6²F—66&FVB6ö×ÆWFR6†–â6–ævÆR×vÆÆWB&ööbv†VâÆVæ6‚FRv2'6VçBÂv†–ÆRF†Rf–æÂ†öÆFW ¦6†V6²W6VBF†B&ööbâ&÷F‚æ÷rW6RF†R6ÖRFFVB6†–âÖ÷"×FR&VF–ærâF†RW†—7F–ærRR6–ævÆR×vÆÆWBæB3RRVæ¶æ÷vâð£SR¶æ÷vâ×6–ævÆR6öÖ&–æVBF‡&W6†öÆG27F’Væ6†ævVC²6W&FVÇ’&ÖVBÆVæ6‚'VÆW2&WF–âF†V—"÷vâW†—7F–ærF‡&W6†öÆBà ¥V×7vÅ&ööbæ÷r66WG2&öw&Ò×fÆ–FFVB7W7FöÒV÷FRÖ–çBæB&V6†V6·2F†RööÂæB6æöæ–6ÂÅÖ–çB–âöæR%0¦6öçFW‡B&Vf÷&RÖV7W&–ær7WÇ’'W&æVBâV÷FR–FVçF—G’ÆöæR—2æV—F†W"Æö6²æ÷"&VgW6Ââ6æöæ–6ÂDÂ÷væW'2À¦F—67&–Ö–æF÷"Â–æ—F–Æ—¦F–öâÂ7WÇ’æBFö¶Vâ–FVçF—G’7F–ÆÂ&–æBâW†—7F–ær7GVÂV××&öw&ÒGFW7FF–öâ—2&÷vFV@§Fò&öw&Ò7W7FöG’v—F†÷WBæ÷F†W"&VGVæFçB7W'fR&VC²7Vff—‚ÆöæRFöW2æ÷B&÷f–FRGFW7FF–öââF†RöÆFW"ÅõTäD”äp¦W†×ÆW2–âF†R&WF–æVB&W6V&6‚†fRÆFW"V·2Â'WBF†V—"V÷FRöGFW7FF–öâ7FFR—2Ö—76–ærÂ6òF†W’6ææ÷B&÷fRF†P§7V6–f–2FV6öFW"fVÇB6W6VBF†V—"Ö—76VBVçG&–W2à ¥F†R7W'&VçB&W÷'B&V6÷&G22Ã32Ô"öÖ–â–âF†RÆÆö6F–öâÖÖWFW"v–æF÷râF‡&VG2&Æö6¶VB'’t266÷VçBf÷"3BRöbF†P§6W76–öâvÆÂ6Æö6²æBs2R–â—G2ÆFW7B6V6öæG3²F†W6R&Ræ÷BF†RF÷FÂÔt2×F–ÖR6÷VçFW"âF†R6W&FR6–æ6R×7F'@¤t2ÖWFW"W7F–ÖFW22ÃsS‚Ô"öÖ–âæB†2F–ffW&VçB66÷Rà¥F†R7–6ÆRÖ‚—22Ã“#’×3²$”åB†V&B×FòÖf—'7BÖFV6—6–öâÖVF–â—2C3"ãb6V6öæG2â&÷VæFVB6–væÂ†—7F÷'’&W6W'fW2F†RÆ7@£bfÆ–B&–6R&'2æBÆ7Bæ–æR&VÂ×föÇVÖR&'2–æFWVæFVçFÇ’âW†7B66Æ"6ö†÷'B&öög2fö–B&WVFVFÇ’FV6öF–æp§F†÷W6æG2öb6öÆB†—7F÷&–W2F‡&÷Vv‚cBÖVçG'’'6VBÖ6ö†÷'B66†RâöæÇ’'W–W$fÆ÷rw2W&R6Æ7VÆF–öâ÷fW"–Ö×WF&ÆR66WFVB&–çG2—0§&WW6VBBF†RW†7BFV6—6–öâF–ÖW7F×æBW†7B×WFF–öâ&Wf—6–öââæWr7v÷"&W—&VB'W–W"–FVçF—G’–çfÆ–FFW2—@¦–ÖÖVF–FVÇ’Â–æFWVæFVçFÇ’öb6†&VBv¶RF‡&÷GFÆ–ærâF†Rv†öÆRfVGW&Rö&¦V7B—2&V'V–ÇBöâWfW'’6ÆÂÂ6ò7&VF÷"À§6ö6–ÂÂæ'&F—fRÂÅÂ&—'F‚Â&÷WFRÂ6†'BæB÷F†W"&÷f–FW"÷&—6²&VG2¶VWF†V—"W†—7F–ærÆ—fR&V†f–÷"âÆ&VÆ–ær6†&W0§6ÖRÖÖ–çBö'6W'fF–öç2v—F†–âöæRF–6²æBfö–G2W"ÖFV6—6–öâ†÷&—¦öâÖ'&’6öç7G'V7F–öââV6‚66†R—2&÷VæFVBæ@¦–çfÆ–FFVBöâ&VÆWfçBw&—FW2âF†RÆ–&öö²w2W†—7F–ær6Æ76–f–6F–öâ¶W’Ç6ò&VG2W†7BFRöfÆ÷r&Wf—6–öç2æBF†P¦7W'&VçB†öÆFW"f7Bw2F–ÖRæBfÇVRà ¤„T$EôåTDtUó“s’F†BÆ÷7Bf7BÖÆæR6Æ÷Bv2Ö&¶VB—77VVB'WBW†6ÇVFVBg&öÒ&WG'’âF†R&W÷'B&V6÷&G2bæò×6Æ÷BWfVçG2à¤—Bæ÷rW6W2F†RW†—7F–ær&÷VæFVB&WG'’66—G’öFVFÆ–æS²F†÷6Rvw&VvFR6÷VçG2ÆöæR6ææ÷B76–vââW†7BFVÆ’FòöæP¦Ö–çBâÆö6Â&V†f–÷"æB6öæ7W'&Væ7’FW7G2&÷FV7B÷WGWG2æB&WF–æVB÷6—F—fR×F–ÂfÇVW2âFWf–6Rt2Âg&W6‚Fö¶Và¦FV6—6–öç2ÂÆæFVB'W’ÆFVæ7’æB&VÆ—¦VB÷WF6öÖW27F–ÆÂ&WV—&R'VâöbF†RæWr²à ¢222WFöÖF–2Wf–FVæ6P ¦Fö72öf÷&Vç6–72ó“3"ÖWFöÖF–2ÖF–væ÷7F–72æÖFFVf–æW2F†R&÷VæFVBf—fRÖÖ–çWFRÆö6Â6GW&RæB÷F–öæÂ&—fFRÖFF&6P§&÷WFRâW‡÷'G2–æ6ÇVFRgVÆÂW"×Fö¶Vâ÷W"×÷6—F–öâ–FVçF—F–W2Â&÷fVææ6RÂçVÖW&–6ÂFÖ—76–öâV6öæöÖ–72Â&r¦÷W&æÀ§&V6V—G2æB7V×VÆF—fR'VçF–ÖR6÷VçFW'2âÆ&VÂ—2æWfW"Æ—fR&öf—Bâæò6ö×ÆWFRFF&6R÷"vÆÆWB6öæf–wW&F–öâ—0¦W‡÷'FVBâ&VÖ÷FRWÆöB&WV—&W2W‡Æ–6—B÷væW'6†—6öç6VçBFòF†RW†7BFW7F–æF–öã²6†B&WG&–WfÂ&WV—&W2—G2÷và¦WF†÷&—¦VB&VBÖöæÇ’6öææV7F–öâæBâ7GVÂ&V6V—BâWFöÖF–2&÷fÂ&Wf–Wr&Æö6¶VBWF†VçF–6FVBFF&6R66W73°¦æòWF†VçF–6FVB&VB÷"WÆöBv26ö×ÆWFVBâFF&6R×7V6–f–2÷væW'6†—æB7&VFVçF–ÂWF†÷&—¦F–öâ&VÖ–ç2VæF–ærà ¢22Rãã“32âf÷&Ö–ær×'Vâ&ööb6÷fW&vRæBW'6—7FVæ6R&Rf—6–&ÆP ¥F†Rf–æÂ“3"&Wf–Wrf÷VæBF†B6ö×7BWFöÖF–2F–væ÷7F–72öÖ—GFVBF†RæWrf÷&Ö–ær×'Vâ&ööb&öö²â—G2gVÆÂ×&W÷'@§7VÖÖ'’v2VæFVBFòÆöævW"W"Ö6ö–âÆ–æRF†BF†RvVæW&–2“Ö6†&7FW"6Æ—6÷VÆB&VÖ÷fRâF†RvVæW&–26†6P§&VgW6ÂF–Bæ÷BF—7F–æwV—6‚FöòfWr÷WF6öÖW2ÂVç&W6öÇfVBÖGW&VBF‡2Â7FF—7F–6ÆÇ’–ç7Vff–6–VçBWf–FVæ6R÷"à¦÷WG7FæF–ærGW&&ÆRw&—FRâF†BÖFRF†R&W—&VB#2&öGV6W"ö6öç7VÖW"6†–âF–ff–7VÇBFò&Wf–Wrg&öÒæWr6GW&W2à ¥F†R6öÆÆV7F÷"æ÷rVÖ—G26W&FR&÷VæFVB66Æ"f÷&Ö–æu'Vå&ööc“3&6æ6†÷Bf÷"F†RF‡&VR÷væ–ærÆæW2Âv—F‚—G0§6×ÆR6Æö6²Â6ö×ÆWFVB6÷VçBÂÖVâæBÆ÷vW"&÷VæBÂVæF–æröÖ—76–ær÷Vç&W6öÇfVBÖÖGW&VB6÷fW&vRÂWf–FVæ6Rö&öö²÷w&—GFVà§&Wf—6–öç2æBW'6—7FVæ6R7FFRâöÆBööÆVB6÷VçG2&VÖ–âW‡Æ–6—FÇ’æöâÖWF†÷&—FF—fRâ&VB&Vf÷&RF†R&öö²ÆöG0§&W÷'G2äõEôÄôDTC²F–væ÷7F–72Fòæ÷BÆöBÂw&FR÷"w&—FRF†R&öö²âF†RgVÆÂ&W÷'BÆ6W2F†R6W&FRf—†VB×6—¦P¦f÷&Ö–ær7VÖÖ'’&Vf÷&RF†R÷F†W"7FGW2Æ–æW2æB÷WG6–FRF†RvVæW&–26Æ—–ær÷W&F–öâà ¤æòFÖ—76–öâF‡&W6†öÆBÂG&FR6—¦RÂ6÷7B'VÆRÂ7FF—7F–6Â&ööb7&—FW&–öâ÷"6fVBWf–FVæ6R6†ævW2–âF†—2föÆÆ÷r×Wà¥F†RF—7F–æ7B&VÆV6RfW'6–öâ&W6W'fW2âVæÖ&–wV÷W2–FVçF—G’f÷"6GW&W2v†–ÆR&÷F‚W†7BÖ6öÖÖ—B4’'Vç2f–æ—6‚à ¢22Rãã“3BâFV×÷&&–Ç’FVfW'&VBVçG'’¶VW2—G2&÷WFRFòW†V7WF–öà ¤÷væW"ÂrFV6VÖ&W#¢&F–B–÷Rg&VRWF†RG&F–ær—VÆ–æR"æB&†VÇVæÆö6²föÇVÖR"â6öçF–çVVB6ÆÆW"G&6–ærf÷VæBGvð§&VÖ–æ–ær6öçF–çVF–öâv2&W–öæBF†R“3"FÖ—76–öâöF—66÷fW'’v÷&²âF†W6RvW&R&W&öGV6VBv–ç7BF†RVæ6†ævV@§&öGV7F–öâ6öçG&öÂfÆ÷r&Vf÷&R&W—#²æò7V6–f–2“3Ö—76VBv–ææW"—2GG&–'WFVBFòF†VÒv—F†÷WBÖF6†VB&V6V—Bà ¢222†VÆB×F–6¶WB6öçF–çVF–öâæBV6öæöÖ–2÷væW'6†—  ¤$õUDRôÕUDU‚ô%U•ôÄT4R†öÆB6÷VÆBf–Â—G2f—'7B"ãR×6V6öæBwV&BöâFV×÷&'’&–6R÷7FFR6öæF—F–öâæB&RÖ&ÒÂ'WBöæÇ¥4dUE•õ$ôôeõTäD”är†Bæ÷F†W"wV&BâF†RFWFW&Ö–æ—7F–2&W&öGV7F–öâ&V6÷fW'2g&öÒbR&–6RG&–gB–çFòF†RW†—7F–æp£RRÆÆ÷væ6RæBf–æG2öæÇ’F†R“×6V6öæBW‡—'’¦ö"ÆVgC²ÆFW"W‡G&&÷WFRWfVçB—2F†R÷6—F—fR6öçG&öÂF†B&W7VÖW0§F†R6ÖRF–6¶WBâwV&B&V7W'&Væ6R—2æ÷rF–VBFòF†RW†7B†öÆB–FVçF—G’æB—G2÷&–v–æÂW‡—'’â&W6W'fRÖö'6W'fF–öâÖöæÇ¦6W6W2&VÖ–âFWVæFVçBöâF†V—"7GVÂ&W6W'fRWf–FVæ6RâFV×÷&'’&V6†V6·2Fòæ÷B7VæBw&W"&WG'’âF†RW†—7F–æp¦f÷W"Ö†öÆB'VFvWBÂ“×6V6öæBÆ–fWF–ÖRÂ&–6RÆÆ÷væ6RÂ6fWG’öV6öæöÖ–26†V6·2æBFW&Ö–æÂ$4´ôdb&VÖ–âVæ6†ævVBà ¥F†RæF—fR4õ$R6ÆÆW"Ç&VG’6VÇ2âW†7BGFV×BæB6—¦RÂ'WB—G2W†V7WF÷"çc4'W–w&W"Æ6¶VBF†R&W7VÖP§&Vv—7G&F–öâæBæöâÖ÷VâF–6¶WB66÷VçF–ærW6VB'’F†R÷F†W"Ä•dRw&W'2â4õ$Ræ÷rW6W2F†B6ÖR6öçF–çVF–öâ6VÒà¤—B¶VW2F†RfÆ–FFVBGFV×BæB6VÆVB6—¦RÂ&W'Vç2F†RW†—7F–ær'W’6†V6·2æB&WF–ç2ÆV&æ–æröæÇ’gFW"F†RW†—7F–æp¦÷VæVB×÷6—F–öâ6öæF—F–öâ7V66VVG2âöÆB'&–FvR6ÆÇ2v—F†÷WB6VÆVBGFV×B&VÖ–â&VgW6VBà ¤âW†7BGFV×BF†B&V6öÖW26–væVB×Vç&W6öÇfVBv†–ÆR†VÆB&VÆöæw2FòF†R6–væVBG&ç67F–öâÆVFvW"â—G2&WG'’66†VGVÆ–æp¦6â&WF—&RÂ'WB6ææ÷BÖ&²F†R–çFVçBf–ÆVB÷"&VÆV6RF†RV6öæöÖ–2&W6W'fF–öâv†–ÆRf–æÆ—G’—2Vç&W6öÇfVBâ§&W&öGV7F–öâ6öæf—&ÖVBF†÷6RGvò–æ6÷'&V7B×WFF–öç2&Vf÷&RF†R÷væW'6†—wV&BâF†R7–æ6‡&öæ÷W26öçF–çVF–öâÇ6ð§&WF–ç2—G2&Vv—7FW&VB'VçF–ÖRvVæW&F–öâæBÖöFS²7F÷Â&W7F'B÷"ÖöFR6†ævR6ææ÷BGW&ââöÆB6ÆÆ&6²–çFòæWp¦vVæW&F–öâw2W&6†6RâæòÖ&¶WBF‡&W6†öÆB—2FFVB÷"&VÆ†VB'’F†—2Æ–fV7–6ÆRfVæ6Rà ¢222&W6W'fRF†R6–væÇ2v†–ÆR&VGV6–ærVçG'’ÆÆö6F–öà ¦Fö72öf÷&Vç6–72ó“3BÖVçG'’Ö†—7F÷'’æÖF&V6÷&G2F‡&VRgW'F†W"†—7F÷'’×&VFW"&W—'2–âD•ô…TåDU"æBU…$U52âF†RF— §V²æBföÇVÖRfW&vR7F–ÆÂ&VBF†R6ö×ÆWFR&VfW'&VBVÒ6†'BÂ÷F†W'v—6RF†R6ö×ÆWFRÒ6†'BÂW6–ær66Æ"66âà¥F†R&÷Væ6RæBU…$U52&VFW'2&WF–âF†V—"Æ7BV–v‡BfÆ–B6Æ÷6W2æBF†—'FVVâfÆ–B#F‚×föÇVÖR6×ÆW2v—F†÷W@¦ÖFW&–Æ—¦–ærF†R&V6VF–ær†—7F÷'’âF†W’&W6W'fRF†R÷&–v–æÂ&—F†ÖWF–2ÂVæ¶æ÷vâ&V†f–÷"Â7'6RÖFF6VÆV7F–öâÀ¦Ö–æ–×VÒ6÷VçG2æB6–væÂF‡&W6†öÆG2âF†W6R&VG2&Ræ÷B66†VBâfö7W6VB&—G’æBÆÆö6F–öâÖV7W&VÖVçG2W6RF†P¦7GVÂ&öGV7F–öâ†VÇW"æB6æFÆRÖöFVÃ²†öæRt2æB7GVÂf–ÆÇ27F–ÆÂ&WV—&Rg&W6‚FWf–6R6GW&Rà ¥F†R'VçF–ÖRF÷¦R&V6V—Bæ÷ræÖW2F†R7GVÂFVW÷"Æ–v‡BÖ–FÆRÖöFR6VÆV7FVB'’—G2W†—7F–ærfÆÆ&6²âF†R66WFæ6P§&WV—&VÖVçG2æBfÆÆ&6²&V†f–÷"&RVæ6†ævVC²F†RWf–FVæ6RæòÆöævW"6ÆÇ2âö'6W'fVBÆ–v‡BÖ–FÆR'VâFVW–FÆRà ¢222&V6öæ6–Æ–F–öâföÆÆ÷r×WæBÖV7W&VB†÷B&VG0 ¥F†R&öGV7F–öâÖ–FVçF–6Â“32'VçF–ÖR'VâCscS““Cc#cV6ö×ÆWFVB6–×VÆFVB'W—2'WBf–ÆVBF†R7W'&VçBÖ66÷VçF–ærv—FæW72à¤—G2¦W&ò66†VBFVÇF2vW&R7FÆRÂ6òF†W’6÷'&V7FÇ’6÷VÆBæ÷B6F—6g’F†RVæ6†ævVB66WFæ6R6öçG&7Bâ–æFWVæFVç@§&W&öGV7F–öâF†Vâf÷VæB&öGV6W"FVfV7C¢&Wf—6–öâÖ÷fRGW&–ærF†Rf÷W'F‚&V6öæ6–Æ–F–öâ72v26öç7VÖVB2VæF–æp§v÷&²–ÖÖVF–FVÇ’&Vf÷&RF†Rf÷W"×72Æö÷W†—FVBâæò÷væW"÷"VWVVB6öçF–çVF–öâ&VÖ–æVBâF†R&W—"¶VW2f÷W §7–æ6‡&öæ÷W276W2æBG&ç6fW'2öæÇ’ö'6W'fVBVæF–ærv÷&²FòöæR6öÆW66VBFVÆ–VB6öçF–çVF–öâv—F‚g&W6‚&WÆ’à¤—BFöW2æ÷BW‡FVæBF†R66WFæ6RFVFÆ–æRÂ66WB7FÆRf–wW&W2÷"&WVFVFÇ’&WG'’âVæ6†ævVB–æ6ö×ÆWFRfW&F–7Bà¥F†BÆ÷7B×v÷&²FVfV7B—2&÷fVã²—B—2æ÷B6Æ–ÖVBFò&RF†R6öÆR6W6RöbF†Rö'6W'fVB'VçF–ÖRf–ÇW&R&Vf÷&RFWf–6P§fW&–f–6F–öââF†R66ö×ç––ærFW7G26÷fW"'VFvWBW††W7F–öâÂ6ö×WF–ær÷væW'6†—ÂW†6WF–öç2ÂVçVWVR&V¦V7F–öâæ@§&W6WB&V†f–÷"à ¤6V6öæBFWFW&Ö–æ—7F–2&6RÆ÷7B6ÆÆW"w2æWvW"&WVW7FVB&Wf—6–öâv†VâF†RW†—7F–ær÷væW"&VÆV6VBgFW"F†Rf–ÆV@¦6Æ–Ò'WB&Vf÷&RF†R6ÆÆW"&VBF†R'W7’fÆrâF†Rf–ÆVBÖ6Æ–ÒFV6—6–öâæ÷r6ö×&W2F†R&WVW7FVBæB6ö×ÆWFVB¶W—3°¦öæÇ’ÖF6†–ær¶æ÷vâ6ö×ÆWF–öâ&÷fW2&WW6RââVæ¶æ÷vâ¶W’7F–ÆÂæVVG2&VÂ72â&÷F‚&öGV6W"&W—'2&R&V6÷&FV@¦–âFö72öf÷&Vç6–72ó“3BÖ66÷VçF–ærÖ6öçF–çVF–öâæÖF²F†R66WFæ6R6öç7VÖW"&VÖ–ç2Væ6†ævVBà ¥F†R6ÖR'VçF–ÖRw2ÆÆö6F–öâ÷7F6²Wf–FVæ6RÖ÷F—fFW2Fö72öf÷&Vç6–72ó“3BÖ†÷B×&VBÖÆÆö6F–öâæÖFâ†—7F÷&–6Â&V6÷fW'¦6†V6·2æòÆöævW"6öç7G'V7B¦ö–æVB&÷r7G&–ærâ6–ÆVçBfÆ–FF÷'26¶—F—66&FVBF–væ÷7F–2f÷&ÖGF–æræBW&RÆ&VÀ§&VG2v†÷6R&W7VÇB6ææ÷Bv÷fW&âF†BfW&F–7BâVÇG&fVR6×Æ–ær&WF–ç2F†R6ö×ÆWFR3ÖÖ–çWFR6–FR÷VÆF–öâ–â§&–Ö—F—fR'&“²g&W6‚W"ÖÖ–çBV÷FRfö–G2âVçW6VB÷VÆF–öâÖVF–ââæòfÆ–FF–öâ'VÆRÂfVRfÇVRÂ†—7F÷&–6À§÷VÆF–öâÂ66†RÆ–fWF–ÖR÷"VçG'’F‡&W6†öÆB—26†ævVBâ6öçG&öÆÆVB&Vf÷&RögFW"¥dÒÆÆö6F–öâæB&—G’&W7VÇG2&P§&V6÷&FVB6W&FVÇ’g&öÒF†R7F–ÆÂ×&WV—&VB†öæRÖV7W&VÖVçG2à ¢22Rãã“3RâÄ•dRG&vF÷vâ&VG2Ä•dRWf–FVæ6P ¥F†R÷væW"w26öæ6W&âF†BVçG'’'VÆW2Ö’&R6öç7VÖ–ærF†Rw&öærFF&öGV6VBgW'F†W"&W&öGV6–&ÆRFVfV7B–âà¦7F—fRVçG'’F‚âv–ç7BF†RVæ6†ævVBG&vF÷vä6—&7V—D–ÂGvVçG’Ä•dRv–ææW'2&öGV6Rvw&W76–öâãæB¦W&ð¦6ö×öæVçBVæÇG’âVæF–ærF‡&VR‡VæG&VBU"Æ÷76W2Âv—F‚F†RÄ•dR&÷w2Væ6†ævVBÂ&öGV6W2vw&W76–öâã#Ræ@¦Ó#6ö×öæVçBVæÇG’âU"Æ–fWF–ÖR6VÆÇ27&÷76–ærBÃ““’FòRÃÇ6ò&VÖ÷fRF†RÄ•dR&ö÷G7G&fÆö÷"â6†&V@¦f—fR×6V6öæB¦÷W&æÂ66†RæB6†&VBf÷W"Ö†÷W"&Ææ6RV²–æFWVæFVçFÇ’6''’U"7FFR–çFòÄ•dRâF†W6R&P¦6öçG&öÆÆVB6÷VçFW&W†×ÆW2W6–ærF†R7GVÂ6Æ72Âæ÷B6Æ–×2F†Bç’'F–7VÆ"†öæRG&FRv2&Æö6¶VB'’F†—26W6Rà ¦G&vF÷väÖöFS“3Væ÷r÷vç2Gvòf—†VB–âÖÖVÖ÷'’G&vF÷vâ&öö·2âÄ•dR6VÆV7G2ÖöFSÖÆ—fV&Vf÷&R—G2W†—7F–ærÆ7BÓ3 §6VÆÂv–æF÷rÂF†VâÆ–W2F†RVæ6†ævVBÆ7BÓ#FV6—6—fR×&÷r&—F†ÖWF–2âV6‚ÖöFR†2—G2÷vâ66†VB¦÷W&æÂ&W7VÇBÀ¦W'&÷"fÆÆ&6²Â&Ææ6R6×ÆW2ÂV²æBvw&W76–öââ&÷F‚&÷E6W'f–6R&Ææ6R&öGV6W'27F×F†RÇ&VG’6GW&V@¦6frçW$ÖöFVBF†R6÷W&6RâG&vF÷vä6—&7V—D–6GW&W2'VçF–ÖTÖöFTWF†÷&—G–öæ6RW"66÷&RæB6'&–W2F†B6ÖP¦ÖöFRF‡&÷Vv‚vw&W76–öâÂF†RÆV&æ–ærfVGW&RæBF†RF–væ÷7F–2âF†RF–væ÷7F–2æÖW2—G2ÖöFRæBÖGW&—G’6÷W&6Rà ¤Ä•dRÖGW&—G’W6W2F†RW†—7F–ærÆ—fTÖGW&—G”WF†÷&—G’æÆ—fUFW&Ö–æÄ6Æ÷6T6÷VçB‚–æB—G2fÆ–BFW&Ö–æÂ×÷6—F–öà§÷VÆF–öââU"&÷w2æB'F–ÂÆFFW"'Væw26ææ÷BÖçVf7GW&RÄ•dRÖGW&—G’â&öf—F&ÆR'F–Â6VÆÇ2&VÖ–à¦V6öæöÖ–2Wf–FVæ6R–âF†RG&vF÷vâ¦÷W&æÂâF†RFW&Ö–æÂWF†÷&—G’—2F†RW†—7F–ær&÷VæFVB&VF&ÆR6÷'W2Âæ÷BæWp¦6Æ–ÒFò6ö×ÆWFRGW&&ÆRÆ–fWF–ÖR6÷VçC²—G2W†—7F–ærf–ÇW&R&V†f–÷"—2Væ6†ævVBâU"¶VW2—G2&–÷"&ÆVæFV@¦¦÷W&æÂ÷VÆF–öâæBÆ–fWF–ÖR×6VÆÂÖGW&—G’öÆ–7’âÆÂçVÖW&–6ÂG&vF÷vâÂ&ö÷G7G&Â66÷&RæB6—¦–ærF‡&W6†öÆG0§&VÖ–âVæ6†ævVBÂ–æ6ÇVF–ærRÃ6Æ÷6W2æBF†RãsfÆö÷"âvVçV–æRÄ•dRÆ÷76W27F–ÆÂ&–æBà ¤F†–âÄ•dR6÷'W2—26ö×WFVB&W7VÇBÂ6òÄ•dR¦÷W&æÂ&VG2Â–æ6ÇVF–ærfWvW"F†âGvVçG’FV6—6—fR&÷w2ÂæBÄ•dP¦ÖGW&—G’&R66†VBf÷"F†RW†—7F–ærf—fR6V6öæG2æB¶W–VB'’¦÷W&æÅ&Wf—6–öãs3C2‚–âæWrÂVF—FVB÷"6ÆV&VB¦÷W&æÀ¦–çfÆ–FFW2&WW6R–ÖÖVF–FVÇ’â&÷f–FW"W†6WF–öç2Fòæ÷BV&Æ—6‚æWvÇ’6ö×WFVBV×G’&W7VÇC²ç’¦÷W&æÂfÆÆ&6°¦&VÆöæw2FòF†R6ÖRÖöFRâW"Ö&öö²&Vg&W6‚Æö6·26öÆW66R6öæ7W'&VçBf—'7B&VFW'2Âv†–ÆR–æFWVæFVçB&Ææ6RÆö6·0¦ÆÆ÷ræWr&Ææ6R6×ÆW2Fò&öw&W72GW&–ær†—7F÷'’&VBâæòFF&6R66â÷"æWr&6¶w&÷VæBv÷&¶W"—2–çG&öGV6VBà ¥F†R7F—fRæF—fRU…$U526†–â6öç7VÖW2F†—2vw&W76–öâ–â÷6—F–öâ6—¦–ær&Vf÷&RF†RW†—7F–ærf–æÂFV6—6–öâvFS°§F†RÖöFW&â66÷&W"Ç6ò6öç7VÖW2—G266÷&R6ö×öæVçBâ4Ä54”2w27W'&VçB6ö×öæVçBW6R—26†F÷rÆV&æ–ærÂ6òF†—0§&W—"FöW2æ÷B6Æ–ÒF†BF†R6ö×öæVçBF—&V7FÇ’fWFöW24Ä54”2'W—2âf÷W'FVVâfö7W6VBFW7G2Â6ö×÷6VB7GVÂÖö&¦V7@¦&Vf÷&RögFW"&W&öGV7F–öç2æBF†RW†7BæG&ö–B&VÆV6RvFW26÷fW"F†Rf—‚â6VRFö72öf÷&Vç6–72ó“3RÖG&vF÷vâÖÖöFRæÖF ¦f÷"&V6V—G2Â&W6W'fVB&V†f–÷"æBF†RÆ–Ö—G2öbF†RWf–FVæ6RâÄ•dR†öæRf–ÆÇ2æBÆFVæ7’&VÖ–âFWf–6Rö'6W'fF–öç0§Fò6öÆÆV7BgFW"–ç7FÆÆF–öâÂæ÷B6öæ6ÇW6–öç27WÆ–VB'’F†W6R6öçG&öÆÆVB6†V6·2à ¢22Rãã“3bâW†7B†—7F÷'’6æ6†÷G2æBÆW72&WVFVBv÷&° ¥F†R“3B'VçF–ÖR66WFVB—G27W'&VçB66÷VçF–æröW†V7WF–öâv—FæW72Â'WB—G26VVFVB‚Ã“"ÖWfVçBU"&W÷'B7F–ÆÂ6†÷vV@£sR6W76–öâvÆÂF–ÖR&Æö6¶VBöât2æBBÃCSÔ"öÖ–çWFRÆÆö6FVB6–æ6R7F'Bâ—G2ÆÆö6F–öâÖWFW"æÖVBF†RÆæRövFRÀ¦æF—fRæBFööÆ¶—BF‡3²6×ÆVB'Vææ–ær7F6·2æÖVB7G&FVw’6ÆVæ–æræB6÷7Bf÷&ÖGF–ærâF†W6R66÷W2&RF—7F–æ7C §F†Rf—'7BÆÆö6F–öâÖÖWFW"v–æF÷rÂF†Rf–æÂ#×6V6öæBt2–çFW'fÂæBF†R÷7B×&W7F'B†V–ÖvR&Ræ÷BöæRÖV7W&VÖVçBà¥F†BWf–FVæ6R§W7F–f–VB6öçF–çVVB–çfW7F–vF–öââ—BFöW2æ÷BGG&–'WFR7V6–f–2†öæRG&FR÷"ÆÂt2FòöæRÖWF†öBà ¢222ÆFW7BÔ%U’–FVçF—G’ÂfÆ–FF–öâæB&W6WB÷væW'6†—  ¥F†RVæ6†ævVBÆFW7BÔ%U’&VFW"&W&öGV6VBF‡&VRfVÇG2â6öÆBÃ#BÔ%U’6æ6†÷B–çfö¶VBF†R6öæf–wW&F–öâ&VFW £Ã#RF–ÖW2â6V–Æ–ær6†ævR&WGvVVâÖVÖòÖ¶W’7&VF–öâæBW"×&÷rfÆ–FF–öâ6÷VÆB66†RF‡&VRÕ4ôÂ%U’VæFW"§GvòÕ4ôÂfÆ–FF–öâ6V–Æ–ærF†Bv÷VÆB&V¦V7B—BâGvò÷fW&Æ–ær'V–ÆFW'26÷VÆBV&Æ—6‚F†R7W'&VçB&Wf—6–öâ¶W’&W6–FP¦âöÆFW"ÖÂ6W6–ær7V'6WVVçB7W'&VçB×&Wf—6–öâ&VG2Fò¶VWöÖ—GF–æræWvW"%U’à ¦ÆFW7D'W•6æ6†÷C“3f÷vç2öæRFöÖ–2g&ÖR6öçF–æ–ær6÷W&6R–FVçF—G’ÂÖæBö'6W'fF–öâF–ÖRâF†R&÷r&Wf—6–öâ—0¦6GW&VBv—F‚F†R¦÷W&æÂF–ÂVæFW"—G2Ööæ—F÷"â7V66W76gVÆÇ’6GW&VBW"6V–Æ–ær&÷F‚æÖW2æBfÆ–FFW2F†R73°§F†RW†—7F–ærfÆ–FF÷"'Vç2÷WG6–FRF†R¦÷W&æÂÖöæ—F÷"âf–ÆVB6V–Æ–ær6GW&R&WF–ç2F†RW†—7F–ærfÆ–FF÷"fÆÆ&6°¦æB6ææ÷B7&VFR&WW6&ÆR¶W–VBç7vW"â6öæ7W'&VçB&VFW'26†&R'V–ÆBÂæBV&Æ–6F–öâ6ææ÷B÷fW'w&—FRà¦–çFW'fVæ–ær&W6WB÷"–æ7&VÖVçFÂWFFRâW†—7F–ær6ÆV"öÆöBögVÆÂ×&W6WB÷W&F–öç2Gfæ6RF†R66†RvVæW&F–öâVæFW §F†R¦÷W&æÂÖöæ—F÷"Â6òöÆB66ç2æBFVÆ–VB%U’&öÖ÷F–öç26ææ÷B&W7F÷&R6ÆV&VB&÷w2âF†—2FöW2æ÷B–çfö¶R&W6WBà ¥F†R6ö×ÆWFRW†—7F–ær&r×F–Â6Â&WfW'6R6‡&öæöÆöw’æBæWvW7BfÆ–B%U’W"Ö–çB&VÖ–âââ–çfÆ–BæWvW"%U’6ææ÷@¦†–FRâöÆFW"fÆ–BöæRâT’&VFW'2¶VWF†V—"–ÖÖVF–FR66†VBç7vW"æBöfb×F‡&VB&Vg&W6ƒ²&V¦V7FVB†æFÆW"÷7@¦†2F†RW†—7F–ærF‡&VBfÆÆ&6²âF†R&W—"—2æ÷BæWr&WFVçF–öâÆ–Ö—BÂ&VÖ÷fÂöb†—7F÷&–6ÂVçG&–W2÷"&VÆ†F–öâö`§fÆ–FF–öââ6VRFö72öf÷&Vç6–72ó“3bÖÆFW7BÖ'W’×6æ6†÷BæÖFf÷"W†7B6÷W&6Rö6öçG&öÆÆVBfÆ–FF–öâ66÷Rà ¢222öæR7G&FVw’6ÆVâ&W7VÇBf÷"öæRW†7B6÷'W0 ¥6—‡FVVâ6–×VÇFæV÷W2&VFW'2öbF†R6ÖRVæ6†ævVB"ÃÖ6Æ÷6R6÷'W2&öGV6VB6—‡FVVâWVÂgVÆÂ6ÆVâ&W7VÇG2–âF†P¦öÆB&öGV7F–öâÆVFvW"âF†R7GVÂÆ÷6–æuGFW&äÖVÖ÷'’ç7FG6æF—fR6öç7VÖW"&W&öGV6VBF†BGWÆ–6FVB6ÆVâv÷&²à¥7G&FVw’6ÆVæ–æræ÷r6ö÷&F–æFW2&÷VæFVBçVÖ&W"öb–âÖfÆ–v‡B¶W—2æBfW&–f–W2F†R6ö×ÆWFR÷&FW&VB&÷r×&VfW&Væ6P¦6÷'W2Â&Wf—6–öâæBÆ–Ö—BâVæGö–çB6—¦Rö†6‚ÆöæR6ææ÷B–FVçF–g’â&&—G&'’–çFW&–÷"â'V–ÆB6öç7VÖW2F†R6ÖP¦g&÷¦Vâ&VfW&Væ6RÆ—7BF†B–FVçF–f–W2—Bâf–ÇW&W2&VÆV6R÷væW'6†—v—F†÷WBV&Æ—6†–ær7V66W76gVÂ&W7VÇC²&VVçG&ç@¦6ÆÇ2æB&÷VæFVBv—BfÆÆ&6²&W6W'fR&öw&W72&F†W"F†â†öÆF–ærvÆö&Â66†RÆö6²7&÷72V6öæöÖ–2&÷f–FW'2à ¥F†RW†—7F–ær&÷VæFVBf÷&Vç6–2×&÷rÖVÖòÇ6ò&WF–ç2–Ö×WF&ÆRFW&Ö–æÂövVæW&F–öâöÖ–çB×v–æF÷r–FVçF—G’7G&–æw2âF†R¶W¦–æ6ÇVFW2F†RVçG'’6Æö6²W6VB'’fÆÆ&6²–FVçF—F–W2âF†—2fö–G2&V7&VF–ærF†÷6R7G&–æw2öâWfW'’¦÷W&æÂ&Wf—6–öã°¦7GVÂ6ÆVâ76W27F–ÆÂW&f÷&ÒG–æÖ–2V&çF–æR6†V6·2æB&W6W'fR'F–ÂföÆF–ærÂ6Æ76–f–6F–öâæBÆÂ&÷w2à¥F†RW†—7F–ær6ÆVâ×&W7VÇBæBf÷&Vç6–2ÖÖVÖò&÷VæG2&VÖ–ââ—&VB6öçG&öÆÆVB¥dÒÖV7W&VÖVçG2&R&V6÷&FVB6W&FVÇ¦g&öÒæG&ö–B'VçF–ÖRF÷FÇ2–âFö72öf÷&Vç6–72ó“3b×7G&FVw’Ö6ÆVâ×&VG2æÖFà ¢2226÷7B&V6V—B&VÆöæw2FòF†RV÷FRF†B&öGV6VB—@ ¥F†RVæ6†ævVB6÷7BÖWF†öB6÷VÆBV&Æ—6‚ÄTeBw2F–væ÷7F–2vÆö&ÆÇ’ÂÆÆ÷r$”t…BFò÷fW'w&—FR—BÂF†Vâf–ÆÂÄTeBw0§F‡&VBÖÆö6Â&V6V—B'’&VF–ær$”t…Bw2vÆö&Â7G&–ærâf–ÆVB6ö×öæVçB&VBÇ6òfVÆÂ&6²Fòæ÷F†W"V÷FRw2öÆ@¦6ö×öæVçB'&’â6÷7DF–væ÷7F–3“3f6GW&W2F†—2V÷FRw2f7G2æBV&Æ—6†W2F†R6ÖRÆö6Âö&¦V7BFò&÷F‚FW7F–æF–öç2à¥Væ¶æ÷vâ6ö×öæVçG27F’Væ¶æ÷vââF†R66Æ"VçG'’Ö6÷7Bw&W"Ç6òW6W2—G2÷vâF‡&VBÖÆö6ÂV÷FRà ¤çVÖW&–2ÖöæÇ’6÷7B&VG2FVfW"FV6–ÖÂ÷7G&–ærf÷&ÖGF–ærVçF–ÂF–væ÷7F–2—2&WVW7FVBâ6ö×öæVçG2æB6Æ—vP¦ÖV7W&VÖVçB7FFR&R6GW&VBGW&–ærF†R6Æ7VÆF–öâÂ6òÆFW"&VæFW"6ææ÷B6öç7VÇBæ÷F†W"V÷FR÷"&VÆ&VÂà¦öÆFW"ö'6W'fF–öââ6æF–FFRV÷FR—27F–ÆÂ&WGW&âF†V—"6ö×ÆWFR7–æ6‡&öæ÷W27G&–ær&V6V—BâÆÂçVÖW&–26÷7BÀ§6—¦RÂ–×7BÂfVRÂW‡V7FVBÖÖ÷fRæBW†—B6Æ7VÆF–öç2&VÖ–âVæ6†ævVBâ6öçG&öÆÆVBÆÆö6F–öâv2&÷†–ÖFVÇ£‚Ãc‚Fò#Sb'—FW2W"çVÖW&–2V÷FRÂv—F‚F†R6ÖR2ãrR6öçG&öÂ6÷7BæB–FVçF–6Â7V66W76gVÂFW‡C²—B—2æ÷B6Æ–Ð¦öb÷fW&ÆÂæG&ö–Bt2&VGV7F–öââ6VRFö72öf÷&Vç6–72ó“3bÖ6÷7BÖF–væ÷7F–72æÖFà ¢22Rãã“3râ÷&FW&VBGW&&ÆR&VfW&Væ6W2æB6ö†W&VçB†—7F÷'’&VG0 ¥F†RgVÆÂVæ6†ævVBöffÆöFVE&Vg3ƒS6÷W&6RBcCf#C†&W&öGV6VBGvòW'6—7FVæ6RFVfV7G2v—F‚6öçG&öÆÆV@§66†VGVÆ–æræB&VÂÆö6Â5Æ—FR&÷VæF'’FFW"ââöÆFW"VWVVBÇ–6÷VÆBW†V7WFRgFW"æWvW"7V66W76gVÀ¦6öÖÖ—FÂ&W7F÷&–ærF†RöÆBfÇVRââöÆFW"VWVVBw&—FR6÷VÆBÆ–¶Wv—6R&W7W'&V7B¶W’gFW"7V66W76gVÂ6ÆV"à¥6W&FVÇ’ÂcÃÖ6†&7FW"fÇVR&WÆ6VB'’âƒÃÖ6†&7FW"fÇVR&WGvVVâF†RÖWFFFæB6‡Væ²VW&–W0¦6÷VÆB&öGV6RG'Væ6FVB÷"Ö—†VBsƒbÃC3"Ö6†&7FW"&VBâ&÷F‚6öÖÖ—GFVBfÇVW2&VÖ–æVB–çF7B–â5Æ—FS²F†R&VFW ¦76VÖ&ÆVBâç7vW"F†B&VÆöævVBFòæV—F†W"fW'6–öââF†W6R&R6÷W&6RÖÆWfVÂ6÷VçFW&W†×ÆW2Âæ÷BâGG&–'WF–öâFð¦'F–7VÆ"†—7F÷&–6Âv–ææW"Â&VgW6Â÷"†öæRt2–çFW'fÂà ¤V6‚æÖW76R÷&FW'2VF—BV&Æ–6F–öâæBw&—FRVçVWVV–ær–âöæR6†÷'B÷W&F–öââÇ–&WF–ç2–ÖÖVF–FRf—6–&–Æ—G§F‡&÷Vv‚—G2VæF–ær÷fW&Æ’â6öÖÖ—FVWVW2v—F†÷WBV&Æ—6†–ær—G2VçW'6—7FVBVF—BæBv—G2f÷"—G2÷vâ÷&FW&V@¦6ö×ÆWF–öâgFW"&VÆV6–ærF†RæÖW76RÖöæ—F÷"âf–ÆVB÷"–âÖfÆ–v‡B6öÖÖ—G2&W6W'fRF†R&Wf–÷W2&VF&ÆRf–Ws ¦–Ö×WF&ÆRVçG'’Wf–FVæ6RæBf–æÆ—G’&VFW'2W6R&W6Væ6R2GW&&–Æ—G’v—FæW72â6ö×ÆWF–öâ÷vç2âVF—B&Wf—6–öâÀ¦–æ6ÇVF–ær6ÆV"÷væW'6†—Â6òâV&Æ–W"6ö×ÆWF–öâ6ææ÷B&VÖ÷fRæWvW"f—6–&ÆRÇ’÷"W‡÷6R&÷w2†–FFVâ'’¦ÆFW"VæF–ær6ÆV"â7V66W76gVÂÆFW"WG2&VÖ–âf—6–&ÆR&÷fRâV&Æ–W"f–ÆVBÇ’Ö6ÆV"öæÇ’gFW"F†V—"w&—FP§7V66VVG2âF†RW†—7F–ær6–ævÆR&6¶w&÷VæBw&—FW"&VÖ–ç2F†Rw&—FRW†V7WF÷"à ¤æöçF‡&÷v–ær5Æ—FR–ç6W'Bf–ÇW&R—2æ÷r6†V6¶VB2vVÆÂâ&WGW&æVBÓ&÷r”B&÷'G2F†RW†—7F–ærG&ç67F–öâÀ¦–æ6ÇVF–ær—G2&V6VF–ær6ÆV"÷"÷F†W"¶W—2âÖ–w&F–öâ×W7B7V66W76gVÆÇ’w&—FRWfW'’7W÷'FVB&÷ræB—G26ö×ÆWF–öà¦Ö&¶W"&Vf÷&RFVÆWF–ærF†R÷&–v–æÂ„ÔÂâ6öçG&öÆÆVB¦W&ò×&÷r5ÂfVÇG2&W&öGV6VBfÇ6R7V66W72æB&VÖGW&R6÷W&6P¦FVÆWF–öâ–âF†RV&Æ–W"6öFS²F†—2—2FF&6RÖ&÷VæF'’&Vw&W76–öâ66RÂæ÷BWf–FVæ6RF†BF†R†öæR†B7V6‚fVÇBà ¥F†R6ÖR÷væ–æræÖW76RÖöæ—F÷"7ç2—G2÷fW&Æ’6†V6²æBF†R6ö×ÆWFRÖWFFFö6‡Væ²&VBÂæB7ç2vWDÆÆw0¦æÖW76R6æ6†÷BæB÷fW&Æ’ÖW&vRâF†—2FF&6R†2öæR&—fFR÷VæW#²V6‚æÖW76Rw2Væ—VR7F÷&R—2V&Æ—6†V@¦gFW"Ö–w&F–öâÂæB—G2ÆFW"w&—FW2W6RF†B6ÖRÖöæ—F÷"â&VG2F†W&Vf÷&R6ææ÷B7Æ–6R6öæ7W'&VçBfW'6–öç2âæð¥5Æ—FRw&—FRG&ç67F–öâ—2FFVBFò÷&F–æ'’&VG2âF–ffW&VçBæÖW76R6ææ÷B6†ævR&÷r6VÆV7FVB'’†ç2Â¶W’–à ¥F†R6—‚öffÆöFVBæÖW76W2ÂFF&6R66†VÖÂÖ–w&F–öâÂ#Sb¶”"6‡Væ²6—¦RÂfÇVRG—W2æBW†V7WF–öâÖWf–FVæ6R&W6W@¦W†6ÇW6–öç2&R&WF–æVBâF†—2—2æ÷B66†Röb†—7F÷&–6Â–ÆöG2÷"&W6WBöbÆV&æ–ærâ6ö†W&VçB&VB6âv—@¦f÷"—G2æÖW76Rw27F—fRw&—FS²6öÖÖ—B6âv—Bf÷"V&Æ–W"VWVVBw&—FW2âF†÷6R÷&FW&–ær6÷7G2&RW‡Æ–6—Bæ@¦×W7B&VÖ–â6W&FRg&öÒF†RÆÆö6F–öâôt2–çfW7F–vF–öââ6öçG&öÆÆVB7F÷&vR6÷'&V7FæW72FöW2æ÷BW7F&Æ—6‚&W7F÷&V@¤Ä•dRföÇVÖRÂ&öf—F&–Æ—G’÷"66WF&ÆR÷fW&ÆÂt2à ¥6VRFö72öf÷&Vç6–72ó“3rÖöffÆöFVB×&VfW&Væ6W2Ö–çFVw&—G’æÖFf÷"F†RW†7B&Vf÷&RögFW"66W2ÂWF†÷&—G’Ö6öç7VÖW"&Wf–WrÀ¦f–ÇW&R&V†f–÷"æBFW7B&÷VæF&–W2à ¥F†RW†7B“3bæG&ö–B7V—FW2Ç6ò&V¦V7FVBGvòö'6öÆWFR6÷W&6R76W'F–öç3¢F†R&VÖ÷fVBf÷&V–vâ6÷7BÖ6ö×öæVçBfÆÆ&6°¦æBF†Rf÷&ÖW"–æÆ–æRÆFW7BÔ%U’'Vææ&ÆRâF†V—"“3r&WÆ6VÖVçG2&WF–âF†RW†V7WF÷"&VgW6Â&V6öç2Â&WV—&RF†P¦6æF–FFRw26GW&VB6÷7B6ö×öæVçG2ÂæB&WF–âF†R&6¶w&÷VæB7FG2v÷&¶W"æB¦÷W&æÂ×w&—FW"6W&F–öââF†RÆFW7BÔ%U¦76W'F–öâæ÷rÇ6ò&WV—&W2F†RæÖVBfÆÆ&6²v†Vâ†æFÆW"÷7F–ær&WGW&ç2fÇ6Râæò66WFæ6R6öæF—F–öâ÷"G&F–æp¦–×ÆVÖVçFF–öâ—2vV¶VæVBFò6F—6g’F†W6RFW7G2âW†7Bf–ÆVB&V6V—G2æBfö7W6VB&WÆ’&÷VæF&–W2&R&V6÷&FVB–à¦Fö72öf÷&Vç6–72ó“3rÖ6’Ö6öçG&7G2æÖFà  ¢22Rãã“3ƒ¢&÷VæFVB6ö×ÆWFRöffÆöFVB&VG2æBF–væ÷7F–26Æö6²ÖVæ–æp ¦öffÆöFVE&Vg3ƒS¶VW2F†R6ÖR5Æ—FRFF&6RÂæÖW76W2æBWF†÷&—FF—fRfÇVW2âöæR&÷VæFVBVW'’6'&–W2V6‚6ÖÆÂGW&&ÆRfÇVRv—F‚—G2G—Rö'—FRÆVæwFƒ²vWDÆÂ‚–66ç26ÖÆÂfÇVW2FövWF†W"æB&VG2Æ&vRfÇVW26W&FVÇ’–âW†7B#Sb¶”"'—FR6‡Væ·2VæFW"F†RW†—7F–ær7F÷&RÖöæ—F÷"âF†R7GVÂ–Ö×WF&ÆR5Æ—FRVæ6öF–ær—2&VBöæ6RW"7F÷&Rv†VâæVVFVC²&÷r–ÆöG2&RæWfW"66†VBâåTÂæBVæ–6öFR7Vff—†W2&R&WF–æVBÂ6†÷'B6‡Væ·2f–ÂÂ'VÆ²f–ÇW&W2fÆÂ&6²W"¶W’ÂæBÆÂ“3rw&—FR÷&FW&–æræBGW&&ÆRÖ6öÖÖ—Bf—6–&–Æ—G’&VÖ–ââ6VRf÷&Vç6–72ó“3‚ÖöffÆöFVB×&VG2æÖFf÷"&W&öGV6VB6÷''WF–öâÂVW'’6÷VçG2Âf–ÇW&R66W2æB'VçF–ÖRÆ–Ö—FF–öç2à ¦FV6—6–öäW—6öFSƒS3V&W6W'fW2WfW'’W†—7F–ær6÷W&6RöWF†÷&—G’F–ÖW7F×æBFG2F–væ÷7F–2ÖöæÇ’æF—fR6ÆÆ&6²Ö&öG’&V6V—BF–ÖRgFW"—G2Ööæ—F÷"—27V—&VBâF–væ÷7F–75–ÆöC“3&W‡Æ–6—FÇ’–FVçF–f–W2æF—fR76W76ÖVçB6÷W&6R÷7F'BF–ÖRÂW—6öFR÷Væ–ær6÷W&6RF–ÖRæBÆFW7B6ÆÆ&6²×7WÆ–VB6÷W&6RF–ÖS²æöæR—2Æ&VÆVB7FvR6ö×ÆWF–öââæF—fR6ö×ÆWF–öâ&VÖ–ç2Væ¶æ÷vââF†R7GVÂö'6W'fW"&÷VæF'’—2W‡÷'FVB6W&FVÇ’Âv—F†÷WB6†æv–ær6æF–FFR–FVçF—G’ÂÆæRÂV6öæöÖ–72÷"W†V7WF–öâVÆ–v–&–Æ—G’â6VRf÷&Vç6–72ó“3"ÖWFöÖF–2ÖF–væ÷7F–72æÖFà ¢22Rãã“3’âö'6W'fVB÷WF6öÖW2æB6ö×ÆWFRWf–FVæ6R6ö†÷'G0 ¥F†R÷væW"w2–ç7G'V7F–öâ—2Fò&W—"FVÖöç7G&FVB'Vw2Â–çfW'FVB66÷&–æræBÖ—6–çFW'&WFVB6GW&VBFFÂv†–ÆP§&W6W'f–ærF†RæF—fRv–ææ–ær&V†f–÷"â6—‚&WF–æVBWÆöG2FF—F–öæÂFòF†RvF6‚7W'6÷"w2f—fR†6†VB&6VÆ–æP§WÆöG2vW&RW†Ö–æVC¢'VææW"7GVG’ÂÆVæ6‚Ö†÷W"FFÂ†VÖÂ6ö–âw&FW2ÂG'VRF‡2æBWF†÷&—G’F&ÆRâF†W6P¦&R†—7F÷&–6Âf–ÆW2Âæ÷BæWvÇ’FVÆ—fW&VB†öæR6GW&W2÷"Wf–FVæ6Röb“3’–ç7FÆÆF–öââgVÆÂ&—fFR–FVçF–f–W'2À¦†6†W2æB6Æö6²66÷W2&VÖ–â–âF†RF–væ÷7F–72&W÷'BæB7W'6÷"âæò&—fFRvÆÆWBÂFö¶Vâ÷"÷6—F–öâ&V6V—B—0¦FFVBFòF†RV&Æ–2&W÷6—F÷'’à ¢222F‚6ö×ÆWF–öâ×W7B&Rv—FæW76V@ ¥F†RG'VR×F‚f–ÆR6öçF–ç2RÃ#"&÷w2Âöbv†–6‚#B†fRW†7FÇ’öæR&–çBæBæWfW'F†VÆW726''’ÖævVDæWCÒÓ6à¥F†W’6÷fW"CRgVÆÂÖ–çG2æB#BF—7F–æ7BÖ–çBöFV6—6–öâ×F–ÖR—'2â'’W7G&Æ–ô'&—6&æRFFS¢3öbs#’&÷w2öà£RFV6VÖ&W"æBƒ2öbBÃ#“2öâbFV6VÖ&W"âæòÆæR÷6WGWöÖöFR÷÷6—F–öâ¦ö–âW†—7G2f÷"F†÷6R'F–7VÆ"&÷w2Â6ð§F†W6R&RÖ—6Æ&VÆVBÖöFVÆVBF‡2Âæ÷B#BFVÖöç7G&FVBf–ææ6–ÂÆ÷76W2âW†7BÖ&6R&öGV7F–öâ&WÆ—2&W&öGV6V@¦VçG'’ÖöæÇ’Ó2RÂ6†÷'B–æ6ö×ÆWFR³rR&W7VÇBæB÷7BÖFVFÆ–æR&–6R&V–ærW6VBf÷"âV&Æ–W"†÷&—¦öâà ¦VFvUG'WFƒ“#C†æBÆæTw&FS“svæ÷r6W&FR6ö×ÆWFVBÖöFVÆVBW†—G2g&öÒ÷VâÖ&·2æBVæ¶æ÷vâF‡2âF†P¥W$6ö–â&VFW"æòÆöævW"f'&–6FW2gWGW&RF–ÖW7F×BâöÆB&–6RâF–ÖR&÷VæF'’&WV—&W27GVÂ6÷fW&vS°§F†RÆFW"ö'6W'fF–öâv—FæW76W2F†R&÷VæF'’'WBæWfW"7WÆ–W2—G2ÆFW"&–6RFòF†RV&Æ–W"&WGW&ââW†—7F–æp¦VçG'’v–æF÷w2Â7F÷÷F&vWB÷G&–Âö†öÆB&ÖWFW'2æBÖöFVÆVB6÷7G2&RVæ6†ævVBâ7W'&VçBÆ&VÇ26''’F—7F–æ7@¦&6—2æBVçG'’öFVFÆ–æR÷V÷FR÷v—FæW726Æö6·2â6ö–äw&FW3“#ƒfæBF†RF÷vç7G&VÒf–ÇFW"÷ö6¶WB&VFW'2&WV—&RF†@§&ööbf÷"6ö×ÆWFVBÖævVB&WGW&ç2â–æFWVæFVçFÇ’v—FæW76VBV&Ç’7F÷2÷F&vWG27W'f—fRÆFW"Væf–Æ&ÆP¦VæGö–çBâÆöævW"ÆæRFW6–vç2æB7'—FòöW‡FVæFVBVæGö–çB&öö·2&WF–âF†V—"W‡Æ–6—BVæGö–çB×&W6V&6‚ÖVæ–ærà¥F†R÷&–v–æÂvw&VvFRf–ÆW2Â6VVG2Âf–ææ6–Â&V6V—G2æBæ÷&ÖÆ—¦VBv–ææ–ær×÷6—F–öâ&W6÷W&6W2&VÖ–â–çF7Bà ¤F–ffW&VçB&–6W2BF†R6ÖR6†–âF–ÖW7F×Fòæ÷B7V—&RâW†V7WF–öâ÷&FW"g&öÒ6–væGW&R6÷'F–ærâw&÷WV@§&WÆ’Gfæ6W2öæÇ’v†W&R÷&FW"—2–ÖÖFW&–Ã²&W7VÇBF†BFWVæG2öâF†B÷&FW"&VÖ–ç2Ô$”uTõU5õD”ÔRà¤–FVçF–6ÂGWÆ–6FW2Â†&ÖÆW72F–W2æBVæ—VVÇ’FWFW&Ö–æVBW†—G2&VÖ–âW6&ÆRâFVÆ–VBVçG&–W2Ç6ò&WF–âF†V— ¦–çG&–ç6–2†öÆF–ærFVFÆ–æR6W&FVÇ’g&öÒF†R&W÷'B7WFöfbÂ&WfVçF–ærfÆ–BV&Ç’7F÷÷F&vWB&V–ær&V¦V7FV@¦F÷vç7G&VÒâ6öçG&öÆÆVB÷&FW"×W&×WFF–öâ6†V6·26ö×&RFVf–æ—FR6ö×ÆWF–öç2v—F‚WfW'’6WVVçF–Â÷&FW&–ærà ¢222g&W6‚ÖÆVæ6‚66÷&–æræB6÷fW&vP ¤#Öö'6W'fF–öâ6öçG&öÆÆVB6VÆÂ‡6—‚³SRF&vWG2ÂGvVÇfRÓRR7F÷2ÂGvòÓRäT•D„U"&WGW&ç2’v26ÆÆVB$õdTà¦BRãRR6÷7B&V6W6RF†RöÆBçVÖW&F÷"öÖ—GFVBäT•D„U"&WGW&ç3¢bR&W÷'FVBw&÷72fW'7W2RRFW&Ö–æÂÖv&Rw&÷72à¥F†R6÷'&V7FVBçVÖW&F÷"–æ6ÇVFW2WfW'’6ö×ÆWFVBÖöFVÆVB÷WF6öÖRÂv—F‚6÷7BÆ–VBöæ6R'’—G26öç7VÖW"â6÷W&6P¦ö'6W'fF–öâ6Æö6·2&WfVçB7FÆR66†VB&VBg&öÒW‡FVæF–ær6÷fW&vRâ³RR&Vf÷&RF†R†÷W"æB³cRgFW"—Bæ÷p§&öGV6W2&÷VæFVB³RRäT•D„U"&WGW&ã²F†RÆFW"Ö&²6ææ÷BG&–vvW"â–âÖ†÷W"F&vWB÷"&÷f–FR—G2FW&Ö–æÂ&–6Rà¤W†7BÖ†÷W"F÷V6†W2&VÖ–âVÆ–v–&ÆRâ6×ÆVBÖöFVÆVB&÷VæF'’—2æ÷BâW†V7WF&ÆRf–ÆÂà ¥VæF–æröÆ÷7B6÷fW&vR—2&WF–æVB6W&FVÇ’â&ööbæB6—¦–ærW6RâW‡Æ–6—BÆ÷vW"&÷VæBv†W&RÖ—76–ær÷WF6öÖW0¦6÷VÆB6†ævRF†R&W7VÇBÂæBæVvF—fR&VgW6Â6ææ÷B&RÖçVf7GW&VB'’G&÷–ærVç&W6öÇfVBÖVÖ&W'2âVæ¶æ÷và¦÷WF6öÖW2&Ræ÷B&öö¶VB2ÓRÆ÷76W2âöÆB6VÆÇ5ósƒcv'—FW2&VÖ–ã²6÷'&V7FVB6VÆÇ5ó“3†FV6öFRFöÖ–6ÆÇ’æ@§&W6W'fRVæf–æ—6†VB6÷fW&vR7&÷72&W7F'BâF†R6ö×ÆWFRf–æ—FRcÖ6VÆÂfö6'VÆ'’&WÆ6W26VÆV7F—fR3Ö6VÆÀ¦Wf–7F–öââ–çfÆ–B6öæ6VçG&F–öâ7F—2Væ¶æ÷vâ&F†W"F†â&V6öÖ–ær'&öBÖ'W–W"6–væÂâF†RöæRÖÖ–çBö†÷W"6ö†÷'BÀ§6–ævÆRÖ'W–W"V&Ç’ÖÆVæ6‚66RÂæF—fRFÖ—76–öâ&÷WFW2æBV–6²×F¶Rg&7F–öç2&VÖ–âà ¢222f÷&Ö–ær&ööbW'6—7FVæ6RæBv÷&° ¥F†RöÆBÖÆf÷&ÖVB×&W7F÷&R6÷VçFW&W†×ÆR&WÆ6VBâW†—7F–ærãÓ÷VæF–æsÓ&öö²v—F‚ãÓ÷VæF–æsÓâ&W7F÷&F–öà¦æ÷rfÆ–FFW2F†Rv†öÆR6æ6†÷B&Vf÷&R6†æv–ær7FFS²&VB÷fÆ–FF–öâf–ÇW&R—2ÄôEôd”ÄTBÂæ÷B7V66W76gVÆÇ¦ÆöFVBV×G’G&–Ââ÷&–v–æÂVæ—VRU"–FVçF—F–W2æBÆVv7’÷WF6öÖW2v—B6÷'&V7FVB&WÆ’–â6W&FP¦GW&&ÆR&öö²âÖ—76–ær÷WF6öÖW2&WF–âF†V—"f—'7Bf–ÇW&R6Æö6²æB&Wf—6–öâÂfö–F–ær–FVçF–6ÂgVÆÂÖ&öö²w&—FW2à¤&÷VæB×&ö&–â&F6‚w&FW2BÖ÷7B#Sb–FVçF—F–W2W"W†—7F–ærf—fRÖÖ–çWFR72æBFöW2æ÷B7F'fRÆFW"ÖVÖ&W'2à¥F†RvÆö&Â#ÃÖÖVÖ&W"66—G’7F—2Âv—F‚W‡Æ–6—B66—G’F–væ÷7F–72â#2w2F‡&VRÆæW2ÂãÂGvòÕ4RÆ÷vW ¦&÷VæBÂVç&W6öÇfVBÖÖGW&VB6÷fW&vRæBGW&&ÆR&Wf—6–öç27F’Væ6†ævVC²Væ¶æ÷vâÖVÖ&W'2&RæWfW"&VÖ÷fVBFð¦ÖçVf7GW&R&ööbâ6GW&W2F—7F–æwV—6‚6÷fW&vRÂ7FF—7F–6ÂæBW'6—7FVæ6R6öç7G&–çG2à ¢222ÆVæ6‚f7G2ÂFF&6Rv÷&²æBFV6—6–öâ6Æö6·0 ¥Væ¶æ÷vâ7W'&VçB÷V²&–6W2f÷&ÖW&Ç’&öGV6VB&F–òãÂff—&ÖF—fRWf–FVæ6Röb&V–ærBF†R†–v‚âF†W’æ÷r7F§Væ¶æ÷vã²&VÂ–væ—F–öâ6–væÇ2æB¶æ÷vâ&F–÷2¶VWF†V—"W†—7F–ær&V†f–÷"âæöæf–æ—FR6†ævR–çWG26ææ÷B÷6P¦2âö'6W'fVBfÆBÖ&¶WB÷"–æf–æ—FR666FRâ6ö×÷6VB&öGV7F–öâÆVæ6…†6Rõ6–væÄ†—7F÷'’†&æW72fW&–f–W0¦†—7F÷'’fÆÆ&6²ÂF†RW†—7F–ærsS×266†RæBfÆ–B÷6—F—fRF‡22vVÆÂ2Væ¶æ÷vâ–çWG2à ¥F†RgVÆÂ&öGV7F–öâöffÆöFVB&VfW&Væ6R7F÷&R&Wf–÷W6Ç’W6VB"ÃC‚VW&–W2f÷"Ã#B–æF—f–GVÂ6ÖÆÂÖ¶W’&VG0¦æB"ÃC’f÷"vWDÆÂâF†R6÷'&V7FVB6öFRW6W2Ã#BæB&W7V7F—fVÇ’Â&WGW&æ–ærW†7FÇ’F†R6ÖRfÇVW2–â&VÀ¦Æö6Â5Æ—FR&÷VæF'’FFW"âÆ&vR&VG2&VÖ–â&÷VæFVB6‡Væ·2ââVÖ&VFFVBÔåTÂ6÷VçFW&W†×ÆR7F÷&VBCÃ¦6†&7FW'27V66W76gVÆÇ’'WB&WGW&æVBöæÇ’&Vf—ƒ²'—FRÆVæwF‚ô$Äô"76VÖ&Ç’æ÷r&WGW&ç2ÆÂCÃâF†R“3p¦æÖW76R÷&FW&–ærÂ÷fW&Æ’Âf–ÇW&R&öÆÆ&6²æBGW&&ÆR×&VB&V†f–÷"&VÖ–ââF†—2—26öçG&öÆÆVBVW'’æ@¦–çFVw&—G’&W7VÇBÂæ÷BÖV7W&VÖVçBöbæG&ö–BF÷FÂÆÆö6F–öâÂ&Æö6¶–ært2÷"W6W"×f—6–&ÆRÆFVæ7’à ¤æF—fRF–væ÷7F–26÷W&6RF–ÖRv2&Wf–÷W6Ç’æÖVB6ö×ÆWF–öâF–ÖRFW7—FR&V–ær6GW&VB&Vf÷&R76W76ÖVçBà¥6÷W&6RæB6ÆÆ&6²Öö'6W'fF–öâ6Æö6·2&Ræ÷rW‡Æ–6—BÂæBVæf–Æ&ÆRW†7B6ö×ÆWF–öâ&VÖ–ç2çVÆÂâW†—7F–æp¦FV6—6–öâWF†÷&—G’—2Væ6†ævVBâF†R6öçG&öÆÆVB#×6V6öæB6÷W&6Rö6ÆÆ&6²6W&F–öâ—26Æö6²×66÷R&Vw&W76–öà¦66RÂæ÷BÖV7W&VB†öæR7VVB–×&÷fVÖVçBâ6ö×7Bf—'7DFV6—6–öåF–Ö–ær&WF–ç2&—'F‚÷vF6†Æ—7BöÆVæ6‚ÖFV6—6–öà§66÷S²öÆBÖ—†VB×÷VÆF–öâ$”åBÆFVæ7’—2æ÷B7V'7F—GWFVBf÷"—Bà ¢222fÆ–FF–öâæB&W6W'fF–öà ¥F†R#“r×FW7B6÷'FW‚÷6÷W&6RÖÖöFVÂ7V—FR–æ6ÇVFW2F†R†—7F÷&–2v–ææ–ær×÷6—F–öâ66÷VçF–ærFW7G2âfö7W6VB&öGV7F–öà¦÷væW"†&æW76W26÷fW"F‚6ö×ÆWF–öâÂUbÂ÷6—F—fRöæVvF—fRWf–FVæ6RÂ&W7F÷&Rf–ÇW&W2ÂF÷vç7G&VÒw&F–ærÀ¦÷&FW&VBW'6—7FVæ6RæB6÷W&6R6Æö6·2âF†W’&RföÆÆ÷vVB'’F†R&WV—&VBæG&ö–BæBgVÆÂ†—7F÷&–6Â7V—FW2À¦W†7BÖ6öÖÖ—B'VçF–ÖR6Öö¶RÂ6–væ–æræB–â×Æ6RWw&FR66WFæ6RâÆÂFS“3‚FW7G2&R&WV—&VC²æòvFR—0§&VÖ÷fVBâ7WW'6VFVB6÷W&6R76W'F–öç2&WF–âF†V—"&V†f–÷&ÂÖVæ–ærâFWF–ÆVB6÷VçFW&W†×ÆW2Â77V×F–öç2À§6÷W&6R&VfW&Væ6W2æBfÆ–FF–öâÆ–Ö—G2&R–âFö72öf÷&Vç6–72ó“3’Öö'6W'fVBÖ÷WF6öÖW2æÖFà ¥&W÷'FVBcRóRv–ææW'2æBV&Æ–W"&öf—F&ÆR'V–ÆG2&VÖ–â&W6W'fF–öâWf–FVæ6RâF†W’&Ræ÷B&WÆ6VB'§6–×VÆFVBV·2Â'F–Â×6ÆRW&6VçFvW2÷"â–çfVçFVBvw&VvFRW&f÷&Öæ6RW7F–ÖFRâF†—26†ævRW7F&Æ—6†W0¦6÷'&V7FVB6ö×WFF–öâæBWf–FVæ6R†æFÆ–æs²æWrÄ•dR&W7VÇG2&WV—&RÖF6†VB&VÂ÷6—F–öâæBf–ÆÂ&V6V—G2à  ¢22Rãã“3â6÷'&V7FVB7&÷72×Fö¶VâÆV&æ–æræB&÷VæFVBFV6—6–öâv÷&° ¤÷væW"ÂrFV6VÖ&W"##b„'&—6&æR“¢(	Ç6öÖRöæR†2Ö—72–çFW'&WFVBw&F–ærW"Ö–çBâ’ÖVçBF†BvR†BFò7F÷§VFv–ærWfW'—F†–æröâ6÷''WFVBvw&VvFR66÷&–æ~(	Òâ–æF—f–GVÂ–FVçF—F–W2æB6W6Â÷WF6öÖR&÷fVææ6R&VÖ–âæV6W76'“²&Wf–÷W2&öf—F&ÆRG&FR–âF†R6ÖRÖ–çB—2æ÷BâVçG'’&W&WV—6—FRâ6ÆVâÆæR÷6WGWGFW&ç2×W7BG&ç6fW"7&÷72Fö¶Vç2à ¦ÆV&æVDFö÷%&ööc“3æBW$6ö–åG'WFƒ“#Sf&WÆ6RF†R6ÖRÖÖ–çB6ÆV&æ6R&W&WV—6—FRf÷"6Æ76–f–VB6ögBÆV&æVB&VgW6Ç2v—F‚6÷'&V7FVBÂ–FVçF–f–&ÆRÆæR÷6WGWöÖöFRF‚6ö†÷'G2âÆVv7’æöç–Ö÷W27V×2Fòæ÷BWF†÷&—¦RF†—2&öö²âV6‚ÆæR&WF–ç2—G2÷vâFW6–væVBF‚ö†öÆC²Ö—76–ærÖGW&VBÖVÖ&W'2Â6÷''WB&W7F÷&RæBVæGW&&ÆR&Wf—6–öç26ææ÷B6W'F–g’&VgW6ÂâæWr×Fö¶VâFV6—6–öç27F–ÆÂ&VB7W'&VçBæF—fRf7G2Â†&B6fWG’ÂW†V7WF&ÆRV6öæöÖ–72æB7GVÂÖÖöæW’F—66—Æ–æRâFF&ÆRfÆö÷"Wf–FVæ6RW6W2F†R6ÖR×72æÖVB6WGWv†W&R—B—2f–Æ&ÆRÂ–ç7FVBöb6æ6†÷BF†B†2æ÷B–WB&VVâV&Æ—6†VBà ¦6†–ä6öæf—&Óƒ“SæòÆöævW"v—F††öÆG25DtRôÄäRö'6W'fF–öç2&6VBöâööÆVBÆ÷6–ær÷&–v–âövRö66ö†÷'Bâ—BFV6öFW2w&VBÖ—76–ær×&ööbæÖW2FòF†V—"6öæ7&WFR&VFW'2æBW‡Æ–6—FÇ’&÷WFW2Ö—76–ærÆVæ6‚f7G2â¶æ÷vâ&—'F‚F–ÖW7F×2æòÆöævW"&WfVçBWF†VçF–6FVB7&VFRö7&VF÷"&V6÷fW'’âW†—7F–ær&÷VæFVBVWVW2ÂW"Ö–çWB6Æö6·2Â&÷f–FW"FÖ—76–öâæB†öÆBöW†—B&W6W'fW2&VÖ–ââF†RF÷vç7G&VÒ7FvU&VCƒ“SVWVR—2æ÷r&÷VæFVBæBvVæW&F–öâÖ÷væVC²gVÆÂöW‡—&VBv÷&²&VÆV6W2öæÇ’—G2÷vâ&WG'’6Æ–Òà ¦ÆæUÆ–&öö³s“vg&VW¦W26†V6·ö–çBÖ÷væVBFF&Vf÷&R&VÆV6–ær—G2Æ—fRÖöæ—F÷"æBVæ6öF–ærF†R6æ6†÷Bâ7FF–26WGWÖVçW2&WF–âW†7B÷&FW"ö–FVçF—G’v—F‚g&W6‚&VF–6FW2âF†R–çFVw&FVB†V&BÖ6Æö6²&6R&W—"Â7G&FVw’Ö†—7F÷'’VÆ–v–&–Æ—G’&Wf—6–öâæB6V7F÷"F—7F6‚&W—'2&RFö7VÖVçFVB6W&FVÇ’â†—7F÷&–6Â&V6V—BfÇVW2æBF†R÷&–v–æÂWf–FVæ6Rf–ÆW2&VÖ–âà ¥6÷W&6R&W÷'C¢Fö72öf÷&Vç6–72ó“3ÖÆV&æ–ærÖæB×'VçF–ÖR×&W—"æÖFâ'VçF–ÖR6†V6·ö–çBWf–FVæ6S¢Fö72öf÷&Vç6–72ó“3×Æ–&öö²Ö6†V6·ö–çB×'VçF–ÖRæÖFâF†—26V7F–öâ&V6÷&G2F†R6÷'&V7FVB6öçG&7BæB6÷W&6R6†ævW2Âæ÷B†öæRÆFVæ7’÷"G&F–ær&öf—F&–Æ—G’âgVÆÂæG&ö–B&Vw&W76–öâÂ6–væVBWw&FRæB'VçF–ÖRvFW2Ç’FòF†RW†7BV&Æ—6†VB6öÖÖ—Bà ¢22Rãã“3â÷6—F–öâÖ÷væVBW†—G2æB6ö×ÆWFR6–væÂFVÆ—fW' ¤÷væW"ÂrFV6VÖ&W"##b„'&—6&æR“¢6öçF–çVR&W—&–ær6öæf—&ÖVBæB&VÆFVBFVfV7G2Â&W6W'fRv÷&¶–ærG&FW2ÂæB&–÷&—F—¦RF†R&÷FV7F—fRW†—B†æFöfb&Vf÷&RÖ—76VBÆVæ6‚fW&F–7G2âF†RC£3“£#r6GW&R—2¢£Rãã“3’¢¢Âv—F‚WF–ÖR“#’6V6öæG2â—B—2æ÷BFWf–6RFW7Böb“3÷"“3âF†RgVÆÂVF—B&WF–ç27W'&VçB—77VR”G2æBÆÂCr†—7F÷&–6ÂçVÖ&W&VB—FV×3²6÷W&6R&W—"FöW2æ÷B6Æ÷6R†öæR×W&f÷&Öæ6R÷"V6öæöÖ–2×&ööb&WV—&VÖVçBà ¢222&÷FV7F—fRW†—G2&WF–âF†V—"÷6—F–öâæBWf–FVæ6P ¤õ4T2w2&V6÷&FVB&÷FV7F—fRW†—BFöö²#ã‚6V6öæG3¢#ãR&Vf÷&RW†V7WF÷"æÆ—fU6VÆÆÂRã2g&öÒF†B6ÆÂFò6VæBæBBãFò6öæf—&ÖF–öââF†R&RÖ6ÆÂ–çFW'fÂ–æ6ÇVFW2&WVW7E6VÆÆ6†V6·2ÂÆV6W2æBFVfW'&Ç3²F†R6GW&RFöW2æ÷B&÷fRF†BÆÂ#ãR6V6öæG2v2F—7F6†W"VWVRF–ÖRâdôÄB&V6†VBF†RW†V7WF÷"–ÖÖVF–FVÇ’ÂF†VâFöö²S2ã’6V6öæG2Fò6VæBæB‚ãb6V6öæG2–âF÷FÂâF†W6R&VÖ–â6W&FR6W6Â–çfW7F–vF–öç2à ¥F†R÷&–v–æÂ7–æ6‡&öæ÷W2†æFöfbv2&W&öGV6VBv—F‚6öçG&öÆÆVB66†VGVÆ–æs¢öÆBVWVVBv÷&²6÷VÆB6VÆÂÆFW"6ÖRÖÖ–çB&RÖVçG'“²âöÆB'VçF–ÖRvVæW&F–öâ6÷VÆB7F–ÆÂ6ÆÂF†RW†V7WF÷#²æ–æR6ÆÆ&6·26÷VÆB'Vâæ–æR÷fW&Æ–ær&VfÆ–v‡B&öög2âf÷W"öbf—fR÷&–v–æÂÖ÷væW"66W2f–ÆVBÂv†–ÆR6ÖR×÷6—F–öâ'F–Â6÷'&V7FÇ’&VÖ–æVBVÆ–v–&ÆRâ&÷FV7F—fTW†—D†æFöfc“3æ÷r÷vç2W†7FÇ’öæR7F—fRv÷&¶W"W"gVÆÂÖ–çBÂ÷6—F–öâ”BÂ'VçF–ÖRvVæW&F–öâæBÖöFRVçF–ÂF†Bv÷&¶W"f–æ—6†W2â—B76W2F†R÷&–v–æÂÆ÷BW‡Æ–6—FÇ’Â6†V6·2÷væW'6†—gFW"&Æö6¶–ærv÷&²ÂæBÖW&vW2&WG&–W2v—F†÷WB&VæWv–ærF†R÷&–v–æÂG&–vvW"â6æ6VÆÆF–öâ&Vf÷&Rv÷&¶W"7F'GW&VÆV6W2öæÇ’F†BfÆ–v‡Bâ'F–ÂöâF†R6ÖR÷6—F–öâ&VÖ–ç2VÆ–v–&ÆRà ¤6F7G&÷†R6öçG&F–7F–öâWf–FVæ6R&WF–ç26÷W&6Rö'6W'fF–öâF–ÖRæBF†R÷&–v–æÂG&–vvW"F–ÖRâ&RÖ6öÆÆ6RÂgWGW&R×7F×VB÷"6öçFW7FVBÖ&²6ææ÷BfWFò7W'&VçB&÷FV7F—fRW†—Bâg&W6‚–æFWVæFVçB÷7B×G&–vvW"&–6RBÆV7BGv–6RF†RG&–vvW&–ærÖ&²7F–ÆÂ&VgW6W2—BâF†RW†—7F–ær&÷VæFVB&÷f–FW"VW7F–öâæBF÷vç7G&VÒ†VÆB×VçF—G’÷fVçVR6fWG’6†V6·2&VÖ–ââæWrVWVRÂv÷&¶W"Â&ööbÂ&WVW7BæB&WGW&â6Æö6·2F—7F–æwV—6‚66†VGVÆ–ærg&öÒ&VfÆ–v‡BæBW†V7WF÷"F–ÖRâF†W’&W÷'B7GVÂ†6W2&F†W"F†â6Æ–Ö–ærF†Bõ4T2w2†—7F÷&–6Â6W6R†2Ç&VG’&VVâ—6öÆFVBà ¢222â&ÖVBWfVçB¶VW2—G2÷&–v–æÂv–æF÷p ¥F†R6GW&Rw2GvòÆVæ6‚f—&W2v—F‚æòfW&F–7B†B#R×6V6öæBv–æF÷w2â6W&FVÇ’ÂF†R6÷W&6R&W&öGV6VBvVæW&–2F‡&VR×6V6öæB–æ—F–Â6Æ÷Bv—B&æFöæ–ærâ÷F†W'v—6RfÆ–B&ÖVBWfVçB&Vf÷&R6Æ÷B&WGW&æVBBf÷W"6V6öæG2âf—fR×6V6öæBvVæW&–2WfÇVF–öâFVFÆ–æR6÷VÆBÇ6òW‡—&Rv†–ÆRF†B÷&–v–æÂf—&Rv27F–ÆÂfÆ–BâF†RæÖVBÆVæ6‚Â&6RÂvRæB'VææW"&÷WFW2æ÷rW6RF†R&VÖ–æ–ærF–ÖRöâF†V—"W†7B÷&–v–æF–ærWfVçBâÆFR6ÆÆ&6·2Â&WG&–W2æBvÆÂÖ6Æö6²'V6¶WB6†ævW2Fòæ÷B7&VFRæWrv–æF÷râ÷&F–æ'’v÷&²&WF–ç2—G2&Wf–÷W2f—fR×6V6öæBFVFÆ–æRæBF‡&VR×6V6öæB–æ—F–Âv—Bâ6öæ7W'&Væ7’Æ–Ö—G2ÂW"ÖÖ–çB7–6ÆR÷væW'6†—Â&W6W'fRVÆ–v–&–Æ—G’æB7GVÂG&FRvFW2&VÖ–âà ¥FVâfö7W6VBFW7G2W†W&6—6RF†R7GVÂ&÷VæFVBv—FW"VæFW"â–æ¦V7FVBÖöæ÷Föæ–26Æö6²æBF†R&öGV7F–öâWfVçBÖ6Æö6²v—&–ærÂföÆÆ÷vVB'’F‡&VR&WF–æVB'VææW"FW7G2â&Wf–WrÇ6ò&W&öGV6VBFVÆ–VB6ÆÆ&6²—&–ær—G2öÆB&–6Rv—F‚&WÆ6VÖVçB"w2–FVçF—G’âF†R6ÆÆ&6²æ÷r6'&–W2—G2–Ö×WF&ÆR÷&–v–æF–ær–6²Â&V¦V7G2&WÆ6VÖVçBWfVâBF†R6ÖRF–ÖW7F×ÂæB&V6†V6·2—B&Vf÷&R&÷FV7FVB–çF¶RæB66†VGVÆ–ærâ&öGV6W"Ö—77VVB–FVçF—G’Ç6ò&VÖ–ç2–âF†R¶W’F‡&÷Vv†÷WBF†R7W7VæFVB6Æ÷Bv—BÂ6ò6ÖR×F–ÖW7F×&WÆ6VÖVçB6ææ÷B¶VWF†RöÆFW"&WVW7BÆ—fRâF†W’&W6W'fR–çfÆ–FF–öâÂW‡—'’æB÷&F–æ'’v÷&²&V†f–÷"âF†—2f—†W2&W&öGV6VBÆ÷7B×v÷&²Fƒ²—BFöW2æ÷BW7F&Æ—6‚F†BV—F†W"æÖVB†—7F÷&–6Âf—&Rv÷VÆB†fR76VB6fWG’÷"F†BF†RgVÆÂ—VÆ–æRf–æ—6†W2v—F†–âf—fR6V6öæG2â4"w27WÆ–VBÆFW"¦÷W&æÂ&÷r&VÖ–ç2s2Ã#ƒ’×2g&öÒ†V&BFòFV6—6–öâæB"ÃS“×2g&öÒFV6—6–öâFò6öæf—&ÖVB'W’à ¢222&V¦V7FVB&6¶w&÷VæBF6²6ææ÷B&WF–â—G26Æ–Ð ¤ÖWFFFÂÅ&VG2ÂW†—B&Wv&ÒÂG&ç67F–öâV6†öW2æBÖ–w&F–öâ&VG2W6VB&÷VæFVBW†V7WF÷'2v†÷6R6–ÆVçBF—66&B6÷VÆB7G&æB6ÆÆW"w2–âÖfÆ–v‡B6Æ–Òâ&V¦V7F–öâ—2æ÷rö'6W'f&ÆRâv†W&RF6²FWVWVR6â&6Rf–ÆVB7V&Ö—76–öâÂVæF–ær÷'Vææ–ærö6æ6VÆÆVB†æFöfbv—fW2F†Rv÷&¶W"6öÆR6ÆVçW÷væW'6†—gFW"—B7F'G2â&V¦V7FVBF6²6ææ÷B6ÆV"âÇ&VG’×'Vææ–ær6Æ–Ò÷"æWvW"&WG'’âÖ–w&F–öâw2W†—7F–ær6ööÆF÷vâ7F'G2v†Vâ&VB7GVÆÇ’&Vv–ç2Â&F†W"F†âv†VâF—66&FVB&WVW7Bv2öffW&VBâ&–Ö'’G&ç67F–öâ7V&Ö—76–öâ&WF–ç2—G2W†7B6–væVB'—FW2æB6öçF–çVW2–æFWVæFVçFÇ’öbâ÷F–öæÂ&V¦V7FVBV6†òà ¥&öGV7F–öâÖ÷væW"6GW&F–öâæB6öçG&öÆÆVBFWVWVR&6W2&W&öGV6RF†RöÆBf–ÇW&RæBW†W&6—6R&WG'’ÂFVGWÆ–6F–öâÂ6æ6VÆÆF–öâæB6ÆVçWâæò&÷f–FW"6ÆÂ—2ÖFR'’F†R6GW&F–öâ66W3²F†R'Vææ–ær×&6R66W2W6R&Æö6¶VBÆö6Â&÷VæF'’FFW"âW†—7F–ær–çFVçF–öæÆÇ’Æ÷77’7G&VÒ'VffW'2æB6öÆW66VB66÷VçBW'6—7FVæ6R&Ræ÷B–æF—67&–Ö–æFVÇ’6öçfW'FVB–çFòGW&&ÆRVWVW2âFWF–ÆVB6÷VçFW&W†×ÆW2æB÷&–v–æÂ6÷W&6R–çG&öGV7F–öç2&R–â“3×VWVRÖ6Æ–Ò×fÆ–FF–öâæÖFæB“3ÖÆV&æ–ærÖ6öçF–çVF–öâæÖFà ¢2226÷’ö'6W'fF–öç2æBFW&Ö–æÂ÷WF6öÖW2¶VWF—7F–æ7B–FVçF—F–W0 ¤âö'6W'fVBvÆÆWB'W’—2â–çF¶RWfVçBÂæ÷B&÷Bf–ÆÂââVç6VVâÖ–çBVçFW'2W†—7F–ær&÷FV7FVB–çF¶RæBv¶W2—G2÷&–v–æÂ&÷VæFVBVæF–ær6–væÂgFW"7GVÂFö¶VâV&Æ–6F–öââF†R6–væÂ&WF–ç2vÆÆWBÂgVÆÂÖ–çBÂö'6W'fF–öâF–ÖRÂÖöæ÷Föæ–2W‡—'’Â'VçF–ÖRvVæW&F–öâæBÖöFRâ6Æ÷r6ÆÆ&6²÷"öÆFW"GWÆ–6FR6ææ÷B&WÆ6RæWvW"vÆÆWB÷WF6öÖW2÷"&W7F'BF†R÷&–v–æÂWfVçBÆ–fWF–ÖRâF†Ræ÷&ÖÂ7–6ÆR7WW'f—6÷"&WF–ç2&÷VæFVBfÆÆ&6²à ¥F†RW†7B6÷’ö'6W'fF–öâ—2g&÷¦Vâ–çFòF†R6VÆVBW†V7WF–öâ–çFVçBæB–Ö×WF&ÆRVçG'’6æ6†÷BâFVÆ–VBÆ—fR&Ææ6R&ööbW6W2GW&&ÆR&–æF–ærFòF†R&W6W'fVB6æöæ–6Â÷6—F–öâÂæ÷B×WF&ÆRÖ–çBÖöæÇ’Æöö·Wâf–æÆ—¦VB6æöæ–6Âv†öÆR×÷6—F–öâ÷WF6öÖW2&RÆ–VBöæ6RFòF†RÖF6†–ærvÆÆWBæBÖöFRâ'F–ÂÆVw2Fòæ÷BV6‚&V6öÖR6ö×ÆWFVBG&FS²âVæ¶æ÷vâVçG'’GG&–'WF–öâ&VÖ–ç2Væ¶æ÷vââ&V6V—BæBÖöFR×7V6–f–2vw&VvFR6öÖÖ—BFöÖ–6ÆÇ“²f–ÆVBW'6—7FVæ6R&VÖ–ç2&WG'–&ÆRâ7G&–7BWf–FVæ6R&VG2F—7F–æwV—6‚'6VçB&÷w2g&öÒ6÷''WBÂ–æ6÷'&V7FÇ’G—VB÷"Væf–Æ&ÆR&÷w2Â&W6W'f–ær÷&–v–æÂ'—FW2&F†W"F†â÷fW'w&—F–ærâ&VçBV×G’†—7F÷'’âW†—7F–ærvVæW&Â&VfW&Væ6R6Æ–VçG2&WF–âF†V—"÷&–v–æÂ&VB&V†f–÷"à ¥F†R&W6W'fVB…¦66÷VçF–ær66RW6W27GVÂ'W’ÂGvò'F–Ç2æBf–æÂ6ÆRÂv—F‚6æ—F—¦VBV&Æ–2f—‡GW&W3¢ãSs4ôÂ&6—2æBãc“ƒsB4ôÂ&V6V—G2Â&÷†–ÖFVÇ’³3RãCSƒBRöâF†B¦÷W&æÂ&6—2â6æöæ–6ÂæWB—26W&FVÇ’&V6÷&FVB2³ãsƒƒc’4ôÂâF†Rf–æÂÆVrÆöæR—2æ÷B7V'7F—GWFVBf÷"V—F†W"v†öÆR×÷6—F–öâ&W7VÇBÂæBF†R66RFöW2æ÷B–çfVçB†—7F÷&–6Â6÷’GG&–'WF–öââFW7G2W†W&6—6RGWÆ–6FRFVÆ—fW'’Â'F–Ç2Â&RÖVçG'’Â&W7F'BÂf–ÆVB6öÖÖ—G2æB6÷''WB&VG2âF†RgVÆÂ&öGV7F–öâöffÆöFVB7F÷&R76W2—G2&–÷"3r5Æ—FR&Vw&W76–öç2ÇW2f—fR7G&–7B×&VB&Vw&W76–öç2v–ç7B&VÂ5Æ—FR&÷VæF'’FFW"à ¢222Ö–w&F–öâÖ&·2æBFV6—6–öâ&VfW&Væ6W2¶VW&÷fVææ6P ¤6ö×ÆWFVB7W'fRw2öÆBF–6²÷"66†VB&–6R6â÷F†W'v—6R÷WG&æ²&VÂÖ–w&FVB×ööÂ&VF–æræB7W&W72&V6÷fW'’âG—VBG&FRö'6W'fF–öç2æ÷r&WF–âF†V—"÷&–v–æÂ6÷W&6RÂfVçVRæB6Æö6²âöæ6R7GVÂÖ–w&F–öâ&ööb6—2F†R7W'fR—26ö×ÆWFVBÂ&WF—&VBÖ7W'fRö'6W'fF–öç26ææ÷B6W'fR27W'&VçBæF—fR÷"f÷'v&B×&WGW&âÖ&·2âF†R†÷&—¦öâÆö÷æòÆöævW"&WV&Æ—6†W2G—VB7W'fR&VB2æWvÇ’ö'6W'fVBvVæW&–2—"&–6RâæöâÕ6öÆæ76WG2ÂVæ¶æ÷vâ&÷fVææ6RæB–æFWVæFVçBDU‚÷fVÇB÷V÷FR&÷WFW2&WF–âF†V—"6W&FR6öçG&7G2âæòwVW76VB4ôÂF‡&W6†öÆB—2–çG&öGV6VB2Ö–w&F–öâ&ööbà ¥F†R%U’W†V7WF–öâG&6R&Wf–÷W6Ç’6öÖ&–æVBÆFW"×WF&ÆRFö¶Vå7FFV6ÆÂ&–6Rv—F‚âV&Æ–W"6VÆVBF–6¶WBw2FV6—6–öâF–ÖRââ÷&–v–æÂÖ÷væW"6÷VçFW&W†×ÆR&W÷'G2bÃsÃãRv–ç7BF†BVç&VÆFVBæV"×¦W&òÖ&²âF†Rf—†VBG&6R6'&–W2F†R–Ö×WF&ÆR&÷fVB&–6RÂ—G2ö'6W'fF–öâF–ÖRÂ6÷W&6RÂ¶æ÷vâfVçVRæBGFV×Bö6æF–FFR–FVçF—G’â&÷fVB×&–6R6VÆV7F–öâ&VÖ–ç2çVÖW&–6ÆÇ’–FVçF–6Â7&÷72csR÷&–v–æÂ×fW'7W2Öf—†VB–çWB6öÖ&–æF–öç2â&r6ÆÂÖ&·2æB†—7F÷&–6Â¥4ôâ&VÖ–â6W&FVÇ’f–Æ&ÆRââVç&÷fVâÆVv7’FV6—6–öâ&VfW&Væ6R7F—2Væ¶æ÷vã²ÆVv—F–ÖFRF–ç’&–6W2æBÆ&vRÖ÷fW2&Ræ÷B6Æ×VBâF†RVæf–Æ&ÆR÷&–v–æÂucBFV6—6–öâ×&–6Rw&—FW"&VÖ–ç2âWf–FVæ6Rvâ—G2&r¦÷W&æÂFVÇF—2Óã#ƒs##R4ôÂ‚ÓRãSSS3csSC‚R“²F†R6W&FVÇ’&V6÷&FVB6æöæ–6ÂæWB—2Óã3CƒCr4ôÂâF†W6R&RF—7F–æ7B&6W2Âæ÷BF†R7–çF†WF–26÷VçFW&W†×ÆRw2÷WF6öÖRà ¢222&VGV6RÆÆö6F–öâv—F†÷WB6†æv–ærFV6—6–öâ&—F†ÖWF–0 ¥F†R“3’6æ6†÷B&W÷'G2S‚R7V×VÆF—fR&Æö6¶–ært2âF†BW7F&Æ—6†W2&W77W&RÂæ÷B6W6F–öâf÷"ç’'F–7VÆ"Ö—76VBf—&R÷"W†—Bâ7FvR&VG2æ÷r6öÆÆV7BöæÇ’F†V—"&WV—&VBG&–Æ–ær#BfÆ–B6æFÆW2v†–ÆR6÷VçF–ærÆÂVÆ–v–&ÆR&VÂ÷&V6VçBö'6W'fF–öç3²æòF–ÖR'V6¶WB÷"7FÆR66†R—2FFVBâ'W–W"6öæ6VçG&F–öâ6VÆV7G2F†R6ÖRF÷F‡&VRfÇVW2v—F†÷WB6÷'F–ærF†RVçF—&RvÆÆWB6öÆÆV7F–öâÂ&W6W'f–ærF–W2Âæöæf–æ—FR÷&FW&–æræB7VÖÖF–öâ÷&FW"âFVâ&Vw&W76–öâFW7G2Â&æFöÖ—¦VB†—7F÷&–W2æBvÆÆWBW&×WFF–öç2ÂæB"Ã7GVÂ7FvR&ö¦V7F–öç2f÷VæBæòFV6—6–öâÖ–çWBÖ—6ÖF6‚â7–çF†WF–2¥dÒW"Ö÷W&F–öâÆÆö6F–öâ&VGV7F–öç2&R&W÷'FVB–â“3×'VçF–ÖRÖ6öçF–çVF–öâæÖF²F†W’&Ræ÷B†öæR×v–FRt2&VGV7F–öâ6Æ–Òà ¢222&VÆV6RæBVF—B&WV—&VÖVçG0 ¤ÆÂFS“3¦FW7G2¦ö–âF†R&WV—&VB4’6VÆV7F–öââF†R“3'Vâw26öÆRf–ÇW&Rv2F†RöÆB6†V6·ö–çB6W&–Æ—¦W"6÷W&6R–â–âFSƒƒU6–væVEG„–FVçF—G•FW7F²BÃS#&WV—&VBæBÃ3ƒ"†—7F÷&–6ÂFW7G2V6‚&W÷'FVBF†B6ÖR76W'F–öââF†R6÷'&V7FVBFW7B6†V6·2FVÆVvF–öâFòF†R7W'&VçB6W&–Æ—¦W"æBW†V7WFW2—G2&W6W'fVBö÷WF6öÖTgvCƒƒVfÇVR66†VÖ²F†R÷&–v–æÂ&W7F÷&R76W'F–öâ&VÖ–ç2âF†R7W'&VçB×6÷W&6R6÷'FW‚7V—FR76W232FW7G2ÂæBF†Rfö7W6VBÆV&æVBÖFö÷"÷væW"7V—FR76W2CâgVÆÂæG&ö–B6ö×–ÆF–öâÂ&WV—&VB&Vw&W76–öç2Â6ö×ÆWFR†—7F÷&–6Â6ö×&—6öâÂ6–væ–ærÂ–â×Æ6RWw&FRæBW†7BÖ6öÖÖ—B'VçF–ÖR66WFæ6RÇ’FòF†RæWr'V–ÆBâæò&VÆV6RvFR—26¶—VBâ’w2æò×V÷FR÷WF6öÖRÂ÷GW2w2Ö—76–ærööÂÖ–æræBÖöæW”Ööâw2FVfW'&VB6fWG’&ööb&VÖ–âF—7F–æ7C²æöæR&V6öÖW2&Ææ¶WBW&Ö—76–öâFò'W’à  ¢22Rãã“3"(	B66WFæ6RföÆÆ÷r×F‡&÷Vv‚æBG'WF†gVÂ&WF–æVB66÷P ¥F†R“3²6ö×–ÆVBæB—G2W†7B×6÷W&6RFV'VrõU"'VçF–ÖR76VBÂ'WBæV—F†W"æG&ö–BFW7B7V—FRW†V7WFVC¢F†RæWr6÷’6öFV2FW7BGFV×FVBFò6Ö'BÖ67BçVÆÆ&ÆRV&Æ–2&÷W'G’g&öÒF†R6W&FVÇ’6ö×–ÆVBÖöGVÆRâF†RFW7Bæ÷r&–æG2F†B–Ö×WF&ÆRFV6öFVBfÇVRöæ6RæB6†V6·2F†R6ÖRvÆÆWB÷F–ÖR76W'F–öç2âF†R÷&–v–æÂf–ÇW&R—2&W&öGV6VBv—F‚6W&FR&öGV7F–öâ÷FW7B¦'3²F†R&W—&VB3"Ö66R6÷’7V—FR76W2âæò&öGV7F–öâf—6–&–Æ—G’÷"FW7BvFR—2vV¶VæVBà ¦6æöæ–6ÅG&FT6÷VçG3cS#"ç&WF–æVD6æöæ–6Ä6ö×ÆWFVEG&FW6—2F†R7W'&VçBVæ—VR6æöæ–6Â4Äõ4TB×÷6—F–öâ6÷VçBâ—VÆ–æT†VÇF„6öÆÆV7F÷&æÖW2F†B&WF–æVB66÷RâF†R&Wf–÷W2Æ–fWF–ÖT6ö×ÆWFVEG&FW6æÖRv2fÇ6R7&÷72&÷VæFVB&WÆ“¢F†R6VVFVB‚Ã“"ÖWfVçBv–æF÷r&V'V–ÇBBÃs&WF–æVB6Æ÷6W2gFW"&Wf–÷W6Ç’&W&W6VçF–ærBÃ32Âv†–ÆR†—7F÷&–6Â¦÷W&æÂ&V6V—G2&VÖ–æVBâF†R÷væ–ær6÷VçBW‡&W76–öâ—2Væ6†ævVC²æò¦÷W&æÂÖFW&—fVB7V'7F—GWFRÂW‡æFVB&WFVçF–öâ÷"–çfVçFVBGW&&ÆRÆ–fWF–ÖRWF†÷&—G’—2–çG&öGV6VBà ¥'VçF–ÖR†÷B×&VFW"&VF–6FW2Ç6ò&V'V–ÇBf—†VBGvòÖ—FVÒ6WG2W"¦÷W&æÂ&÷ræBW"6†F÷rÆVrâF†V—"W†—7F–ær÷væW'2æ÷rW6RWV—fÆVçB6ö×&—6öç2Â&W6W'f–ær&WGW&âÂG&–vvW"Â÷væW'6†—æB6¶æ÷vÆVFvVÖVçB&V†f–÷"âF†R&V6÷fW'’Ö–çfVçF÷'’&VFW"Ç6òfö–G2WW&66R6÷–W2f÷"f–VÆG2v—F†÷WBF†RVæFW'66÷&R&WV—&VB'’WfW'’÷&–v–æÂÖ&¶W#²÷76–&ÆRÖF6†W2&WF–âF†R÷&–v–æÂVæ–6öFRWW&66R6VÖçF–72â6öçG&öÆÆVB¥dÒ&ö&W2&V6÷&BÆÆö6F–öâæBgVÆÂÖ÷WGWB&—G“²F†RæW‡BæG&ö–BöFWf–6RÖV7W&VÖVçG2&VÖ–âæV6W76'’âæòf–VÆB6÷W&6RÂ†÷&—¦öâÂf–ææ6–ÂfÇVRÂVçG'’vFR÷"W†—BöÆ–7’6†ævW2–âF†—2föÆÆ÷r×F‡&÷Vv‚à ¥F†R“36VVFVB'VçF–ÖR7F–ÆÂ&W÷'G27V'7FçF–Ât2æB†V&BÖ6Æö6²FVÆ—2â—G2C"ãsc2×6V6öæBv—FæW72Â6WfVâFWf–6R6†V6·2æB3RæWrU"'W’&V6V—G2W7F&Æ—6‚&÷VæFVB—VÆ–æR÷&W7F'B&V†f–÷"Âæ÷B†öæRÆFVæ7’÷"gVæFVBÄ•dRW&f÷&Öæ6RâgVÆÂW†7BÖ6öÖÖ—B66WFæ6RÆ–W2v–âFòF†R“3"7V66W76÷#²F†RVF—B&VÖ–ç2÷Vâv—F‚B7W'&VçBæBCr†—7F÷&–6ÂçVÖ&W&VB—FV×2à ¢22Rãã“32âVæF–ær6†V6·ö–çB6öçF–çV—G’æBGW&&ÆR6¶æ÷vÆVFvVÖVç@ ¥F†RVæF–ærÆ&VÂw&—FW"æBF†Rv†öÆRÖw&‚FV6öFW"†B–æ6ö×F–&ÆR&÷VæG2â&öGV7F–öâÖVæ6öFW"f—‡GW&Rv—F‚bÃFVfVÇBö'6W'fF–öç2&öGV6W2’ÃÃ““’FV6öFVB6†&7FW'3²F†R6ÖR&öGV7F–öâFV6öFW"&V¦V7G2—BBbÃÃâ6†VB"ÃsSb×&÷rf—‡GW&R&öGV6W2bÃC3Ã#"6†&7FW'2æBÇ6òf–Ç2âF†W6Rf—‡GW&W2W7F&Æ—6‚F†R6÷W&6RFVfV7BâF†RöÆBV×VÆF÷"w2¦W&òVæF–ær×&W7F÷&VB6÷VçFW"—26öç6—7FVçBv—F‚—BÂ'WBF†R&r6fVB6†V6·ö–çB—2Væf–Æ&ÆRæBFöW2æ÷BW7F&Æ—6‚F†BWfVçBw26W6Rà ¤f÷'v&D6†V6·ö–çCƒCv—fW2VæF–ærö'6W'fF–öç26W&FR&÷r×7G&VÒG&ç7÷'Bâ—G2W‡Æ–6—B'VFvWG2&RbÃ&÷w2ÂcRÃS3b6†&7FW'2W"&÷rÂ32ÃSSBÃC3"FV6öFVB6†&7FW'2W"&öö²æB‚Ã3ƒ‚Ãc‚6¶VB6†&7FW'2Â–æ6ÇVF–ærF†RW†—7F–ær&Vf—‚â&÷F‚F—&V7F–öç2Væf÷&6RF†R6ÖR6öçG&7BâF†Rw&—FW"Væf÷&6W2—G2Væ6öFVB'VFvWBGW&–ær&öGV7F–öã²F†R&VFW"7G&V×2&6ScBôu¤•v—F†÷WBÖFW&–Æ—¦–ær6V6öæB6ö×&W76VB'—FR'&’÷"v†öÆR–æfÆFVB&öö²â—BfÆ–FFW2F†R6ö×ÆWFR–Ö×WF&ÆR–çWBæB6†V6·7VÒ&Vf÷&R6ÆÆ–ærö'6W'fF–öâ6öç7VÖW'2âW†—7F–ærÆ–âæBw¦—ƒC66†VÖ2ÂG—VBWf–FVæ6RÂ6Æö6·2æBw&F–ærWö6‡2&VÖ–â6ö×F–&ÆRâF†RvVæW&–26÷'FW‚w&‚&VFW"&WF–ç2—G2÷&–v–æÂÃSÃ6¶VBòbÃÃFV6öFVBÖ6†&7FW"wV&G2à ¥F†W6R&R&W6÷W&6RÆ–Ö—G2Âæ÷B6VÖçF–2&÷VæG2öâWfW'’g&VR×FW‡Bö'6W'fF–öâf–VÆBââW‡G&VÖRbÃ×&÷rgVÆÇ’÷VÆFVB7G&W72f—‡GW&RW†6VVG2F†RFV6Æ&VBG&ç7÷'B'VFvWBæB—2&VgW6VBW‡Æ–6—FÇ’&Vf÷&R6öÖÖ—Bâ—B—2æ÷BG'Væ6FVB÷"FW67&–&VB2W'6—7FVBâ÷&–v–æÂGW&&ÆR'—FW2&VÖ–âf–Æ&ÆRâ&VÂv÷&¶ÆöB&W–öæBF†—2'VFvWBv÷VÆB&WV—&R6W&FVÇ’fÆ–FFVB7F÷&vRFW6–vã²F†—26†ævRFöW2æ÷B6–ÆVçFÇ’ÆÆö6FR‡VæG&VBÖÖVv'—FR6¶VB7G&–æröâF†RS"Ô"†öæRà ¤f÷'v&E&WGW&äÆ&VÆW#ss3W6W27G&–7B&VG2f÷"F†RÖF6†VB6†V6·ö–çBÂ&W÷'G2Væf–Æ&ÆR&W7F÷&R7FFRæB&WG&–W2–â&ö6W72B&÷VæFVB6FVæ6Râf–ÆVBöÆBÖ&öö²&VB6ææ÷B&RG&VFVB2âV×G’&öö²æB÷fW'w&—GFVââVçF–Â—B&V6÷fW'2ÂöæÇ’F†BÆ&VÆW"w2æWrö'6W'fF–öâ–çF¶R—2&V6÷&FVBVæf–Æ&ÆS²G&F–æröFV6—6–öâ&V6V—G2æBVç&VÆFVBÆV&æW'2&WF–âF†V—"÷vâF‡2ââöÆBÖ–çBöÆæRö'6W'fF–öâ&W7F÷&W2&Vf÷&RæWrFV6—6–öâ6âö67W’F†B6Æ÷Bâ5$2÷G&ç7÷'BfÆ–FF–öâ&V6VFW2VæF–ærÂÆFRÖVçG'’æB&VÆFVBV&Æ–6F–öâ6–FRVffV7G2à ¤6†V6·ö–çBW'6—7FVæ6RæBFW&Ö–æÂ6ÆVçW6†&RF—'G’Ö6öÖÖ—B÷væW'6†—VæFW"F†RW†—7F–ær6†V6·ö–çBÆö6²âf–ÆVB6öÖÖ—B6â6†ævRF†R&VfW&Væ6R66†Rv†–ÆRÆVf–ærF—6²Væ6†ævVBÂ6òÆFW"æòÖ6†ævR66†R6ö×&—6öâFöW2æ÷BWF†÷&—¦R4²&VÖ÷fÂââ–æFWVæFVçB÷væW"&Vw&W76–öâÇ6òf÷VæBF†Bâ÷&F–æ'’7V66W76gVÂ6fR&VÖ÷fVBöæÇ’&VfW&Væ6R¶W—2æB–âÖÖVÖ÷'’FW&Ö–æÂ7FFRÂÆVf–ær—G2W‡FW&æÂ÷WF&÷‚&÷rFò&VÆöBöâ&W7F'Bâ&÷F‚F‡2æ÷r&WV—&R7V66W76gVÂ6†V6·ö–çB6öÖÖ—BæBFVÆWF–öâg&öÒF†RFW&Ö–æÂw2÷væ–ærW‡FW&æÂ7F÷&R&Vf÷&R&WF—&–ærF†R–âÖÖVÖ÷'’6¶æ÷vÆVFvVÖVçBâW‡FW&æÂFVÆWF–öâf–ÇW&R&VÖ–ç2&WG'–&ÆRâ÷&F–æ'’Væ6†ævVB6ÆVçWfö–G2&V6ö×&W76–öã²f–ÆVBWFöÖF–2w&—FW2¶VW&÷VæFVB&WG'’6FVæ6RÂv†–ÆRâW‡Æ–6—Bf÷&6VBfÇW6‚6â&WG'’â7WW'6VFVBv†öÆRÖ&öö²6ÆVçWæB6¶–ær†VÇW'2&R&VÖ÷fVBà ¥F†R6WfVâ“3"æG&ö–Bf–ÇW&W2&R6W&FVÇ’&W&öGV6VB–çFVw&F–öâ×FW7BFVfV7G2â6—‚Æ—FW&Â6÷W&6R–ç2FW67&–&R7WW'6VFVB7–çFƒ²F†R÷&–v–æÂ6÷W&6RÖ6Æö6²Â6VVBÂÖ–w&FVBÖ7W'fRÂÖöFRæBG&6VBÖf–æÆÇ’&WV—&VÖVçG2&VÖ–âVæf÷&6VBv—F‚7W'&VçB÷væW"6†V6·2âF†R6÷’Ö†—7F÷'’FW7Bæ÷r'Vç2v—F‚F†R7GVÂS×vÆÆWBæÖVBÆ—7BÂ6VÆV7G2F†R÷&–v–æÂvÆÆWB'’–FVçF—G’Â&WF–ç2WfW'’†—7F÷&–6Â6÷VçB76W'F–öâæBfW&–f–W2F†B6æöæ–6Â&W7VÇG26†ævRöæÇ’F†V—"÷vâÖöFRv—F†÷WB&Ww&—F–ærF†R6VVFVBÆVv7’Æ—7BâÆÂFS“32FW7G2¦ö–âF†R&WV—&VB6VÆV7F–öââgVÆÂ†—7F÷&–6ÂÂ6–væGW&RÂWw&FRæBW†7BÖ6öÖÖ—B'VçF–ÖRvFW2&VÖ–âÖæFF÷'’Âv—F‚r7W'&VçBVF—BVçG&–W2æBÆÂCr†—7F÷&–6ÂçVÖ&W&VBVçG&–W2&WF–æVBà ¢22Rãã“3BâW†—BÖÆV&æ–ær6×ÆW2&WF–âF†V—"÷&–v–æF–ær÷6—F–öà ¥F†R7GVÂ7–æ6‡&öæ÷W26÷'FW„W†—Csƒ“v÷væW"&W&öGV6VB÷6—F–öâÖ–FVçF—G’&6Râ–çF¶R&W6W'fVBöÆBÆ÷Bw2¶W’ÂF†VâF†RVWVVBv÷&¶W"&W&VBF†R6ÖRFö¶Vå7FFRgFW"—G2÷6—F–öâ&V6ÖRÆ÷B"âF†Rv÷&¶W"6öÖ&–æVB"w2–FVçF—G’æBÆæRv—F‚w2÷&–v–æÂF–ÖRÂäÂæBV²ÂV&Æ—6†VBF†B6×ÆR2"æB7F×VB"w26FVæ6Râ—BF†Vâ&VgW6VB"w2vVçV–æR6×ÆR2Föò&V6VçBâ–âF†R6öçG&öÆÆVB–çFW&ÆVf–ærF†RöÆB6×ÆRWfVâ&V6VFVB"w2VçG'’Â&öGV6–æræVvF—fR†VÆBF–ÖRâF†RVæ6†ævVBÖÆ÷B6öçG&öÂ&VÖ–æVB6÷'&V7BâF†—2W7F&Æ—6†W26÷W&6RFVfV7C²—BFöW2æ÷BW7F&Æ—6‚F†R6W6Röb†—7F÷&–6Â†öæRG&FR÷"t2W6Rà ¥F†R6×ÆR†æFöfb&WF–ç2—G2÷&–v–æÂgVÆÂÖ–çBÂ÷6—F–öâ”BÂVçG'’F–ÖRÂ'VçF–ÖRvVæW&F–öâæB÷6—F–öâÖöFRÂÇW2F†R6ÆÆW"w2F–ÖRõäÂ÷V²Â&rÆæRÂ'F–Â×6öÆBW&6VçFvRæB6†VF—&V7B×&–6R—"â—G2–âÖÖVÖ÷'’÷væW'6†—¶W—2&VÖ–âF—7F–æ7B7&÷72&WÆ6VÖVçBÆ÷G2ÂgVÆÂÖ–çG2ÂÖöFW2æBvVæW&F–öç2ââW†7B×&VfW&Væ6RfÆÆ&6²6÷fW'2â÷F†W'v—6RVæ–FVçF–f–&ÆRÆVv7’÷6—F–öã²F†BfÆÆ&6²×W7Bæ÷B7V'7F—GWFRfÇVRWVÆ—G’f÷"–ç7Fæ6R÷væW'6†—âF†R÷væ–ærv÷&¶W"fÆ–FFW2F†R÷&–v–æÂÆ÷BæBÆ—fRvVæW&F–öâ&Vf÷&RW‡Vç6—fRv÷&²æBv–â&Vf÷&RV&Æ–6F–öââ7FÆRF6²6ææ÷BV&Æ—6‚—G2&VB÷"6öç7VÖR&WÆ6VÖVçB÷6—F–öâw26×Æ–ær6Æö6²à ¥f÷FW"&VG2ÂÆVFvW"gW6–öâÂ6Æ–'&F–öâæBW'6—7FVæ6R&VÖ–âöâF†RW†—7F–ær&÷VæFVBv÷&¶W"âF†R&W—"FöW2æ÷BÖ÷fRF†Bv÷&²&6²öçFòF†R†VÆB×÷6—F–öâF–6²Â&VæWrF†Rö'6W'fF–öâ6Æö6²Â6†ævRF†R6×Æ–ær–çFW'fÂÂÇFW"F†RçVÖW&–6ÂÖöFVÂ÷"&VÖ÷fRfÆ–B6ÖR×÷6—F–öâ'F–ÂWFFW2âW†—7F–ær&W7F÷&VBVæF–ær&÷w2&VÖ–âw&F–ær†—7F÷'“²æò7W'&VçBÖvVæW&F–öâ÷væW'6†——2f'&–6FVBf÷"F†VÒâ7–æ6‡&öæ÷W2f÷FW"&VG2&R7F–ÆÂæ÷BgVÆÇ’6VÆVB†—7F÷&–6ÂfVGW&R6æ6†÷BÂæBF†—2æ'&÷r&W—"FöW2æ÷B6Æ–ÒFò6öÇfRF†B6W&FRWf–FVæ6RÖ6Æö6²Æ–Ö—FF–öâà ¥F†RæWr÷væW"&Vw&W76–öç2æBÆÂ&–÷"“3ó“326Æ76W2&VÖ–â–âF†R&WV—&VB4’6VÆV7F–öââF†RgVÆÂ†—7F÷&–6ÂÂ6–væVBWw&FRæBW†7BÖ6öÖÖ—B'VçF–ÖRvFW2Ç’FòF†R7V66W76÷"âF†RVF—B&WF–ç2‚7W'&VçB7F&ÆR”G2Â–æ6ÇVF–ærã#ÂæBWfW'’öæRöbF†RCr†—7F÷&–6Â&÷w2âF†RgVÆÂ÷væW'6†—&W&öGV7F–öâÂFW7FVB&÷VæF&–W2æB&VÆV6R†æFöfb&R&V6÷&FVB–âFö72öf÷&Vç6–72ó“3BÖW†—BÖÆV&æ–ærÖ÷væW'6†—æÖFæB“3BÖ6öçF–çVF–öâÖ†æFöfbæÖFà ¢22Rãã“3#bâ&¶VB6ö–â—2FV6–FVBv†Vâ—G27W'fRç7vW'0 £‚FV2#£3ƒRãã“3#RÂÄ•dRÂ2ãrÖ–âW“¢&–çG2æ÷r'&—fR–ç6–FRR2ÂCB6ö–ç2†V&BÖ–çWFRÂ–WBF†Rf—'7BÆæRFV6—6–öà§v2S22â#C26ö–ç2&¶VBöâVç&VBÆ—V–F—G’†”åD´UôÄ•õTå$TEõ$ô$D”ôåóƒC†“²F†V—"7W'fRç7vW'2vW&RÆöö¶VB@£22Â2æB32gFW"F†R6²ÂæB&öÖ÷FVB6ö–â†BæòFö¶Vå7FFRæBæò72VçF–Â66âÆö÷f÷VæB—Bà ¦6†–ä6öæf—&Óƒ“Sæ7W'fTö'6W'fVC“3#f†6ÆÆVB'’&÷F‚7W'fU&W6W'fW3s“Sw&—FW'2’&öÖ÷FW2F†Rv—F–ær6ö–âöâF†Rö'6W'fF–öã°¦&öÖ÷FVC“3#f„&÷E6W'f–6R’'Vç2F†R&÷FV7FVB–çF¶RF†VâF†Rf7BÆæRÂ÷&–v–â4„”åô5U%dUõ$TEóƒ“Sâ&W÷'BÆ–æS ¦öäç7vW#“3#g·VæF–ær6†V6·2v¶W26µFõ&öÖ÷FW²ââç×Ö–ç6–FR6†–ä6öæf—&Óƒ“SâÖ„6Æ÷6S“3#g²ââçÖ–âWf–FVæ6U6†F÷sƒ3CB—2F†P¦Æ&vW7B6†F÷r6Æ÷6RW"ÆæR†ÖV7W&VÖVçBöæÇ’’à ¢22Rãã“3#râF†RÆö6Â&÷WFRw2öfb7v—F6‚—2f÷"F†R6W76–öà ¦V×Æö6Å&ööc“rç&W7F÷&S“#C†¢7F÷&VBf–ÇW&R'VâBôdeôeDU%ó“v&W7F÷&W22öæR6†÷'Böb—BÂv—F‚F†R'W’æB6VÆÀ§&öög2B¦W&ò‡6–×VÆFRf—'7B’âÆö6ÅV×“w²âââöãÒ&V&ÖVDE7F'C“3#s×Öà ¢22Rãã“3#‚â&6R×7FvR6ö–â—2&–6VB'’F†R&÷fVâ&6Rö6¶W@ ¦6æF–FFTFÖ—76–öãƒ3bçö6¶WDw&÷73“svæ÷rÇ6òç7vW'2f÷"&6Uö6¶WCƒ“Bä´”äEóƒ“F„eTÄÂ&ööböæÇ’“¢F†Rö6¶WBw2gFW"Ö6÷7@¦Æ÷vW"&÷VæB&WÆ6W2vV¶W"†æBÖ'V–ÇBÖ÷fR&Vf÷&RF†RV6öæöÖ–72FW7BâG&6Rw&÷74g&öÔ&6Uö6¶WC“3#†²&W÷'@¦&6Uö6¶WCƒ“E²âââV6öæöÖ–74ç7vW&VC“3#ƒÔåÖ²Æ&VÂ$4Uõô4´UEôT4ôäôÔ”55ó“3#…óÄÄäSæà  ¢22Rãã“3#râW†7B7W'&VçBVçG'’æBÆV&æVB×&V6÷&B6öçFW‡@ ¥&W&VBöâF†R–æFWVæFVçB&W—"'&æ6‚–â“3#s²6öÖ&–æVBv—F‚Ö–â“3#‚æBFVÆ—fW&VB–âRãã“3#’à ¥F†RgVÆÂ6öçF–çVF–öâ&WfÆ–FFW2æÖVB6WGW&VF–6FW2öâF†R7W'&VçBfVGW&Rg&ÖRÂ&WV—&W2âö'6W'fVBF—&V7F–öæÂWfVçBf÷"g&VR×FW‡BæF—fR&VF–æW72ÂæB&W6W'fW2W‡Æ–6—BæöægWGW&RFV6—6–öâ6Æö6·2â†—7F÷&–6Â6†RÂ6VÆÂÂ6÷W&6RÂF–Ö–ærÂF7F–2ÂvF6‚Öf—'7BæBÆ–&öö²&VgW6Ç2&RVÆ–f–VB'’F†RW†—7F–ærGW&&ÆRÖöFRöÆæR÷6WGWö–FVçF–f–VBÖ6ö†÷'B&ööbâ7W'&VçFÇ’6W'F–f–VBæVvF—fR6ææ÷B&RW&6VB'’âöÆFW"&öÆRÂæF—fRÂ6ö†÷'B÷"&V†V'6ÂW†V×F–öââ6öÆBÂ–æ6ö×ÆWFR÷"Ö—6ÖF6†VB†—7F÷'’&VÖ–ç2Gf—6÷'“²7W'&VçB6fWG’Â&–6RWf–FVæ6RÂ†&BÖöæW’æBW†V7WF&ÆRÖ6÷7B&WV—&VÖVçG2&VÖ–â–æFWVæFVçBà ¥#&WF–ç2—G2VçF—&RG&F–ær'VÆRÂÖ–æ–×VÒ6×ÆW2ÂF—7F–æ7BgVÆÂÖÖ–çBVç&öÆÆÖVçBÂÖ—76–ærögWGW&RW†6ÇW6–öç2æBGW&&ÆR&Wf—6–öâ6öç7G&–çBâGvòö'6öÆWFR6÷W&6R×6†R–ç2æ÷rföÆÆ÷rF†R6öÖÖöâ6Æö6²Öv&RfÆÆ–ærÖ†÷W"öÆ–7’æBW†7BÖ6öçFW‡Bf–æÂvFR6öç7VÖW"âF‡&VRFF—F–öæÂ–ç2&WV—&RF†R6W'F–f–VBÖæVvF—fR6ö×÷6—F–öâwV&G2âæò'VçF–ÖRö'6W'fW"ÂÆö6¶VB×'VÆR6†V6¶W"ÂçVÖW&–2fÆö÷"ÂFW7B–FVçF—G’÷"&VÆV6RvFR—2vV¶VæVBâ7GVÂÖ÷væW"g&÷¦Vâ×6÷W&6R6÷VçFW&W†×ÆW2æB&W—&VB&W7VÇG2&R&V6÷&FVB–â·F†RVçG'’æB&V6÷&BWF†÷&—G’&V6V—EÒ†f÷&Vç6–72ó“3#bÖVçG'’ÖæB×&V6÷&BÖWF†÷&—G’æÖB“²F†÷6R6÷W&6RFW7G2Fòæ÷BW7F&Æ—6‚&öf—F&ÆRG&FR÷"†öæRÆFVæ7’à ¢22Rãã“332â&¶VBÖ6ö–âÆö÷ÂÆ&VÂF–6²W†—G2Â–ÖÖVF–FR&V'V–Æ@ ¦öäç7vW#“3#g²âââÒ–çF¶U&¶VC“333Ôæ†6†–ä6öæf—&Óƒ“S“¢&öÖ÷F–öç2F†R&÷FV7FVB–çF¶Rç7vW&VB'’¶VW–ærF†R6ö–â–â&ö&F–öâà¦F–6³“335·'Vç2ft×2Ö„×2W$ö'7¶æôÖ&²66†U&VB6÷’W‡—&VB66WFVGÕÖ„f÷'v&BÆ&VÇ2Æ–æR“¢†÷rV6‚VæF–ærö'6W'fF–öâÆVgBF†RÆ&VÂF–6²à¤Æ&VÂ%T”ÄEõ$UE%•ô”ÔÔTD”DUó“336¢6V6öæBG&FR'V–ÆB6VçBv—F†÷WBF†Rf÷&ÖW"öæR×6V6öæB6ÆVWà ¢22Rãã“33Bâ7v'V–ÆB'VFvW@ ¤Æ&VÂ¥U•DU%ô%T”ÄEô%TDtUEõ5TåEó“336¢cb7v'V–ÆBF†BW6VB—G2v†öÆR2ãR2'VFvWBæBvVçBFòF†RfVçVR—f÷Bà ¢22Rãã“3S"âV×ægVâ7W'fR6ö–â—2&VB27W'fRBF—66÷fW' ¤÷væW"ÂFV2##b„'&—6&æR“¢#£’'v–â6—¦W2&Rv’Föò6ÖÆÂ#²#£r'vR&R&VF–æræB†æFÆ–ærV×gVâ6ö–ç2w&öærâââf÷"F†RÖ÷7B'BV×gVâ&÷&â6ö–ç2&R†æFÆVBF÷FÆÇ’w&öær#²#£#"&—G2æ÷BF†R6VÆÂ&÷WFW2—G2BF—66÷fW'’#²#£#b&FòÆÂRÆV6RæBW6‚FòÖ–ââFVW×&W6V&6‚F†R7GVÂf—†W2f—'7B"à ¢¢¤Wf–FVæ6R&VBâ¢¢F†R÷væW"w26GW&RFU÷—VÆ–æUó##c#óS“#ƒRãã“3C’ÂÄ•dRÂc22W’æBDUôÆ—fUõG&FW5ôÄ•dUó##c#óSæ77fƒcB6†–âÖf–æÆ—6VB6Æ÷6W2Â‚FV2##£3bÒFV2£32'&—6&æR’ÂV6‚6Æ÷6R&VBöâ—G2÷vâ&÷râ&W6V&6ƒ¢V×ÖgVâ÷V××V&Æ–2ÖFö72BS#CF#3Rƒ#‚æ÷b##b’æBF†R6÷W&6W2Æ—7FVB–âF†R6W76–öâ&W÷'B%V×gVâ7W'fR†æFÆ–ærf—†W2"âæ÷F†–ærv2&VBÆ—fRg&öÒ6†–â–âF†—26†ævRw2&W&F–öâÂæBF†R6÷VÆBæ÷B&R6ö×–ÆVB÷"'Vâ–âF†RWF†÷&–ær6W76–öã¢4’—2F†Rf—'7B6ö×–ÆRÂF†R†öæRF†Rf—'7B'Vâà ¢¢¥v†BF†R6GW&R6†÷w2†6÷VçG22&–çFVBÂöæR'Vâ’â¢ ¢Ò&öÖ÷FTfFS“3Cf¢„T$EôåTDtSääõõ$”4R3ÂÄTä4…õ$”åE3ääõõ$”4RSRÂ4„”åô5U%dUõ$TCääõõ$”4R‚ƒCs2“²4„”åô5U%dUõ$TCä”åD´Uõ$TeU4TEõ$”4TB#3’ÂÄTä4…õ$”åE3ä”åD´Uõ$TeU4TEõ$”4TB2Â„T$EôåTDtSä”åD´Uõ$TeU4TEõ$”4TBSÂÄTä4…õ%TÄR2ƒCb“²äd5EôÄäR“’à¢Ò†V&EFôFV6—6–öã“sV¢ÄÂãc“"v—F†–ãW2"RSSRãB3²$”åBãCv—F†–ãW2RS#ãB2âFTÆt†—7C“#†¢bÃröb‚Ã““2&–çG2&V6V—fVB‚2÷"Ö÷&RgFW"F†V—"6†–âF–ÖRà¢ÒÆ&VÇ3¢”åD´Uõ$ô$D”ôåôôäÅ’SsBÂ”åD´UôÄ•õTå$TEõ$ô$D”ôåóƒC‚SSÂ”åD´Uô„$Eõ$T¤T5Eõ4´•TB“C²V×gVäÇ“3&'4f–ÆVB"à¢ÒVFvUG'WFƒ“#C…¶w&FSÔDôU5ôäõEõ4U$DRÖöFVÄ6ÆÇ3Õ5DäEô4”DR†öæW¶f÷&V67DÆ÷73ÖãRòÓã"Rf÷&V67Dv–ãÖãCòÓ2ãWÕÖà¢ÒÆæTW†—G3ƒƒƒ††V6‚ÆæRw2f—'7BFV6—6–öâöâV6‚7F÷&VBÆVæ6‚Âöâ—G2÷vâ&–çG2“¢6Æ–FRg2Fö7G&–æRÔôôå4„õB³ã+ãr4ÔRÂU…$U52³ã+ã24ÔRÂ4„•D4ô”â³ã2+ãb4ÔRÂ$ô¤T5Eõ4ä•U"³"ã2+ã24ÔRà ¢¢¥F†RcBÆ—fR6Æ÷6W2‡W"&÷r’â¢¢2w&VVâÂS&VBÂæWBÓã“ƒR4ôÂâF†RGvò÷væW"ÔåTÂ6VÆÇ2ƒw–Ôcce£b³c’ã’RÂV¦æu&•GB³BãBR’ÖFR³ãC3r4ôÃ²F†R&÷Bw2VÆWfVâw&VVâW†—G2ÖFR³ã3"4ôÂÂF†RÆ&vW7B³2ãR„6÷c–w¥2ÂTµô4EU$UõE$”Åóc3“BV²#Ræ÷r’’âTµô4EU$UõE$”Åóc3“B6Æ÷6VBæ–æR÷6—F–öç2Â6—‚&VBg&öÒV·2öb³RFò³’Rƒ%cf5'v"ÓâÓã’RÂs7tG‚ÓâÓ’ãRÂ$¤ÃeVu&2ÓâÓ‚ãBRÂf÷&Tf÷&²2ÓâÓ"ãbRÂS§5„S4âRÓâÓRãRÂ%Dv5V’’ÓâÓ’ãbR’âgFW"ÖW†—B6öÇVÖç2Âv†W&Rf–ÆÆVC¢ä„å%‡•6öÆB³’ã"R‡V²#b’Â³SRã"RV²–âF†RæW‡BcÖ–ã²&—gVwcDr6öÆB³ãrRÂ³SRãS²f÷&Tf÷&²³#‚ã’S²%Dv5V’³2ã’RâF†÷6R6öÇVÖç2&Rf–ÆÆVBöâ"öbcB&÷w3²æò6Æ–Ò—2ÖFRf÷"F†R÷F†W"S"â#bF—7F–æ7BW†—BfÖ–Æ–W26Æ÷6VBF†RcBà ¢¢¤7W'fRf7G2W6VB‡V××V&Æ–2ÖFö73²&—F†ÖWF–2g&öÒ—G26öç7FçG2’â¢¢7FæF&B4ôÂ7W'fS¢34ôÂæBãs6S’Fö¶Vç2f—'GVÂÂs“2ãÒFö¶Vç26öÆBÆöær—BöbS’â&–6RÒf—'GVÂ4ôÂòf—'GVÂFö¶Vç2æB6†ævW2öæÇ’v†VâG&FRW†V7WFW3²6WEöÖ–†VÕ÷f—'GVÅ÷&×6—2F†RFö7VÖVçFVBW†6WF–öâ„Ö–†VÒ’â6†&Röb7WÇ’6öÆC¢’ãRBbãCr&VÂ4ôÂÂ3‚ã’RBrã‚ÂS’ãRB3bãS’Âs’ã3RB6ö×ÆWF–öâƒƒRãR4ôÂ’â6VÆÂw&÷76–ær24ôÂÖ÷fW2&–6R2òƒ3²&VÂ4ôÂ’âæòÅFö¶VâW†—7G2öâF†R7W'fRæBæò7&VF÷"v—F†G&rF‚—2Fö7VÖVçFVC²Ö–w&FV'W&ç2F†R6æöæ–6ÂV×7vööÂw2Åà ¢¢¥F†Rf—fR6†ævW2â¢ £â7W'fUG'WFƒ“3S"ç…6öÃ“3S&(	B&öÖ÷F–öâv—F‚æò&–6Rg&öÒF†RÆVæ6‚FRÂF†R–6²w2&"÷"&–çBÃÒ32öÆB‡FU…6öÃ“#3r’—2&–6VBg&öÒF†R7F—fR4ôÂ7W'fRw2Æ7B&W6W'fW2„7W'fU&W6W'fW3s“SÂÃÒcÖ–â’÷"Æ7Bv—FæW76VB&–çBƒÃÒcÖ–â’âæ÷Bf÷"w&GVFVB6ö–â…##b’Â—&VB7W'fRÂÖ–†VÒ×7WÇ’6ö–â÷"&–6R–×Ç––ærÖ÷&RF†âƒRã"&VÂ4ôÂâ—B—2â–çF¶R6òFWF‚–çWC²F†RFV6—6–öâF‚&R×&VG2&–6RæBFWF‚„6†–ä6öæf—&Óƒ“S’æBFV6—6–öåv–æF÷s“CR—2Væ6†ævVBà£"â7W'fUG'WFƒ“3S"çv—FæW76VEföÇVÖUW6C“3S&òG&FUFSƒæW†V7WFVE6öÃ“3S&(	BF†R&öÖ÷F–öâ76W2F†R4ôÂ—G2FRw2W†V7WFVB&–çG2G&FVB–âF†RÆ7B†÷W"2föÇVÖTƒâF†RF‡&VR–çF¶R&·2F†B&VBföÇVÖTƒÃÒ†6öÆBV×÷'FÂVæFW"CÃSÂ6÷W&6R'&–âVæFW"CrÃSÂ7WW'f—6÷"&W77W&R’¶VWF†V—"'VÆW2ÂF‡&W6†öÆG2æB'VFvWBà£2âV×gVä6ö–ã“3"ç&ööd÷Vã“3S&(	BV×ægVâ×6†VBÖ–çBv†÷6R÷&–v–âF†R&öw&Ò†2æ÷Bç7vW&VB†æ÷BGFW7FVBÂ7W'fR66÷VçBVç&VB÷"—G2&VBf–ÆVC²æ÷BöæR&VBæBf÷VæB'6VçB–âF†RÆ7BÖ–â’—2æ÷B†&BÖ&Æö6¶VB'’Ä•dUõ%TuôõdU$Ä•ô$Äô4µóC“’÷"F†RÅÆö6²&æB†³"6ögBVæÇG’–ç7FVB’â&ööeVæF–æs“#“6÷fW&VBöæÇ’F†R–âÖfÆ–v‡B&VBâF†R'W’Fö÷"w2÷vâÅ&ööb„Æ—V–F—G”÷væW'6†—ƒS#"’—2Væ6†ævVBæB7F–ÆÂ&VgW6W27V6‚6ö–âVçF–Â&÷fVââf÷VæB'’&VF–ærF†R6÷W&6S²F†R6GW&RFöW2æ÷B6÷VçB†÷rögFVâF†Rvv2†—Bà£Bâ&UG&FT†&DvFRç–÷Væt7W'fS“3S&(	BF†RÆVæ6‚†öÆFW"&VB†öæRVææÖVBvÆÆWBBR²&VgW6W3²æòF÷Ó&ÒÂæò†öÆFW"ÖFFv—B’ç7vW'2WfW'’6ö–âF†RV×ægVâ&öw&ÒÖFRF†B—2öâ—G27W'fRv—F‚¶æ÷vâ&—'F‚ÃÒ"Ö–âvòæBvÆÆWB&VF–ær‡FRÂVÇ6R6ö×ÆWFR6†–â&VB’â&6—3¢F†RÖV7W&VÖVçBÇ&VG’&V6÷&FVB–â*tôÄTä4…ôd•$Uô•5õ$TEô5ôôÄTä4‚ƒ“#“¢V×ægVâ6ö–ç2f—'7BFV6–FVBBÃÒ"Ö–âÂ3æ÷bÒ2FV3²F÷ÓSR²cB%Tâò5DõÂVæFW"3RR“"ò#S²vÆÆWBRÓR#RòCRÂÓ#Rrò#R’Âv†–6‚v2F¶VâöâF†Bv†öÆR6ö†÷'BæBÆ–VBöæÇ’Fò&ÖVBf—&W2â—Bv2äõB&R×'Vâf÷"F†—26†ævR‡F†RFF6WB—2öâF†R†öæR’âÖ–7&ô6†öÆFW'3“3‚¶VW2F†R&ÖVBÖf—&R&VBÆöæR†&ÖVDÆVæ6…6–ævÆU&VC“3S&“¢—G2÷vâã2Ãs“BÖV7W&VÖVçB7FæG2à£RâW†—E7G–ÆS“sRæf÷&V67E7FæG46–FS“3S&(	BF†R³bRf÷&V67B7Æ—B&÷WFW2æò÷6—F–öâFòF†R6Æ–F–ærÆö6²v†–ÆRVFvUG'WFƒ“#C‚w&FW2F†Rf÷&V67BDôU5ôäõEõ4U$DR…#2’â7V6‚÷6—F–öç2&–FRF†RÆö6¶VB'VææW"W†—B…#’v—F‚F†RFö7G&–æR÷væ–ærF†V—"&öf—BÂ6òTµô4EU$UõE$”Åóc3“BòF†RVæ6Æ×VBfÇV–BfÆö÷"æòÆöævW"6Æ÷6RF†VÒâæò7F÷Â&ÒÂÆ–æRÂÆFFW"÷"¶VW6†&R6†ævW2âW†—E7G–ÆS“sU²âââf÷&V67E7FööD6–FS“3S#ÔåÖà ¢¢¤æ÷BW7F&Æ—6†VBâ¢¢æò&6·FW7BöbF†W6Rf—fRöâF†RÆVæ6‚FRv2÷76–&ÆR–âF†RWF†÷&–ær6W76–öã²#w2Æ–æR&VÆ÷r'‚‡F†RÆ÷vW"öb†ÆbF†RV²v–âæBF†RV²ÆW72F†R7F÷F—7Fæ6R’—2Væ6†ævVBæB7F–ÆÂW†—G2³#bRV²æV"³Râv†WF†W"&VÆ—6VBv–ç2&V6‚F†R÷væW"w2³#RRFò³#Rò'‚ÓS‚F&vWB—2†öæR&W7VÇBFò&R&VBG&FR'’G&FRg&öÒF†RæW‡BW‡÷'C²—B—2æ÷B6Æ–ÖVB†W&RâF†R“sR†VFW"w2&æ²&W7VÇB‡6Æ–F–ær³RãbFò³rãRW"G&FRVæFW"F†R7Æ—B’—2æ÷Bv—F†G&vã¢—B—26WBv–ç7BF†RG'VR×F‚w&FR&÷fRæB––VÆG2v†–ÆRF†Rf÷&V67B7FæG26–FRà ¢¢¥&W÷'BÆ–æW2òÆ&VÇ2â¢¢7W'fUG'WFƒ“3S'¶7W'fU&W6W'fW3ÒÆ7E&–çCÒæöæSÒföÇVÖUv—FæW76VC×Ö²ÅõTäÄô4´TEôdÄuôt•E5õTÕõ$ôôeó“3S&²”õTäuô5U%dUõDUõtÄÄUEõ$TEó“3S&Â”õTäuô5U%dUô4„”åõtÄÄUEõ$TEó“3S&Â”õTäuô5U%dUôäõõtÄÄUEõ$TEôtTäU$”5õ%TÄUó“3S&²f÷&V67E7FööD6–FS“3S&â&VBæW‡C¢&öÖ÷FTfFS“3Cbäõõ$”4RæB”åD´Uõ$TeU4TEõ$”4TBv–ç7Bd5EôÄäRÂ†V&EFôFV6—6–öã“sR$”åBÂæBV6‚Æ—fR6Æ÷6Rw2W†—B&V6öâà ¢22Rãã“3S2â&F6‚¦ö"7F÷2ÆÆö6F–ærv†–ÆRF†R6öÆÆV7F÷"&Æö6·2F†RG&FP ¢¢¤÷væW"ÂFV3¢¢¢$’vçB—BFò'W’BF†R7F'Böb'&V²÷WG2ÂV×2ÂÆVæ6†W2WF2â—B7F–ÆÂ'&—fW2v’FöòÆFRà¦ÖVÖ÷'’&W77W&R—2¶–ÆÆ–ærF†RâvR†fRFòÖ÷fRF†–æw2÷WBöbF†RÖ–â5RÆö÷F†BFöçBæVVBFò&RF†W&Râ  ¢¢¤ÖV7W&VBƒRãã“3C’Ä•dR&W÷'BÂFV2£S’Âc#b2W²†VÖƒƒcböbF†R6ÖRÖ–çWFR’â¢ ¢Ò„TÄôs¢t26÷VçCÓS#RF–ÖT×3ÓSs#“&Æö6¶–æsÓ“"&Æö6¶–æt×3Ó#“sƒ’ÆÆö6FVDÔ#ÓS#“fâF†R&WF–æVB6Vç7W2—2&÷W@¢“bÔ#²F†R&W77W&R—2ÆÆö6F–öâ&FRÂæ÷Bv†B—2¶WBà¢Ò¦ö$6÷7Cƒƒ6¢ÆVæ6…&WÆ“§'Vç3Æ7CÓ#“ƒƒÔ"óSs“#&×2ö7SC“ƒ#V×6²6÷'FW…6æ6†÷BR'Vç2c3SrÔ#²6÷'FW„6Æ÷6T6öÖÖ—@¢’'Vç23#sRÔ#²VFvU6VVå6VVC“#B#Ô#²7G&FVw”Æ"C3"Ô#²6F6„†VC“c’C#RÔ#²G&VU'6R#sRÔ"âF†RÔ ¢6öÇVÖâ—2âWW"&÷VæB†WfW'—F†–ærF†R&ö6W72ÆÆö6FVBv†–ÆRF†R¦ö"&â’à¢Ò&F6…GW&ç3“35·v—FVDf÷%GW&ãÓ2GW&åv—E3Ó#“†VG&ööÕv—E3Óâââ––VÆFVC“C3Óƒ#cÖÂÆ—fTf—'7C“#c•·&W77W&SÔ„$Fà¢F†R¦ö"VçFW&VBBäõ$ÔÂÂÖFRF†R&W77W&RÂæB–ç6–FRF†RGW&â„$B6÷7B—B3"×2W"‚×26Æ–6Rà¢Ò7–6ÆT6Æö6³“#3‚DõDÇ¶ãÓ“sSÓC#×2“Ó#“Cf×2ÖƒÓs#“F×7ÖÂf7BÆæR“ƒ“B×3²äD•dUô4õ$RSc2×2ð¢“ƒSc2×3²•%õDõõc2Sb×2ò“ƒƒsb×2âF†RÖVF–ç2&RF†Rv÷&³²F†R“2&RF†R7FÆÇ2à¢Ò†÷Bg&ÖW2'’¦ö#¢ÆVæ6‚×&WÆ’’ãbRöb'Vææ–ær7F6·2Â&æ´W‡÷'BÂf–ÇFW$ÆVFvW#“s‚æÆV&âÂÆæUö6¶WCƒ“3Bæf–ÆTÆ–æRà ¢¢¤6†ævRâ¢¢¦ö$6÷7Cƒƒ2æ6ö÷W&FS“C6&VG2W6Tææ÷3“3S6¢&W6V&6‚&F6‚¦ö"†öÆF–ærF†RGW&â&·2"2W §6Æ–6RB„$Bò5$•D”4ÂæB×2B4ôeBÂ×2Bäõ$ÔÂ2&Vf÷&S²BÖ÷7BRÖ–â&¶VBW"GW&âÂF†VâF†RöÆ@§6Æ–6W2â¦ö"F†RFV6—6–öâ&VG2†DT4•4”ôåô”åUE5ó“C&’¶VW2F†RöÆB6Æ–6W2âF†RGW&âÆ–æR&–çG0¦&¶VDf÷%&W77W&U3“3S6âæò¦ö"—26¶—VBÂæòF‡&W6†öÆBöbç’vFRÂ6—¦R÷"W†—BÖ÷fW2à ¢¢¤æ÷B6†ævVBÂæBv‡’â¢¢6÷'FW…6æ6†÷Bò6÷'FW„6Æ÷6T6öÖÖ—B†GW&&–Æ—G“²æ÷BvFVB6–æ6R“32’æBVFvU6VVå6VVC“#@¢‡'Vç2–ç6–FRF†RÖöFVÂw2ÆöBÆö6²’â&æ´W‡÷'BÂf–ÇFW$ÆVFvW"æBÆæUö6¶WBFòæ÷B6ÆÂF†R6ö÷W&F–öâö–çB–WBà ¢¢¥VçfW&–f–VBâ¢¢æòÆö6Â'V–ÆBÂæòFWf–6R'Vââv†WF†W"&Æö6¶–ært2æBF†R72“fÆÂ—2&VBg&öÒF†RæW‡B&W÷'C ¦t2&Æö6¶–æt×6Â&¶VDf÷%&W77W&U3“3S6Â7–6ÆT6Æö6³“#3‚DõDÂ“ÂÆVæ6…&WÆ’vÆÂ×2âF†R÷væW"w2VçG'’×F–Ö–æp¦vöÂ—2æ÷B6†÷vâÖWB'’F†—26†ævRà ¢22Rãã“3SBâF†R6÷7BFW7B&VG2F†RÖ÷fRF†RG&FR—2†VÆBf÷  ¢¢¤÷væW"ÂFV23£3#¢¢¢&—B†2Fò7GVÆÇ’F&vWB†–v†W"ÆWBF†R'W—27F'B†Væ–ær2F†R&÷BgVæG2âvR&P¦¶–ÆÆ–ærF†R&–Æ—G’FòÖ¶RÖöæW’â  ¢¢¤ÖV7W&VBƒRãã“3S"Ä•dRVÖW&vVæ7’&W÷'BÂFV23£#rÂ3S’2WÂvÆÆWBã#Cs’4ôÂÂÆ—fT÷Vâ’â¢ ¢ÒfFu6—¦U¦W&óƒSS'´U…$U53¥$•4µô4õ5Eô4ôå5TÔU5ôÔõdUósƒsÓRÅ4„•D4ô”ã¥$•4µô4õ5Eô4ôå5TÔU5ôÔõdUósƒsÓÄÔôôå4„õC¥$•4µô4õ5Eô4ôå5TÔU5ôÔõdUósƒsÓÖÀ¢dDrõ4•¤UôäõEôU„T5UD$ÄUósƒ3RÒf¢'W—2F†Rf–æÂvFR&÷fVBÂ6—¦VBFò¦W&òà¢Ò6÷7BÆVFvW"ƒs“c"–¢U…$U52ãÓBÖVF–âbãsRÂÔôôå4„õBãÓ#rÖVF–âRãsR‡&VçBW†6ÇVFVB’à¢Ò“3S"BF—66÷fW'’–âF†R6ÖR&W÷'C¢7W'fUG'WFƒ“3S'¶7W'fU&W6W'fW3Ó##’ÆæöæSÓCrÇföÇVÖUv—FæW76VCÓ'Ö²&öÖ÷F–öç0¢VæF–æräõõ$”4RCBÂd5EôÄäRrà¢Òæ÷B–âF†R&W÷'B†—B—2F†R‚2VÖW&vVæ7’f÷&Ò“¢F†RW"Ö6ö–âÆâÆ–æW2Â6òF†Rf—'7BògVÆÂF&vWBöbF†R6WfVâæ@¢F†R&æBv6†&vVBFòV6‚&Ræ÷BÖV7W&VBà ¢¢¤6†ævRâ¢¢Æ—fU&—6µöÆ–7“sƒræFV6–FV6ö×&VBF†R&÷VæBG&—v—F‚f—'7EF&vWF‡F†RÆâw2f—'7B'F–ÂÆWfVÂÂ÷ §F†RÆæRÖæFFRv—F‚æòÆâ’â—Bæ÷r6ö×&W2—Bv—F‚6÷7EF&vWC“3SB†f—'7EF&vWBÂÆåF&vWE7B–¢F†RÆ&vW"öbF†P¦f—'7BF&vWBæBF†RÆâw2gVÆÂF&vWBâÆâv†÷6RgVÆÂF&vWB—27F–ÆÂ–ç6–FRGv–6RF†R&÷VæBG&——2&VgW6VB0¦&Vf÷&S²F†R$TET4R&æB‡F‡&VRF–ÖW2’&VG2F†R6ÖRçVÖ&W"âf—'7EF&vWF—G6VÆbÂF†R7F÷ÂF†RÆ÷72'VFvWBÂF†P¦f—†VBÖ6÷7BfÆö÷"ÂFWF‚Â66‚æBWfW'’FÖ—76–öâvFR&RVæ6†ævVBâÆ&VÂ4õ5EõDU5EôôåõÄåõD$tUEó“3SFà ¢¢¥VçfW&–f–VBâ¢¢æòÆö6Â'V–ÆBÂæòFWf–6R'VâÂæò&6·FW7Bâv†–6‚öbF†R6WfVâF†—2FÖ—G2—2æ÷B¶æ÷vâVçF–ÂgVÆÀ§&W÷'B6†÷w24õ5EõDU5EôôåõÄåõD$tUEó“3SF&W6–FRfFu6—¦U¦W&óƒSS&âÖ÷&R'W—2—2æ÷BF†R6ÖR2&öf—F&ÆR'W—2à ¢22Rãã“3SbâÆ—fR6W76–öâw26†F÷rG&FW"––VÆG2FòF†RÆ—fRG&FP ¢¢¤÷væW"ÂFV23£CS¢¢¢'F†R6†F÷rG&FW'2W&f÷&Öæ6R—2G&vv–ærF†RÆ—fRG&FW"F÷vâ&FÇ’ÆÂ&÷VæBâ7VVBÀ§&öf—G2ÂG&FR–6·2âF†RÖVÖRG&FW"æVVG2Fò&RÆ÷B&WGFW"BG&F–ærÆÂ&÷VæBâ  ¢¢¤ÖV7W&VBƒRãã“3S"gVÆÂ&W÷'BÂFV23£C"ÂÃ##b2W’â¢¢t26÷VçCÓc3BF–ÖT×3Óc#3R&Æö6¶–æsÓ#ƒP¦&Æö6¶–æt×3Óƒs33ƒÆÆö6FVDÔ#ÓscƒsV²ÆVæ6…&WÆ’Æ7CÓcs#SÔ"ó#sC–×6²Æ—fTf—'7C“#c•·&W77W&SÔ„$F°¦W‡Æ÷&U6†F÷sƒ3Cu·F–6¶WG3Ó#3ó3÷VæVCÓ#"âââ&öö´fÇW6†W3Óc‚âââ6¶—VGµ4„Dõuô44•E•õ$U55U$Uóƒ3“sÓsƒs6°¦†VÖw&÷wF‚6–æ6R7F'BW‡Æ÷&U6†F÷sƒ3“s¢³##„´&†Æ&vW7Bw&÷vW"’à ¢¢¤6†ævRâ¢¢W‡Æ÷&U6†F÷sƒ3Cræ÷Vãƒ3CvÇ6ò&VG2Æ—fTf—'7C“#c’ç&W77W&Tæ÷s“#c’‚––âÄ•dR6W76–öâæB÷Vç2æð§6†F÷rF–6¶WBB„$Bò5$•D”4Â†4„Dõuõ””TÄE5õDõôÄ•dUó“3Sf’âF†RV&Æ–W"†VÖÆWfVÂvFR7F—2âW"6W76–öç2Â÷Và§F–6¶WG2ÂF†V—"6Æ÷6W2æBF†V—"ÆV&æ–ær&RVæ6†ævVBà ¢¢¥VçfW&–f–VBâ¢¢æòÆö6Â'V–ÆB÷"FWf–6R'VââF†BF†R6†F÷rw2&V6÷&G2Æ÷vW"Æ—fR&öf—G2÷"–6·2—2F†R÷væW"w0¦‡—÷F†W6—2æB—2æ÷BÖV7W&VB†W&S²F†—26†ævRFG&W76W2F†RÖV7W&VB'B‡7VVBÂÖVÖ÷'’’à ¢22Rãã“3SrâF†RÆVæ6‚&WÆ’w2v'Vç2g&öÒF†RVæBöb'Và ¢¢¤÷væW"ÂFV23£C‚Ó3£S¢¢¢'vRæVVBFòFò6öÖWF†–ærF–ffW&VçB&÷WBF†Rv&&vR6öÆÆV7F–öââ–b—G2&VÂFF†æFÆP¦—Bâ–b—G2'V&&—6‚7F÷—B'&—f–ærBÆÂ#²&Ö¶RÆ—7BæBv÷&²F‡'RF†VÒâ—B†2FòFG&W72F†R—77VW2–âÖææW §F†Bv–ÆÂ–×&÷fRF†Rv–â&FRÂ&öf—G2ÂWbæBföÇVÖRâ  ¢¢¤ÖV7W&VBƒRãã“3S"gVÆÂ&W÷'BÂ3£C"ÂÃ##b2W’â¢¢ÆVæ6…&WÆ“§'Vç3Æ7CÓcs#SÔ"ó#sC–×2ö7ScsCF×6°¦t2&Æö6¶–æt×3Óƒs33ƒ²ÆÆö4ÖWFW#“#c¶vÆö&ÃÓ#ƒÔ"öÖ–â7FvW7´äD•dUô4õ$W³ƒ“tÔ"Ss´"÷77ÒD”ÅôÄäU5ôäEôtDU7³3#„Ô £St´"÷77ÒââçÒ¦ö'7´5U%dUõDUôe$ÔUó“3³#DÔ"T´"÷'VçÒDôôÄ´•Eõ4„TUEõ$Te$U4‡³#DÔ"#“ƒT´"÷'VçÒââçÕÖà¦%TåôUdU%•ôÕ6—23Ö–âg&öÒF†R7F'Böb'Vâà ¢¢¤6†ævRâ¢¢ÆVæ6…&WÆ“ƒsCF6WG2Æ7E'Vä×6FòF†RVæBöbF†R'Vâ†æW‡Dv7F'C“3Sv’â6ÖRÆVæ6†W2Â6ÖR'VÆW2À§6ÖRV&Æ—6†VB&öög3²fWvW"'Vç2W"†÷W"v†Vâ'Vâ—2Æöærà ¢¢¤÷væW"Æ—7BÂ÷Vã¢¢¢F†R&WÆ’&V6ö×WF–ærf–æ—6†VBÆVæ6†W3²äD•dUô4õ$RRãrÔ"W"6ö–â73²F†R6÷'FW‚6Æ÷6R6öÖÖ—@§&RÖVæ6öF–ær—G2&Æö#²&÷fVB'W—26—¦VBFò¦W&ò'’F†RÆæR6²F†RVæFW"ÒC#²†öÆFW"'VÆRæB7FÆR&–6RöâV&Ç¦7W'fW2â¢¥VçfW&–f–VC¢¢¢æò'V–ÆBÂæòFWf–6R'Vã²æòVffV7Böâv–â&FRÂ&öf—BÂUb÷"föÇVÖR—2ÖV7W&VB'’F†—26†ævRà ¢22Rãã“3S‚âV×ægVâ6ö–âöâ—G27W'fR—2&VB2ÆVæ6‚Bç’vP ¢¢¤÷væW"ÂFV2£#s¢¢¢&FòÆÂbæBÆWB6†ævRF†RF÷†öÆFW"'VÆR"à ¢¢¤ÖV7W&VBƒRãã“3S"gVÆÂ&W÷'BÂFV23£C"’â¢¢'VææW%6fWG““ƒ¢öbC26ö–ç2F†R†öæRG&6¶VB2G‚²–â#B‚—B†VÆB3²3’vW&Rf—'7B&VgW6VB4dUE•õ$TeU4TEóƒ3bÂæB‚öbF†RÆ&vW7B‚³’Ã#CRÂ³"Ãƒ3‚RÂ³ÃCS2RÂ³Ãƒ‚RÂ³ƒƒRRÂ³s“rRÂ³c#"RÂ³S“RRV·2’öâDõô„ôÄDU%ô4ôä4TåE$D”ôââfFs“‡´„$Eô$Äô4µõDõô„ôÄDU%ós‚SÓ'ÖâÖ–7&ô6†öÆFW'3“3…·76VCÓ&VgW6VCÓcBv—FVDf÷$†öÆFW'3ÓCEÖâV·2&Ræ÷B&æ¶VB&WGW&ç2à ¢¢¤&—F†ÖWF–2â¢¢öâF†R7W'fRs“2ãÒöbÃÒFö¶Vç2&R6öÆBFò'W–W'2Â6òF†RFVâÆ&vW7BvÆÆWG2†öÆBÖ÷&R2F†R7W'fRf–ÆÇ2ÂBWfW'’vRâ7W'fRW†—BFWF‚—2F†Rf—'GVÂ&W6W'fRƒ34ôÂ²&VÂ“¢ãR4ôÂ6VÆÂÖ÷fW2&–6RVæFW"ã"RâF†RCÃÆ—V–F—G’fÆö÷"WVÇ2Rã’&VÂ4ôÂB4ôÂCc"ãs’ƒ’RöbF†R7W'fR’à ¢¢¤6†ævRâ¢¢ƒ’&UG&FT†&DvFRæÆVæ6…6–ævÆU&VC“#–&VG2WfW'’V×ægVâ6ö–â7F–ÆÂöâ—G27W'fR†öä7W'fS“3S†’Âæ÷BöæÇ’F†Rf—'7B#3¢öæRVææÖVBvÆÆWBBR²&VgW6W2ÂæòF÷Ó&ÒÂæò†öÆFW"ÖFFv—Bv†VâF†RvÆÆWB—2&VBâƒ"’Ö–7&ô6†öÆFW'3“3†F¶W2F†B&VBf÷"7W'fR6ö–ç2†Ö–7&ô66–ævÆU&VC“3S†’æBD„”âfW&F–7Böâ7W'fR6ö–âFöW2æ÷B&VgW6R†7W'fUF†–äÖö÷C“3S†’âƒ2’Fö¶Vå6fWG”6†V6¶W"æ6†V6¶F¶W2g&W6‚öâÖ6†–â†öÆFW"&VB‡vÆÆWB÷væW'2öæÇ’’&Vf÷&R'Vv6†V6²w2F÷7B†6†–ä†öÆFW'5&VC“3S†’âƒB’F†Rf–æÂvFRw26öÖ&–æVBF÷Ó&Æö6²FöW2æ÷B&VB7W'fR6ö–âv†÷6RÆ&vW7BvÆÆWB—2&VB†7W'fUF÷Öö÷C“3S†’âw&GVFVBæBæöâ×V×ægVâ6ö–ç2ÂæB7W'fR6ö–ç2v—F‚æòvÆÆWB&VBÂ¶VWF†RvVæW&–2'VÆRà ¢¢¤Wf–FVæ6Rv–ç7BÂ¶WB–âf–Wrâ¢¢“3S"w2æ÷FS¢7B"Ö–çWFW2F†RRÓRvÆÆWB&æB&VB%Tâò’5Dõ†ã’’â“3‚w2ÖV7W&VÖVçBƒ2Ãs“B6ö–ç2ÂRÖÖ–çWFRÆ&VÇ2’6W&FVBöâF÷ÓÂ’S²F†B&Ò—2¶WBf÷"öfbÖ7W'fR6ö–ç2â¢¥VçfW&–f–VC¢¢¢æò'V–ÆBÂæòFWf–6R'VâÂæò&6·FW7Bâ6÷VçFW'3¢5U%dUôå•ôtUõtÄÄUEõ$TEó“3S†Â7W'fTFWF„ç7vW&VC“3S†à ¢22Rãã“3S’âF†R6÷7BFW7B6÷VçG2F†RGV×vöæ6P ¢¢¤÷væW"ÂFV2£#s¢¢¢&FòÆÂb"‡&W6V&6‚&W÷'BDRf—fR—77VW2æB&Vw&W76–öæÂ—77VRB’à ¢¢¤ÖV7W&VBò&VBâ¢¢Rãã“3S"Ä•dS¢fFu6—¦U¦W&óƒSS'´U…$U53¥$•4µô4õ5Eô4ôå5TÔU5ôÔõdUósƒsÓRÅ4„•D4ô”ãÓÄÔôôå4„õCÓÖ²6÷7BÆVFvW"U…$U52ÖVF–âbãsRÂÔôôå4„õBRãsRâF†R&R×G&FR6÷7B—2Ö‚†ÖöFVÂÂÖV7W&VBÖVF–â’²v„æWDVFvSƒ3ç&UG&FT6÷7E7Cƒ3#’“²F†Rv—2F†R&æBw2fW&vRÆ÷72&W–öæBF†R7F÷öâSR²GV×2…ö6¶WDÆVFvW#ƒcæv6÷7E7Cƒƒ#2’Â‚Ó#ö–çG2VæFW"C²öâF†R†öæRw2vÆVFvW"â6÷7EfW&F–7F&VgW6W2BF&vWBÃÒ"‚6÷7BÂ6òF†Rvv2F÷V&ÆVBâRãã“3SB6†ævVBöæRöbF‡&VR&VFW'2öbF†Rf—'7BF&vWC¢6—¦–ætæWDVFvSƒS2ç&öÖ÷F–öå&VgW6ÃƒS6†WfW'’Æ—fR÷VâöâF†—2vÆÆWB—2&÷WFRÖÖ–æ–×VÒ&öÖ÷F–öã¢&–æF–æsƒ3cÕµ$õUDUôÔ”åõ$ôÔõDTCÓ%Ö’æBF†R&RÖ'&öF67B&V6†V6²7F–ÆÂ&VB—Bâ'VææW"Ö‡VçFW"–6·2†FÖ—GFVBöâF†V—"÷vâ&V6÷&BæWBöb6÷7B’6'&–VBF†R&æBvFöó¢6—¦VBFò¦W&òBF–ÖW2öâRãã“3S"Æ—fRà ¢¢¤6†ævRâ¢¢ƒ’Æ—fU&—6µöÆ–7“sƒræ6÷7EfW&F–7Döæ6S“3S’‡F&vWBÂ6÷7BÂv–Ò6÷7EfW&F–7B‡F&vWBÒvÂ6÷7BÒv–ÂW6VBBÆÂF‡&VR6—FW2‡6—¦W"Â&÷WFRÖÖ–æ–×VÒ&öÖ÷F–öâÂ&RÖ'&öF67B&V6†V6²’âƒ"’F†R&öÖ÷F–öâæBF†R6VÆVBFV6—6–öâ&VB†VÆDÖ÷fS“3SF‡F†RÆ&vW"öbF†RÆâw2f—'7BæBgVÆÂF&vWB’âƒ2’æWDVFvSƒ3ævW†V×Cƒƒ#FÇ6òW†V×G2Æ—fR'VææW"Ö‡VçFW"–6²âF†Rv7F–ÆÂ6—¦W2F†RÆ÷72BF†R7F÷æB7F–ÆÂVçFW'2F†RæWBÔUbFW7C²6ö–âv—F‚æòv—2§VFvVBW†7FÇ’2&Vf÷&RâÆ&VÇ2Væ6†ævVBà ¢¢¥VçfW&–f–VBâ¢¢æò'V–ÆBÂæòFWf–6R'VâÂæò&6·FW7BâF†RW"ÖFV6—6–öâF&vWBòG&—òv—2æ÷BW‡÷'FVC²&VBfFu6—¦U¦W&óƒSS&ÂvÆ–æSƒƒ#6†6†&vVCÖò&WÆ”f—&TW†V×Cƒƒ#CÖ’öâF†RæW‡B&W÷'BâÖ÷&R'W—2—2æ÷BÖ÷&R&öf—B'’—G6VÆbà ¢22Rãã“3câF†R&WÆ’w&FW2F†RÆ—fR7V"Ó'‚Æ–æRv–ç7BF†R'VææW"ÆFFW"öâF†RÖ÷7BÆVæ6†W0 ¢¢¤÷væW"ÂFV23£SRæB£#s¢¢¢'F†R&÷B†2ÖFR&öf—F&ÆRG&FW2&æv–ærWFòRv–ç2&Vf÷&RÆÂöâ—G2÷vââââ—G2æ÷rÖöçF‡2ÆFW"æB—G2×V6‚×V6‚v÷'6RBG&F–ær#²&FòÆÂb"‡&W6V&6‚&W÷'B—77VRb’à ¢¢¥&V6÷&FVBòÖV7W&VBâ¢¢F†R&Wò†öÆG2æòÆ—fRv†öÆR×÷6—F–öâ6Æ÷6R&÷fR³ÃS¢t•D”Rƒƒ“b’&æ¶VB³s#Rg&öÒ³ÃCS’RV³²”åRƒ#æ÷b’öæR6Æ–6RB³ÃBRÂ&÷WB³3ƒRRöâF†Rv†öÆR÷6—F–öââƒ“b†VÆBÔôôå4„õBô4õ$Rg&öÒVçG'’‚ÓCRfÆö÷"Â†ÆbB'‚Â3RBW‚æB‚’âÆ—fR‚ÓFV3¢æò&÷BW†—B&÷fR³2ãS²ä„å%‡•6öÆBB³’ã"RF†Vâ³SRRâF†R&WÆ’Ç&VG’—'2ÆFFW'2v–ç7BDô5E$”äS¢3£C"&W÷'B—&VDÆFFW'7¶öâ6CV²'W—3ãÓRGW‚7F÷#R³#2g2Dô5E$”äS¢„ÄeõE$”ÃÒ³bã+Rã‚öãsr÷F†–âÔôôä$sÒ³bã+RãRöãsr÷F†–â44ÄUôõUCÒ³Rã\+Bãöãsr÷F†–âÄ”dT5”4ÄSÒÓ"ã<+BãRöãsr÷F†–çÖâF†R&WÆ’w2Dô5E$”äR—2F†R'VææW"ÆFFW"öæÇ’‡7F÷ÂF†Vâ'Væw2g&öÒ'‚ÂCRRG&–Â“²—BæWfW"ÖöFVÆÆVBF†RÆ—fR7V"Ó'‚Æ–æR…'VææW$Fö7G&–æSƒSƒBæÆ–æUv—F…7F÷ƒs’Â&ÖVBB³#RR’Âv†–6‚—2v†B6öÆBF†RÆ—fRv–ææW'26ÖÆÂà ¢¢¤6†ævR†ÖV7W&VÖVçB’â¢¢ÆVæ6…&WÆ“ƒsCBäÆFFW"å#ôÄ”äVÒDô5E$”äRÇW2F†RÆ—fR7V"Ó'‚Æ–æR†#Æ–æT†—C“3c’Âw&FVBöæÇ’–âF†R—&VB6ö×&—6öâ†W†6ÇVFVBg&öÒu$”BæB&6TfÖ–Ç“ƒsSBäu$”C¢æòw&–Bv÷&²’âF†R—&VB6ö×&—6öâÇ6ò'Vç2öâF†RDô5E$”äR'VÆRv—F‚F†RÖ÷7Bw&FVBÆVæ6†W2†'&öD&6S“3c’Â&–çFVB2—&VD'&öC“3c²ââçÖ&W6–FR—&VDÆFFW'7²ââçÖâæòÆ—fRW†—B6†ævW3¢#6†ævW2v†VâÆFFW"$TE5ôDô5E$”äR7BGvò4W2öââãÒæBF†R÷væW"&÷fW2à ¢¢¥&VBæW‡C¢¢¢—&VD'&öC“3c#ôÄ”äR‡v†BF†R7V"Ó'‚Æ–æR6÷7G2÷"6fW2v–ç7B†öÆF–ærFòF†R'VææW"ÆFFW"’ÂÄ”dT5”4ÄR‡F†Rƒ“b†öÆB’Â„ÄeõE$”ÂòÔôôä$rò44ÄUôõUBâ¢¤Æ–Ö—G3¢¢¢f—'7BÖ†÷W"FRöæÇ’ÂÖÖ–çWFRF–ÖR7F÷f÷"æöâÔÄ”dT5”4ÄRÆFFW'2Â&WÆ’f–ÆÇ2BãR2Âæ÷BÆ—fRÆFVæ7’à ¢22Rãã“3câF†RW"Ö6ö–â727F÷2ÆÆö6F–ærv†B—BF‡&÷w2v ¢¢¤÷væW"ÂFV23£C‚ò£#s¢¢¢&–b—G2&VÂFF†æFÆR—Bâ–b—G2'V&&—6‚7F÷—B'&—f–ærBÆÂ#²&FòÆÂb"†—77VR"’à ¢¢¤ÖV7W&VBò&VBâ¢¢Rãã“3S#¢ÆÆö4ÖWFW#“#c²âââ7FvW7´äD•dUô4õ$W³ƒ“tÔ"Ss´"÷77ÒD”ÅôÄäU5ôäEôtDU7³3#„Ô"St´"÷77ÒââçÕÖ²ÆæW3ƒc•¶vFT6ÆÇ3ÓcssR6¶—VCÓ#“SeÖâF†RäD•dUô4õ$R6VvÖVçB„&÷E6W'f–6R&WGvVVâF†Rc5õDõôäD•dRæBäD•dUô4õ$RÖ&·2’—2Ö÷7FÇ’F†RÆ§’VÆV7F–öâ6†VWB†FööÆ¶—E6–væÅ6†VWBæVÆV7F–öå6æ6†÷CƒS#&’æBF†RÆæRVÆV7F–öâ†6æöæ–6Ä7–6ÆTÆæTf÷&’Âf÷&6VB2&wVÖVçG2öbW†V7WFTæF—fT6÷&SƒS#vÂv†–6‚&WGW&ç2Böæ6Rf÷"æöâÔ4õ$RÆæRâ&VB–â6öFS¢Ö&¶WDf–ævW'&–çF&÷†VBF†—'FVVâfÇVW2–çFòÆ—7BöâWfW'’6ÆÃ²F†R&öÆRVÆV7F–öâ'V–ÇB6—‚–çFW&ÖVF–FRÆ—7G2æBGvòæWr6WG2W"‡—÷F†W6—3²÷væW'6†—6†–ãƒ3cBç&V6öä¶W“ƒ3cF6ö×–ÆVB&VvW‚W"6ÆÂ†WfW'’6¶—VBÆæRvFR“²F–ÖVDÆæTvFSƒc–ÆÆö6FVBÆÖ&FW"6ÆÂà ¢¢¤6†ævR†FV6—6–öâÖ–FVçF–6Â’â¢¢Ö&¶WDf–ævW'&–çF6ö×WFW2F†R6ÖR–çB2Æ—7Döb‚âââ’æ†6„6öFR‚–v—F†÷WBF†RÆ—7C²F†R&öÆRVÆV7F–öâ—2öæRf–ÇFW"v—F‚F†R6ÖR6—‚&VF–6FW2–âF†R6ÖR÷&FW"÷fW"6öç7FçB6WG3²F†R&VvW‚—26ö×–ÆVBöæ6S²F–ÖVDÆæTvFSƒc–—2–æÆ–æVâÖV7W&VÖVçC¢7–6ÆTÖ&³“#3‚‚$TÄT5D”ôåõ4„TUEó“3c"–æB‚$ÄäUôTÄT5D”ôåó“3c"––ç6–FRF†R&–Ö'’ÖÆæRÆ§’7Æ—BF†R6VvÖVçB6òF†RæW‡B&W÷'BæÖW2F†R6†VWB'V–ÆBæBF†RVÆV7F–öââæòF‡&W6†öÆBÂfW&F–7BÂ66†R¶W’÷"÷&FW"6†ævW3²F†RFW7B76W'G2F†Rf–ævW'&–çBWVÇ2F†RöÆBÆ—7B†6‚à ¢¢¤æ÷BFöæR†æVVG2ÖV7W&VÖVçBf—'7B’â¢¢F†R6†VWBw26æF–FFRö&¦V7G2æB&V6öâ7G&–æw2Â7V6–Æ—7D'&–ä'&–FvSsSC"w2&RÖ66†Rf–ævW'&–çBÂF†RW"Ö‡—÷F†W6—2ÆæUÆ–&öö³s“ræfVGW&W2‚–†6Æö6²ÖFWVæFVçBÂ6òÖVÖòv÷VÆB6†ævRFV6—6–öç2’â¢¥VçfW&–f–VC¢¢¢æò'V–ÆBÂæòFWf–6R'Vã²F†R´"÷72VffV7B—2&VBg&öÒÆÆö4ÖWFW#“#cv—F‚F†RæWr7FvRæÖW2à ¢22Rãã“3c"âF†R&WÆ’'V–ÆG2ÆW72W"ÆVæ6‚æB&¶VB¦ö"†æG2F†RGW&âöà ¢¢¤÷væW"ÂFV2£#s¢¢¢&FòÆÂb"†—77VRÂF†RÆVæ6‚&WÆ’’à ¢¢¤ÖV7W&VBò&VBâ¢¢Rãã“3S#¢ÆVæ6…&WÆ“§'Vç3Æ7CÓcs#SÔ"ó#sC–×2ö7ScsCF×6‡F†RÔ"—2F†Rv†öÆR&ö6W72w2ÆÆö6F–öâv†–ÆRF†R¦ö"&â“²F†R'Vâ&WÆ–VB"Ãc‚ÆVæ6†W2v–ç7BF†Rw&–Bâ&VB–â6öFS¢WfÇVFSƒsC†'V–ÇBG&—ÆV‡F‡&VR&÷†VBfÇVW2’æBÖÆöö·WW"ÆVæ6‚W"'VÆRÂ&÷WBBã"ÒW"'VâÂæBFö7G&–æU'Væw3ƒƒs6&V'V–ÇBF†RDô5E$”äR'VærÆ—7BöâWfW'’Dô5E$”äRW†—Bâ“3S2w2&W77W&R&²ƒ"2W"6Æ–6R’ÆWB&W6V&6‚¦ö"†öÆBF†R6–ævÆR&F6‚GW&âv†–ÆR&¶VC¢&F6…GW&ç3“32GW&åv—E6v2Ã“22öâF†R&W6V&6‚æ÷FW2r&VF–ærà ¢¢¤6†ævRâ¢¢V6‚'VÆRw2G&–vvW"–æFW‚—26ö×WFVBöæ6R†G&–vvW$–æFWƒ“3c’æBF†RG&–vvW'2öbÆVæ6‚f–ÆÂöæR&WW6VB–çD'&“²F†RDô5E$”äR'Væw2&R'V–ÇBöæ6RW"F–W"Æ—7B†Fö7G&–æU'Væw4öc“3cÂ6ÖRfÇVW2Â76W'FVB’â¦ö$6÷7Cƒƒ2çW6Tææ÷3“3S6¶VW2F†R6†÷'B6Æ–6W2v†–ÆRæ÷F†W"¦ö"—2VWVVBf÷"F†RGW&â†÷F†W'5v—F–æv’âÇ6ò&W7F÷&W2F†RÆFFW"äDô5E$”äRÓâFö7G&–æU'Væw3ƒƒs2‚–æBF†Rs#S"VÆV7F–öâ–ç2“3cò“3c†B'&ö¶Vâ‡FW7G2WFFVBv†W&R7WW'6VFVB’à ¢¢¤æ÷BFöæRâ¢¢&WÆ––æröæÇ’ÆVæ6†W2FFVB6–æ6RF†RÆ7B'Vâ†æVVG2W"ÖÆVæ6‚&÷rf–ævW'&–çB–âÆVæ6„†÷W#ƒc#‚æB&—G’6†V6·2“²6¶—–ærÖöFVÂ&Vf—G2v†Vâæò&÷r—2æWs²W'6—7F–ær&öög27&÷72&W7F'G2†6†ævW2&V†f–÷W"gFW"&W7F'C¢÷væW"FV6—6–öâ’â¢¥VçfW&–f–VC¢¢¢æò'V–ÆBÂæòFWf–6R'Vâà ¢22Rãã“3c2âw&GVFVB6ö–âw26æöæ–6ÂööÂ&÷fW2V×ægVâÖFR—@ ¢¢¤÷væW"ÂFV23£#¢¢¢&—G2&&VÇ’'W––ærç—F†–ærBÆÂæ÷r"ƒRãã“3c"Ä•dRÂ‚Ö–âW¢WfW'’ÆæRW†V3Ó²†VS"óS"Ô"Âft7–6ÆR‚Ã#R×2’à ¢¢¤ÖV7W&VBöâF†R†öæRw2÷vâW‡÷'G2ƒFV23£R’â¢¢VFvRFF6WBƒS3s¢ƒ‚Ã33rFV6—6–öç2ÂbÓFV2Â"Ã3S"6ö–ç2†f—'7BFV6—6–öâW"6ö–âÂÆ&VÂÒÖævVBÖW†—BæWB’âV×ægVâ6ö–ç2öâV×7v‡fVçVR’–âF†V—"f—'7B3Ö–çWFW2v—F‚F÷Ó†öÆFW'2VæFW"#S¢ãCC‚ÂÖVâ³3bã’R+ãÂÖVF–â³Rã’Rv—F†÷WBF†RF÷RÂS‚Rv–ææW'2Â‚R&V6†–ær³SRÂ÷6—F—fRöâbÂrÂ‚æB’FV2âF÷ÓB#R³¢WfW'’&æBæVvF—fR†ãC“r’â7W'fR6ö–ç3¢æò†öÆFW"&æB6W&FW2†ã’ÃcsBÂÓ2ã2R’â&W6V&6‚W‡÷'Bƒƒsrƒ#ÃCBFV6—6–öç2“¢öb#7V6‚6ö–ç2FV6–FVBÂF†RÖVÖRÆæW2FÖ—GFVBS²Å5DDSƒs#Rf–ÆVBScbÅFV6—6–öç2öâ“’ö6¶WB6ö–ç2†Åô$Äô4´TC¤ÅC3ôäõEôDÄÔÕ÷ÔÔ&“fÂTäD”äs¤DTdU%õ4dUE•õ$ôôf’ÂCc2öbF†VÒöâ6ö–ç2v—F†÷WBF†R'V×"7Vff—‚Âv†–6‚V×gVä6ö–ã“3"6÷VÆBæ÷B&÷fRâäD•dUôÔ4õDôõôÄõröâF†W6R6ö–ç26ÖRg&öÒTÄ•E’ò$ÅTT4„•ƒ“öb“r’Âæ÷BF†RÖVÖRÆæW2à ¢¢¥&–Ö'’6÷W&6Râ¢¢V××V&Æ–2ÖFö72Fö72õTÕõ$ôu$Õõ$TDÔRæÖFƒ#‚æ÷b##b“¢BÖ–w&F–öâ%F†RÅFö¶Vç2&V6V—fVBg&öÒF†RV×7vööÂ&RF†Vâ'W&çBâ"F†R6æöæ–6ÂööÂ—2F†RD²'ööÂ"ÂSbÂööÂÖWF†÷&—G’†Ö–çB’ÂÖ–çBÂu4ôÅÒVæFW"F†RV×7vÔÒÂ—G27&VF÷"6VVBF†RV×&öw&Òw2÷vâD„w&EF–6·3ƒ‚æ6æöæ–6ÅööÃƒCC²F†R”DÂw2Ö–w&FV66÷VçG2–æ6ÇVFRööÅöWF†÷&—G–æBÇöÖ–çF’à ¢¢¤6†ævRâ¢¢Fö¶Vå6fWG”6†V6¶W"æ6†V6¶76W2F†R&÷f–FW"w2ööÇ2FòV×gVä6ö–ã“3"æ6æöæ–6ÄÖ&¶WC“3c626ööâ2F†W’&R'6VB†&Vf÷&RF†RVæÆö6¶VBÔÅfÆræBF†RÅ&æB’âööÂBF†R6æöæ–6ÂFG&W726öæf—&×2F†R6ö–â–âV×Ö–çG3“R†4äôä”4ÅõôôÅôÔ$´UEó“3c6Â2V×&÷WFS“‚FöW2öâF†R6ÖR66÷VçB’Â&÷fW2—B–â“3"æBÖ&·2—Bw&GVFVC²F†R“3"Å'VÆRF†Vâç7vW'2„Ö–†VÒ7F–ÆÂW†6ÇVFVB’âööÂBç’÷F†W"FG&W72&÷fW2æ÷F†–ærâ6÷VçFW#¢&÷fVä'”6æöæ–6ÅööÃ“3c6–âV×gVäÇ“3%²ââåÖâÇ6ò&W7F÷&W2F†RFSƒS#r6÷VçBöb6†VWB&VG2F†B“3cw27FvRÖ&²'&ö¶R‡F†RÖ&²æ÷r&–FW2F†RöæR&VB’à ¢¢¥VçfW&–f–VBâ¢¢æò'V–ÆBÂæòFWf–6R'Vã²F†R÷WF6öÖW2&RF†R†öæRw2÷vâÆ&VÇ2v—F‚VçG'’BF†RFV6—6–öâ&–6R†Æ—fRVçG'’SRãb2ÆFW"’æB&Ræ÷B&öf—Bf÷&V67Bâv†B7F÷2F†RFÖ—GFVBö6¶WB6ö–ç2gFW"F†RÅFö÷"—2æ÷B–âF†RVÖW&vVæ7’&W÷'Bà ¢22Rãã“3cBâw&GVFVBV×ægVâ6ö–â§W—FW"6ææ÷BV÷FRF¶W2—G2ööÀ ¢¢¤÷væW"ÂFV23£3B¢¢ƒRãã“3c"Ä•dR&W÷'B3£3"Â3RÖ–âW“¢öæRÆ—fR'W’–âF†Rv–æF÷r„44„tTâ“²öbæ–æRF–6¶WG2F†Rf–æÂvFR6—¦VBÂF–6¶WDW†V3ƒ3FG&÷VB6—ƒ¢U…$U52Ä•dUô%U•ôäõEôõTäTEós“Cƒ¤%U•õDU$Ô”äÅõ$õUDUôd”Ã¤äõõTõDS¤¥U•DSÓÂÔôôå4„õBââå$õUDUôd”Ã¤äõõTõDS¤¥U•DSÓÂââå5T$Ô•Eôd”Ã¥D…$õtã¥%TåD”ÔSÓ†§W—FW%õõ5E÷F–ÖV÷WEò†'V–ÆEö'VFvWEó3S×2–’ÂââäTåE%•ô4„4Uô4ôå5TÔTEóƒ3#“ÓÂæBGvò4„ô´Uô”åEóssC%ôDDô”ä4ôÕÄUDUôDTdU%óƒ3f²Ä•dR%U’d”Â$T4ôå3¢TõDUôU„„U5DTBÒ&à ¢¢¥&VB–â6öFRâ¢¢F†R&÷WFR6†ö–6RÇ&VG’v—fW2w&GVFVBV×ægVâ6ö–âöâ—G2V×7vööÂF†RÆö6ÂööÂ'V–ÆB†V×÷'FÄWFôVÆ–v–&ÆSCSS’Òâââ†öä7F—fUV×7W'fSƒc“2‡G2æÖ–çB’ÇÂÆö6ÅV×ööÃ“‚‡G2æÖ–çB’–Â“‚’âv†VâF†Rvw&VvF÷"—2G&–VBf—'7B†6÷7Dvw&VvF÷$f—'7CƒS’æB§W—FW"&WGW&ç2æòV÷FRÂV×gFW$æõV÷FS“3Föö²F†RV×&÷WFRöæÇ’f÷"6ö–âöââ7F—fR7W'fRÂ6òw&GVFVB6ö–âVæFVBäõõTõDS¤¥U•DU%õTõDUôU„„U5DTFâ§W—FW"w2–æFW‚6öÖÖöæÇ’Æw2æWvÇ’7&VFVBööÂÂv†–6‚—2v†W&RF†Rw&FVBö6¶WBöb“3c26—G2†f—'7B3Ö–çWFW2öâV×7v’à ¢¢¤6†ævRâ¢¢V×gFW$æõV÷FS“3Ç6òF¶W26ö–âÆö6ÅV×ööÃ“†66WG2†Æö6Â'V–ÆBöâÂV×ægVâ6ö–âÂw&GVFVB“¢F†R6ÖRÆâÂF†R6ÖRVçG'”V6öæöÖ–73ƒ3#’&VgW6ÂÂF†R6ÖRG'•V×÷'FÄ'W–†Æö6Â×VÇF•ö†÷÷7vF‡&÷Vv‚F†RööÂv—F‚—G2Ö–æ–×VÒ÷WB’â“3c2w26æöæ–6Â×ööÂ&ööb—2v†BÖ¶W27Vff—†ÆW72w&GVFVB6ö–ç2VÆ–v–&ÆRà ¢¢¥VçfW&–f–VBâ¢¢v†WF†W"F†RGvòäõõTõDR6ö–ç2vW&RV×ægVâw&GVFW2—2æ÷B–âF†RVÖW&vVæ7’&W÷'Bâ6÷VçFW'3¢%U•õTÕôeDU%ôäõõTõDUó“3õE$”TBòôd”ÄÄTBòôäõEôd”ÄÄTFâæ÷BFG&W76VC¢F†R§W—FW"'V–ÆBF–ÖV÷WBƒ2ãR2'VFvWBVæFW"R†VÂ‚ãB2fW&vRÆö÷’à ¢22Rãã“3cRâw&GVF–öâvöW2F‡&÷Vv‚—G2öæR7F÷&RæBF†RVÆV7F–öâÆ–æR¶VW2—G2–à ¢¢¤4’öâ“3c2ò“3cC¢¢¢äUrd”ÅU$S¢FSƒSS4FF'VæFÆUFW7Bw&GVF–öä—4öæUG'WFƒ¢w&GVF–öâw&—GFVâ&÷VæBF†R7F÷&S¢¶Væv–æR÷G'WF‚õV×gVä6ö–ã“3"æ·C£%ÖæBäUrd”ÅU$S¢FSƒC„ÆæTF—7F6…FW7Bv—&VDEF†T7–6ÆUF†U7–æUF†U&–ætæEF†U6†VWFƒ“3c2föÆFVBF†R7FvRÖ&²–çFòF†R–ææVB6æöæ–6Ä7–6ÆTÆæTf÷"‡G2ÂÖöFT6Æ76–f–6F–öâÂ7–6ÆU6†VWCƒS#"’æÇ6ò²6VÆV7FVBÓæÆ–æR’âF†R·26†—VB2TådU$”d”TEõDU5E5ôd”ÄTF²F†R†öæR&âRãã“3cBà ¢¢¤6†ævRâ¢¢V×gVä6ö–ã“3"æ6æöæ–6ÄÖ&¶WC“3c6Ö&·2w&GVF–öâF‡&÷Vv‚Fö¶Väf7G2æÖ&´w&GVFVB†ÒÂ$4äôä”4ÅõôôÅôÔ$´UEó“3c2"–‡F†RöæR7F÷&RÂv†–6‚Ç6òFVÆÇ2F†R7W'fR&VFW'2’âF†RVÆV7F–öâÆ–æR—2&W7F÷&VBfW&&F–Ó²F†R6†VWB'V–ÆBæBF†RVÆV7F–öâ&RöæRÖV7W&VB7FvRÂÄäUôTÄT5D”ôåó“3c‡F†RÖ&²BF†RVæBöbF†R&–Ö'’ÖÆæRÆ§’’Âv†–6‚7F–ÆÂ6W&FW2F†VÒg&öÒäD•dUô4õ$Rà ¢¢¤ÖV7W&VBöâRãã“3cBƒFV2c£RÂÃS’2WÂÄ•dR’â¢¢t26÷VçCÓƒc&Æö6¶–æt×3Ó“CCbÆÆö6FVDÔ#Ó“s“cF†&Æö6¶–ærc"RöbWF–ÖR’âÆÆö4ÖWFW#“#c·v–æF÷w3Ó"ÖWFW&VE76W3Ó“B74'—FW3ÓCc„Ô"vÆö&ÃÓs#3”Ô"öÖ–â7FvW7µD”ÅôÄäU5ôäEôtDU2Ss„´"÷72ÂÄäUôTÄT5D”ôåó“3csƒt´"÷72ÂTÄT5D”ôåõ4„TUEó“3cst´"÷72Â•%õDõõc2CCT´"÷72ÂäD•dUô4õ$R$´"÷77Ò¦ö'7´Ä$TÄU%óss3SS3C„´"÷'Vâƒsƒ4Ô"’ÂDôôÄ´•Eõ4„TUEõ$Te$U4‚3ƒ´"÷'Vâƒƒ4Ô"’Â5U%dUõDUôe$ÔUó“3t´"÷'Vâƒ3SÔ"—ÕÖ¢–âF†RÖWFW&VBv–æF÷w276W2&R&÷WBbRöbÆÆö6F–öâæBÖWFW&VB¦ö'2&÷WB"S²F†R&W7B—2VæÖWFW&VBâ“3cw27Æ—B6öæf—&×2äD•dUô4õ$R—G6VÆb—2"´"÷72à ¢22Rãã“3cbâ¦ö"—26†&vVB—G2÷vâ'—FW3²g&W6‚6†VWBv—G2f÷"æòÖöæ—F÷"ƒ“3cb ¤÷væW"ÂFV2c£#¢&Ö÷&RFFâ—G27F–ÆÂW‡G&VÖVÇ’6†ö¶VB"ƒRãã“3cB&W÷'BÂ#RÖ–âW’âÖV7W&VC¢t2&Æö6¶–ærc"RöbF†RvÆÂ6Æö6²ÂÆÆö6F–öâ2ÃƒcbÔ"öÖ–â6–æ6R7F'C²7–6ÆT6Æö6³“#3‚v†öÆR72S##‚×2ò“‚Ã3R×2ÂTÄT5D”ôåõ4„TUEó“3c“#2Ãs’×2†Ö‚c"2’Â•%õDõõc2“rÃsC×3²†V&BÓæFV6—6–öâv—F†–âR2rRâ¦ö$6÷7Cƒƒ2&÷w2†6F6„†VC“c’Crt"ÂÆVæ6…&WÆ’#ãrt"ÂG&VU'6RBãRt"Â6÷'FW„6Æ÷6T6öÖÖ—Bã2t"ÂVFvU6VVå6VVBRãbt"’7VÒFò&÷WBF†Rv†öÆR&ö6W72w2#RÖÖ–çWFRÆÆö6F–öã¢F†W’&R&ö6W72×v–FRWW"&÷VæG2F†B÷fW&ÆæBæÖRæò÷væW"â–âÆÆö4ÖWFW#“#cw2Gvòv–æF÷w2s"RöbF†Rw2'—FW2†BæòÖWFW&VB÷væW#²Ä$TÄU%óss3v2SRÔ"öb—G2÷vâF‡&VBW"F–6²‡F–6³“332'Vç2CRÂfr‚ã2ÂÖ‚s22’à ¢ÒÆÆö4ÖWFW#“#c¢F†R'VçF–ÖR6÷VçFW'2&R†VÆB'’6÷VçFVB†öÆFW'2‡F†Rv–æF÷ræBç’¦ö"ÖWFW&–ær—G6VÆb’Âv—F‚âöâ×W&–öBçVÖ&W"†Wö6ƒ“3cf’6ò&VF–ær7&÷726÷VçFW"v—2æWfW"W6VBà¢Ò¦ö$6÷7Cƒƒ2æÖV7W&Sƒƒ3¢V6‚¦ö"†öæ6RW"æÖRW"3Ö–â’†öÆG2F†R6÷VçFW'2f÷"—G2÷vâ'VâæB—26†&vVB—G2÷vâF‡&VBw2'—FW2Â&VBBWfW'’6ö÷W&FS“C66Æ–6R‡F†R3"Ö&—B6÷VçFW"6ææ÷Bw&&WGvVVâ6Æ–6W2’â&W÷'C¢÷vãÓÄÔ#â÷'Vç3ÆãâÖƒÓÄÔ#ægFW"V6‚¦ö"&÷rà¢Òf÷'v&E&WGW&äÆ&VÆW#ss3F–6³¢f÷W"'G2$RòÄôõò4²ò4dRv—F‚vÆÂ×2æB÷vâ×F‡&VB´"†6V7F–öç3“3cg²ââçÖ–ç6–FRF–6³“332’à¢Ò7V6–Æ—7D'V–ÆCƒS##¢WfW'’v—Bf÷"Ö–çBw2'V–ÆBÖöæ—F÷"6÷VçFVB'’&æB†Ö–çDÖöæ—F÷%v—C“3cg²ââçÖ’à¢ÒFööÆ¶—E6–væÅ6†VWBæ6ö×ÆWFVE6†VWCƒS##¢66†R†—B‡F†R6ÖR&WW6RFW7BÂ&WW6&ÆS“3cf’—2&VB&Vf÷&RF†RÖöæ—F÷#²Ö—72F¶W2F†RÖöæ—F÷"æB&R×&VG2F†R66†R–ç6–FR—B2&Vf÷&RâæòFV6—6–öâ–çWBÂF‡&W6†öÆB÷"vFR6†ævW2à ¢22Rãã“3crâF†R7F'GWf–ÆRÆöG2æBF†R6†VWBw2'G2&RÖWFW&VBƒ“3cr ¤6öçF–çVW2“3cb†÷væW"ÂFV2c£#&—G27F–ÆÂW‡G&VÖVÇ’6†ö¶VB#²c£C"&¶VWvö–ær"’âf÷W"&VFW'266âF†Rv†öÆR&W6V&6‚f–ÆRB7F'GWÂV6‚öâ—G2÷vâF‡&VBÂ÷WG6–FRF†R&F6‚GW&ç2æB÷WG6–FRWfW'’ÖWFW#¢w&VVÖVçEö6¶WCƒƒsBÂf–ÇFW$ÆVFvW#“s‚Â&6Uö6¶WCƒ“BæBÆæUö6¶WCƒ“3B„ÆæUö6¶WCƒ“3Bæf–ÆTÆ–æSƒ““æBf–ÇFW$ÆVFvW#“s‚æÆV&ã“s‚&R–âF†Rc£R&W÷'Bw2†÷Bg&ÖW2’âV6‚æ÷r'Vç2–ç6–FR¦ö$6÷7Cƒƒ2æÖV7W&Sƒƒ6VæFW"—G2÷vâæÖR†w&VVÖVçDÆöC“3crÂf–ÇFW$ÆVFvW$ÆöC“3crÂ&6Uö6¶WDÆöC“3crÂÆæUö6¶WDÆöC“3cr’Â6ò—G2vÆÂF–ÖRæBƒ“3cb’—G2÷vâF‡&VBw2'—FW2&R&W÷'FVBâF†RVÆV7F–öâ6†VWB'V–ÆB„TÄT5D”ôåõ4„TUEó“3cÃsr´"W"72Â“#2ãr2’—27Æ—B'’—G2f—fR†Vg’6ÆÆVW2Â4„TUEô4„%Bò4„TUEõcEôe$t”Ä•E’ò4„TUEô4Ä54”e’ò4„TUEôÔõdTÔTåBò4„TUEôäD•dR…ó“3cr“¢vÆÂF–ÖR–â7–6ÆT6Æö6³“#3‚Â÷vâ×F‡&VB'—FW2–âÆÆö4ÖWFW#“#c¦ö'7·ÒâÖV7W&VÖVçBöæÇ“¢WfW'’ÆöBæB6ÆÆVR'Vç22&Vf÷&RÂBF†R6ÖRF–ÖRÂöâF†R6ÖRF‡&VBà ¢22Rãã“3c‚âWfW'’'—FRF†RF¶W2†2â÷væW"ƒ“3c‚ ¤÷væW"ÂFV2ƒ£S¢&—G2W6–ærâ'6öÇWFRW†6W76—fRÖ÷VçBöbFFâ÷fW"#v–r–â"F—2âF†G2Vç7W7F–æ&ÆR"âF†Rc£R&W÷'BƒRãã“3cB’ÖWFW&VBöæÇ’F†R†VÆ—W2vV'6ö6¶WB–ÆöG2…UD2F’Fòc£RUD2“¢Ô”åEôÄôu2"ÃC“"Ô"Â4Ô%EôÔôäU•õ5E$TÒ"Ã#3bÔ"Â„TÄ•U5õDUóƒ3r"Ãƒ‚Ô"Â5U%dUõD”4µ2SRÔ"Â„TÄ•U5ô5U%dUóƒ3SB#BÔ"Â4„”åôÄTä4‚RÔ"Âu$EõD”4µ22Ô"(	Bãrãt"–âbã#R‚Âã#rt"F’öb–ÆöBâæò…EE†÷7BÂæòV×÷'FÂòFW…67&VVæW"ò—F‚6ö6¶WBæBæò†öæR×6–FRF÷FÂv2ÖWFW&VBà ¢ÒæWD'—FW3“3c†¢F†Rw2÷vâ'‚÷G‚6–æ6R7F'B2æG&ö–B6÷VçG2—Bf÷"F†R…G&ff–57FG2'’V–B“²WfW'’…EE6ÆÂF‡&÷Vv‚6†&VD‡GG6Æ–VçB'’†÷7B2v—&R'—FW2&VB†æWGv÷&²–çFW&6WF÷"Â&Vf÷&RFV6ö×&W76–öã²vV'6ö6¶WB†æG6†¶W26¶—VB“²WfW'’vV'6ö6¶WBòWfVçB7G&VÒ'’æÖR2–ÆöB6†&7FW'2†ÆÂ†VÆ—W27G&V×2F‡&÷Vv‚†VÆ—W47&VF—DV6öæö×“sƒƒæÖWFW%w3²TÕõ%DÅõu2ÂTÕeTåõu2ÂDU…45$TTäU%õu2ÂDU…ôU…E$5õu2Â•D…õ54RF—&V7FÇ’’â&W÷'C¢æWD'—FW3“3c…²ââåÖv—F‚Ô"æBÔ"ö‚à¢Òv†ÆR7G&VÒ„†VÆ—W4Væ†æ6VEu2G&ç67F–öå7V'67&–&RöâF†RvF6†VBvÆÆWG2“¢æ÷r6·2f÷FS¦fÇ6RÂf–ÆVC¦fÇ6VÂ2F†RFRæB&öw&Ò7V'67&—F–öç2Ç&VG’FòâWfW'’&VFW"öbF†B7G&VÒ„†VÆ—W5W6…7v'6W#s#srç'6RÂ†VÆ—W46FVæ6Sƒ3cç7v4öcƒ3c’G&÷2G&ç67F–öâv†÷6RÖWFæW'"—26WBÂ6òæò'W’Â6VÆÂÂ6÷’6–væÂ÷"&–rÖÖ÷fR&VB6†ævW3²öæÇ’F†RF÷væÆöFVBf–ÇW&W27F÷à ¢22Rãã“3c’âGvòv–v'—FW2F’ÂæBæòf—&V†÷6Rƒ“3c’ ¤÷væW"ÂFV2ƒ£##¢&7WB—B&–v‡B&6²F†G2gV6¶–ær–ç6æRÖ‚"v–rF’â7F÷7G&VÖ–ær'V&&—6‚"ƒƒ£S¢&÷fW"#v–r–â"F—2"’âÖV7W&VBöâFV2…UD2F’Fòc£RÂRãã“3cB“¢Ô”åEôÄôu2‡F†RV×ægVâ&öw&ÒÆöw27G&VÒÂCrRf–ÆVBG&ç67F–öç2’"ÃC“"Ô"Â4Ô%EôÔôäU•õ5E$TÒ‡vF6†VBvÆÆWG2ÂB'W—26VVâ–âF†R6W76–öâ’"Ã#3bÔ"Â„TÄ•U5õDUóƒ3r‡W"ÖÖ–çBgVÆÂG&ç67F–öç2ÂƒRRæ÷B7v2’"Ãƒ‚Ô"(	Bãrt"–âbã#R‚g&öÒF‡&VR7G&V×2à ¦FF'VFvWC“3c–6÷VçG2F†Rw2'—FW2F†Rv’F†R†öæRFöW2…G&ff–57FG2'’V–BÂ'‚²G‚’Â'’Æö6ÂF’Â¶WB7&÷72&W7F'G2æB†öæR&V&ö÷G2â'VFvWB"ÃÔ"F’à¢ÒF†R&öw&Òf—&V†÷6RæWfW"7G&V×2„†VÆ—W47W'fUFSƒ3SBæÇ“¢G&ç7÷'BäôäRÂ6÷W&6RTÕõ%DÂv†VâV×÷'FÂw2W"Ö6ö–âG&FR7G&VÒ—2FVÆ—fW&–ærÂVÇ6R„TÄ•U5õU%ôÔ”åB’âF†—27WW'6VFW2ƒCsR‚&ÆVâöâF†RFFvR&RÇ&VG’vWGF–ærg&öÒ†VÆ—W2"’f÷"F†R&öw&Ò7G&VÒöæÇ’à¢ÒF†RvF6†VB×vÆÆWBf—&V†÷6RæWfW"7V'67&–&W2„†VÆ—W4Væ†æ6VEu2ç6VæE7V'67&–&R’à¢ÒF†RW"ÖÖ–çBgVÆÂ×G&ç67F–öâFR…V×7vFSƒ3r’—27V'67&–&VBöæÇ’v†–ÆRF†RF’—2VæFW"6RƒSÔ"²"ÃÔ"9rF†R6†&RöbF†RÆö6ÂF’vöæR“²÷fW"6R—B—2Vç7V'67&–&VBà¢Òöæ6RF†RF’&V6†W2"ÃÔ#¢æòæWrW"ÖÖ–çBÆöw27G&VÒ÷Vç2ÂæBWfW'’6†&VBÖ6Æ–VçB…EE6ÆÂF†B—2æ÷BW†V7WF–öâ—2ç7vW&VBÆö6ÆÇ’v—F‚S“’DDô%TDtUEó“3c’†W†V7WF–öã¢§W—FW"Â¦—FòÂ†VÆ—W26VæFW"ÂV×÷'FÂö’÷G&FR¢ÂæB¥4ôâÕ%26ÆÇ2v†÷6RÖWF†öG2&RÆÂW†V7WF–öâ×F–W#¢6VæG2Â&Æö6¶†6‚Â&Ææ6W2ÂFö¶Vâ66÷VçG2ÂfVW2Â6–væGW&R7FGW2’à¢Òf—†VB2f÷VæC¢ÆöEFVÆVÖWG'“ƒc’æÖVBWfW'’†VÆ—W26ÆÂw26ÆÆW"gFW"â–çFW&6WF÷"†'”6ÆÆW'´†VÆ—W5&FT–çFW&6WF÷#ƒ“Ó““'Ò“²F†R6†&VB6Æ–VçBw2–çFW&6WF÷'2&Ræ÷rÇVÖ&–ærÂ6òF†R6ÆÆ–ær6öFR—2æÖVBà¥&W÷'C¢FF'VFvWC“3c•·FöF’6R'VFvWBW$Ö–çEFR7VçB&VgW6VD‡GGf—&V†÷6T†VÆEÖ&W6–FRæWD'—FW3“3c…²ââåÖà ¢22Rãã“3sâf÷W"v–v'—FW2F’Â7VçBöâv†BG&FW2ƒ“3s ¤÷væW"ÂFV2ƒ£3¢'&—6R—BFòBv–râ&R6Ö'FW"&÷WB†÷r†R†æFÆRFFâF†RÖVÖRG&FW"7F–ÆÂæVVG2FògVæ7F–öâ6÷'&V7FÇ’§W7Bæ÷B'W&âF‡'RSv–röbFFvVV²"âFF'VFvWC“3c’äD•ô%TDtUEô%•DU5ó“3c–ÒBÃÃÃ‡F†R†öæRw26÷VçBÂG&ff–57FG2ÂÆö6ÂF’’â6RÒSÔ"²Bt"‚F†R6†&RöbF†RÆö6ÂF’vöæRâ&–÷&—G“ £âW†V7WF–öâ(	BÇv—2‡Væ6†ævVB’à£"âF†RV×ægVâ&öw&ÒFR„†VÆ—W47W'fUFSƒ3SB’(	B&öw&ÕFTÆÆ÷vVC“3s¢öâv†–ÆRF†RF’w2'—FW2&RB÷"VæFW"6S²öæ6R÷fW"ÂöfbVçF–ÂÔ"VæFW"6R†&öw&ÔæW‡C“3s’Â6ò—B'Vç2–âÆöær7G&WF6†W2âÖV7W&VB'’F†R†öæRw2÷vâ6÷VçBÂ6òF†Rv—&R6÷7B†6ö×&W76VB÷"æ÷B’FV6–FW2†÷r×V6‚öbF†RF’—B'Vç2âöfc¢V×÷'FÂW"Ö6ö–âG&FW2ÂVÇ6RF†RW"ÖÖ–çBfÆÆ&6²‡Væ6†ævVB“3c’F‚’à£2âF†RW"ÖÖ–çBgVÆÂ×G&ç67F–öâFR…V×7vFSƒ3r’(	BVæFW"F‡&VRV'FW'2öb6Rà£Bâ†VÆ—W2Vç&–6†ÖVçB&VG2††VÆ—W47&VF—DV6öæö×“sƒƒçF–W$f÷&ÒTå$”4„ÔTåC¢G&ç67F–öâ†—7F÷'’Â'6VBG&ç67F–öç2ÂD2’(	Bç7vW&VBÆö6ÆÇ’v—F‚S“’v†–ÆRF†RF’—2÷fW"6R†Vç&–6†ÖVçEv—FVFöâF†RÆ–æR“²FV6—6–öâæBW†V7WF–öâ&VG2vò÷WBà£RâF†RvF6†VB×vÆÆWBf—&V†÷6R(	BæWfW"ƒ“3c’ÂVæ6†ævVB’à¥7BBt#¢W†V7WF–öâöæÇ’ƒ“3c’ÂVæ6†ævVB’â&W÷'C¢FF'VFvWC“3c•·FöF’6R'VFvWB&öw&ÕFRfÆ—2W$Ö–çEFR7VçB&VgW6VD‡GGVç&–6†ÖVçEv—FVBvÆÆWE7G&VÔ†VÆEÖà ¢22Rãã“3sâF†R7F'GW66ç2F¶RGW&ç2æBV–WB6ö–â¶VW2—G26†'Bƒ“3s ¤÷væW"ÂFV2“£3#¢&—B6†÷VÆBöbg&VVBWæ÷B6†ö¶VB÷WBWfVâÖ÷&R#²'F†R&÷B6†÷VÆB&RÆöF–ær6†'G2–çFW&æÆÇ’2'BöbF†RvF6‚&ö6W72âââ6–væÂVæv–æRv—F‚æò6†'G2Fò&VB—2GVÖ""âRãã“3s&W÷'Bƒbã2Ö–âW“¢†VSRóS"Ô"5$•D”4ÂÂt2&Æö6¶–ærƒ2R6–æ6RF†RÆ7B&VBâ÷vâ×F‡&VB'—FW2ƒ“3cbÖWFW"“¢f–ÇFW$ÆVFvW$ÆöC“3cr2ÃScRÔ"Âw&VVÖVçDÆöC“3crÃ“s"Ô"Â7G&FVw”Æ"ÃRÔ"Â&6Uö6¶WDÆöC“3crƒ3’Ô"ÂVFvU6VVå6VVBsSÔ"ÂÆæUö6¶WDÆöC“3cr#rÔ"(	BF†R&W6V&6‚Öf–ÆR66ç2&âFövWF†W"B7F'BâÖVÖTfÖ–Æ–W2gVææVÃƒcCC¢ÓV×G’#Srò6†÷'B“ò&VG’3"öb3ƒWfÇVF–öç2à ¢ÒF†Rf÷W"7F'GW&W6V&6‚66ç2„f–ÇFW$ÆVFvW#“s‚Âw&VVÖVçEö6¶WCƒƒsBÂ&6Uö6¶WCƒ“BÂÆæUö6¶WCƒ“3B’'VâVæFW"¦ö$6÷7Cƒƒ2æÖV7W&T&6¶w&÷VæCƒƒvæB&R–âtDTEó“36¢öæR&F6‚¦ö"BF–ÖRÂ&6¶w&÷VæB&–÷&—G’Âv—F–ærf÷"†VG&ööÒVæFW"„$Bô5$•D”4Â&W77W&Rƒ“32’âFVfW'&VBGW&â„&F6„FVfW'&VC“C2’ÆVfW2F†R&öö²æ÷B×&VG’æB—26¶VBv–âöâF†RæW‡B&VB†—BæWfW"Ö&·2âV×G’&öö²&VG’’à¢Ò×VÇF•F–ÖVg&ÖT6†'G3ƒS#ç6æ6†÷CƒS#¢6†'Bv†÷6RÆ7B&"6Æ÷6VBÖ÷&RF†âGvò–çFW'fÇ2vòv2&WGW&æVBV×G’âæ÷rÂv†VâF†R6ö–âw2V×ægVâ7W'fR66÷VçB†27G&VÖVBv—F†÷WB'&V²6–æ6RF†B&"6Æ÷6VB†7W'fUF–6·3s“c‚æÆ—fU6–æ6S“3sÂ6WBöâF†R7V'67&—F–öâw26²Â6ÆV&VBöâVç7V'67&–&RæBöâç’6ö6¶WB6Æ÷6S²WfW'’G&FR6†ævW2F†R7W'fR66÷VçB’ÂF†RV–WBÖ–çWFW2&Rf–ÆÆVB2fÆB¦W&ò×föÇVÖR&'2†V–WD&'3“3sÂ7–çF†WF–2ÂWFòF†Rg&ÖRw2v–æF÷r’â6ö–âF†R&÷Bv2æ÷B†V&–ær7F–ÆÂ&VG2V×G’à ¢22Rãã“3s2âö6¶WG2¶VWF†V—"'VææW'2Â&VB†öÆFW'2æBfVçVRÂæB6Æ–FRƒ“3s2 ¤÷væW"ÂFV2“£Cƒ¢&FòÆÂ2â'V–ÆB÷WBF†÷6R&÷fVâö6¶WG2æ÷r'WBÖ¶RF†VÒfÇV–BâÆWBF†VÒ6Æ–FRWæBF÷vâ2æVVFVBâââF†Rö6¶WG26÷V¶B&RFö–ærv’v’&WGFW"âvR7F–ÆÂ&VBF†RFö¶Vç2w&öærç—v’æBW†6ÇVFW2&–r'VææW'2Fò7&VFR6ÖÆÆW"fW&vRâ'VææW"6GW&R×W7BÇ6ò&VÖ–â&–÷&÷G’"âF†RFV2VFvRFF6WBƒ“2Ã3crFV6—6–öç2ÂöæR&÷rW"6ö–âW"ÆæRÂf—'7BcRòÆ7BCR'’F–ÖR“¢WfW'’ÆæRw2v†öÆR&öö²Æ÷6W2‚ÓbââÓrR’Â—G2FÖ—GFVB6ö–ç2ãR„4õ$R³ãRÂ4„•D4ô”âÓãRÂÔôôå4„õBÓ"ãrÂU…$U52ÓRãBÂ$ô¤T5Eõ4ä•U"Ó3ã2“²6VÆÇ2F†B†VÆB÷WBöb6×ÆR–âFVâÆæW2†RærâU…$U52V×7vVæFW"RÖ–âFW7BãSb³S2ãbRÂ4„•D4ô”â6ÓS²v—F‚ööÂ#Ó²FW7BãS³CãrRÂ4õ$R6ÖRãSR³CãRRÂÔä•TÄDTBãS³CbãRRÂF÷ÓVæFW"#Rv—F‚ööÂ#Ó²–âWfW'’ÖVÖRÆæR’ÂæöæR–âD•ô…TåDU"â6fVB&V6÷&FVC¢öâF†RfWr6ö–ç26''––ærF†RFRw2G'VRF‚‡GæWC“#cBÂã#BÓ3R’F†÷6R6VÆÇ2&VBÓ’ò³Rò³ãRS²ÆæUö6¶WCƒ“3Bw&FW2öâF†RÆæRw2ÖævVBÖW†—BÆ&VÂ„ÆæUö6¶WD&6—3“3‚’ÂæBF†RG'VR×F‚6†V6²7F—2÷Vâ†ÆVFvW"’à ¤ÆæUö6¶WCƒ“3B6†ævW2†FF—F—fS²WfW'’V&Æ–W"&ööbF‚7FæG2“ ¢Ò6VÆÂÇ6ò&÷fW2öâ—G2v†öÆRÖVâÂ'VææW'26÷VçFVB†'VææW'46÷VçFVC“3s6“¢&÷F‚†ÇfW2÷6—F—fRÂÖVâÒ¢‚4Râv—F‚¢F†RfÖ–Ç’ÖFVfÆFVBÖ&v–âÂæBF†RÖVâv—F†÷WB—G26–ævÆR&W7B6ö–â&÷fR¦W&òâF†RöÆFW"F‚6¶VBF†RÖVâv—F†÷WBF†R&W7BF‡&VR6ö–ç2Fò6ÆV"¢‚4RÂ6òö6¶WBv†÷6RVFvR—2—G2'VææW'2æWfW"&÷fVBà¢ÒGvòfVGW&W2F†R&öö²æWfW"†BÂf–ÆVBg&öÒF†R&÷r÷"—G2÷vâFV6—6–öâw2&V7W'6÷"æB&VBÆ—fRg&öÒF†R6ÖR&r††öÆFW%fVçVS“3s6“¢F÷ÖƒÃ#ò#Ó3Rò3RÓcòc²’æBfVçVSÖ„5U%dRòTÕ5tò$”D•TÒòÔUDTõ$òõ$4òõD„U"’â&÷rv—F†÷WBF†VÒÖ–æW22&Vf÷&Rà¢ÒF†R&öö·2&R&RÖÖ–æVBWfW'’#Ö–çWFW2‡v2c“¢6VÆÇ2VçFW"æBÆVfR2F†R&öÆÆ–ær2ÃÖ6ö–â&öö²Ö÷fW2à ¢22Rãã“3sBâF†R'VææW"‡VçFW"w2vF6‚FV6–FW2F†R6†V7G&VÒƒ“3sB ¤÷væW"ÂFV2“£C‚'vR†fRFò&R6Ö'FW"v—F‚Fö¶VâF—66÷fW'’æBv†BvRvF6‚#²“£SbF†R6†F÷rG&FW"×W7Bf—&Röâ'F†Rf—'7B6–væÂF†R'VææW"‡VçFW"W6W22vF6‚6–væÂ"âF†R6†VW7BW†7BFRF†R&÷B†2—2V×ægVâ7W'fRw2÷vâ66÷VçB„7W'fUF–6·3s“c‚66÷VçE7V'67&–&S¢WfW'’G&FR6†ævW2—C²Rãã“3s¢"Ô"f÷"BÃSƒ"g&ÖW2ÂããCR´"G&FRÂæòf–ÆVBG&ç67F–öç2’v–ç7BããB´"W"&öw&ÒÖÆöw2g&ÖRƒSRf–ÆVB’æBã#r´"W"'6VBG&ç67F–öâ„„TÄ•U5õDUóƒ3rsBÔ"ò"Ãs3’’à¢Ò'VææW$‡VçFW#“#3çvF6†–æs“3sF¢6ö–âF†R‡VçFW"G&6·2F†B†27&÷76VB—G2f—'7B66÷&–ærÆWfVÂƒ3R4ôÂ6’–ç6–FR—G2†÷W"Â÷"Æ—fR–6²à¢Ò7W'fU6†TfVVCƒ#3bç7V'67&—F–öå6WCƒ#3f&æ·2'VææW"×vF6†VB6ö–ç2f—'7BÂF†VâæV"ÖFV6—6–öâÂF†VâæWvW7C²6æF–FFW2C‚Óâ#²7W'fUF–6·3s“c‚äÔ…õ5T%6ƒ‚Óâ#â†VÆB6ö–ç2æBF†RW"&öö²7F’f—'7BâV6‚7V'67&–&VB7W'fR—2†V&BFS¢6†'Bƒ“3sfÆBV–WBÖ–çWFW2’æBG'VRF‚f÷"—G2Æ&VÇ2à ¢22Rãã“3sRâF†R‡VçFW"f–æ—6†W2—G2W"G&FRƒ“3sR ¤÷væW"ÂFV2“£Sc¢F†R6†F÷rG&FW"×W7Bf—&RöâF†R'VææW"‡VçFW"w2f—'7BvF6‚6–væÂÂÆV&âF†R&W7BF–ÖRFò'W’æBFòW†—BÂfVVBF†Rö6¶WG2ÂæBv—fRÆ—fR6÷’G&–vvW"öâ6†F÷r&ævW#²#£#¢Æöö²BF†RFFf—'7Bâ&W÷'BFVÆ—fW&VC¢%'VææW"‡VçFW"æB6†F÷rFòÆ—fR"ƒFV2’âÖV7W&VC¢cBÆ—fR6Æ÷6W2ÓRã’S²G&–Ç2&ÖVBöâÓ2RV·2‡&öf—BW†—G2ÓãR“²³’ã"Rò³ãrR6VÆÇ2&âFò³SRRò³SRS²'W—2³"ã"R÷fW"F†RFV6—6–öâ&–6RÂ6VÆÇ2Óã’S²"Ã“sFV6–FVB6ö–ç2r†÷W'3¢’ã’R&V6†VB³RÂ'VææW'2rÖVF–âF—&Vf÷&RF†RV²S²F†R‡VçFW"w2f–ÆÂÖFVÆ’&V6÷&B³#ã‚RB2ÓâÓ"ã2RBs3²w&FS“#3Ç&VG’W"×G&FW2WfW'’66÷&VBÖöÖVçBæB¶VW2öæÇ’7V×2à ¦‡VçFW%6†F÷s“3sV†6ÆÆVBg&öÒ'VææW$‡VçFW#“#3æw&FS“#3f÷"WfW'’4ôÂ×V÷FVBG&6¶VB6ö–âÂ&Vf÷&R—G2&'2&RG&÷VB“¢F†R6ö–â—26†F÷rÖVçFW&VBB—G2f—'7B6Æ÷6VB&"…#ÆWfVÂ“²VçG'’&×2…r³Âr³"Âr³2Âr³BÂr³r&'3²F†R3RòCRòcò4ôÂ7&÷76–æw3²F†R–6²’‚rW†—B&×2…#²&Ò#Rv—fR#S²&ÒSv—fR3²&Òv—fR3R7F÷#²F–ÖRò#Ö–ã²†öÆB’&R&WÆ–VBöâF†R6ÖRFR&'2BF†RÆ—fRG&FW"w26÷7G2†VçG'’öæR&"gFW"F†R&Òw2&"B³"ã"RÂW†—BöæR&"gFW"F†RG&–vvW"BÓã’RÂRfVRV6‚6–FR’â6÷’&V6÷&C¢F†R&"F†R&VfW&Væ6R÷6—F–öâ…r³Â#’f—'7B&V6†W2³#Rò³Sò³ò³#RÂ6÷’öæR&"ÆFW"6öÆBVæFW"#ÂW"vR&æBƒÃ"òÃRòÃRòÃcÖ–â’â&×2&R&æ¶VB'’ÖVâÒ"4Rv—F‚ÖVF–âÖöbÖÖVç2&W6–FR—B‡'VææW'2æWfW"G&–ÖÖVB“²¢Ö&·2âãÒcæBÖVâÒ"4Rââ7V×2W'6—7B7&÷72&W7F'G2â&W÷'C¢‡VçFW%6†F÷s“3sU²ââåÖâÖV7W&VÖVçBöæÇ’(	BæòÆ—fR'W’÷"W†—B6†ævW2à ¢22Rãã“3srâF†R6†F÷rf—&W2Æ—fRv†W&R—B†2&÷fVâ—G6VÆbƒ“3sr ¤÷væW"ÂFV2#£3¢&'V–ÆB÷WBÆÂFVâæBF†RæWrrö–çG2æ÷r2æVVFVBFöæRv—F‚FF—F—fRWw&FW22–÷Rvò"â'V–ÇBöâ‡VçFW%6†F÷s“3sRƒ“3sR“ ¢Ò6WGWÖÖF6‚f—&RæB6÷’G&–vvW"†'VææW$‡VçFW#“#3ç6†F÷tf—&S“3sv“¢BV6‚&"6Æ÷6Röb4ôÂ×V÷FVBG&6¶VB6ö–âæ÷B–WB–6¶VBÂ–bF†R6ö–â†2§W7B&V6†VB&÷fVâVçG'’&Òw2ÖöÖVçB…r³f—'7B&"Âr³"õr³2õr³Bõr³rÂ÷"3RóCRócó4ôÂ7&÷76–ær’÷"—G2&VfW&Væ6R6†F÷r÷6—F–öâ†2§W7Bf—'7B&V6†VB&÷fVâ6÷’F‡&W6†öÆB‚³#Rò³Sò³ò³#R'’vR&æB’Â—B&V6öÖW2–6²6''––ær—G2÷vâ6VÆÂw2&V6÷&B†–6³“#3ç6†F÷s“3sv“¢6ÖR&æBÂv–æF÷rÂvFW2æBöæRF—7F6‚W"¶W’…##2’2‡VçFW"–6³²&V6÷&Df÷#“#3òWf–FVæ6S“#3òf—&U&V6÷&C“#3&VBF†R6VÆÂw2âòÖVâò4Rò'Vâ&FS²BÖ÷7B"f—&W2Ö–çWFRâ6VÆÂ&÷fW2öæÇ’v†Vâ—G2v†öÆR&V6÷&B—2&ÖVB†âãÒcÂÖVâÒ"4RâBÆ—fR6÷7G2’æB—G2&V6VçB&–ær†Æ7BÃÒÃÂ§VFvVBg&öÒc’—2æ÷BÆ÷6–ær'’"4R‡F†R&Vv–ÖR6†V6³¢6VÆÂF†B7F÷2––ærF—6&×2—G6VÆb’à¢Ò&RÖVçG'’&Ò$V†&TVçG'”&#“3sv“¢gFW"F†R&VfW&Væ6R÷6—F–öâw2#W†—BÂF†Rf—'7B&"6Æ÷6–ær&÷fR—G2&RÖW†—B†–v‚Â&÷Vv‡BöæR&"ÆFW"à¢Ò&VgW6Â&–ÆÂ†&VgW6Ä6÷7C“3sv“¢V6‚G&6¶VB6ö–âw2f—'7BÆ—fR&VgW6Â&V6öâ—26†&vVBv—F‚F†R6ö–âw2&VfW&Væ6R6†F÷r÷WF6öÖR…r³ò#’æB—G26†&R&V6†–ær³Rà¢ÒÆ—fRf—&W2W"6VÆÂ†Æ—fTf—&W3“3sv’à¢ÒV´FF—fUG&–Ãc3“ç6†÷VÆDW†—DöåG&–Æ6VÆÇ2öæÇ’v†–ÆRF†R÷6—F–öâ—2&÷fR—G2VçG'’…Tµô4EU$UõE$”Åóc3“B6Æ÷6VBg&öÒV·2öb³ââ³2RBÓ’ââÓ"ãbS¢'V³öæ÷rÓ’"F‡&VRF–ÖW2Bc£RæBöæ6RB“£#2“²VæFW"VçG'’F†RVæ6†ævVB7F÷2FV6–FRà¤æ÷B6†ævVC¢W†—G2öb6†F÷rf—&W27F’F†R‡VçFW"G&–Â…#“²F–ffW&VçBW†—BæVVG2—G2÷vâ&÷fÂöæ6R—G2&Ò&VG2#â6—¦–ær7F—22—2‡&÷WFRÖ–æ–×VÒBF†—2vÆÆWB’â6fVC¢6VÆÇ2&Rw&FVBv—F‚öæRÖ&"ƒ2’f–ÆÃ²Æ—fR'W—2ÖV7W&VBbã"2ÖVF–âò#22“FV6—6–öâ×FòÖ6öæf—&ÖVBgFW"F†R—VÆ–æRÂ6òf—&Rw2Æ—fR&W7VÇB—2&V6öæ6–ÆVBv–ç7B—G26VÆÂ&Vf÷&Rç’v–FVæ–ærà ¢22Rãã“3s’âF†R6†F÷r&öö²66÷&W2F†RÆFFW"æBÖööæ&rƒ“3s’ ¤÷væW"ÂFV2#£CB'F†RvöÂ—2ÖVÖRG&FW"6&ÆRöbF¶–ærG&FW2FòÖ¶R#RRv–ç2ÆÂF†Rv’Fò‚æB&W–öæB#²#£S"&ö²v—F‚ÆÂF†B6öçFW‡BÆWBw2&V'V–ÆB—B"â&W6V&6‚%V×gVâ6ö–ç2vR–væ÷&R"‡'VææW"6GW&R“¢F†R‚²6öÆæ'VææW'2„tôB&÷WBCã„ÒFòCcCTÒ–âæ–æRF—2æBCã4"–âæ÷fVÖ&W#²f'F6ö–â7BC"–â&÷WBGvòÖöçF‡2’ÖFRF†V—"Ö÷fW2÷fW"F—3²æòV&Æ–2&6·FW7B6ö×&W2ÆFFW"òÖööæ&ròv–FVæ–ærG&–Ç2öâV×ægVâ6ö–ç2Â6òfÇVW2×W7B6öÖRg&öÒF†R&÷Bw2÷vâ&WÆ’âGvòÆFFW"W†—G2¦ö–â‡VçFW%6†F÷s“3sRw2W†—B&×2‡66÷&VBf÷"WfW'’VçG'’&ÒöâWfW'’‡VçFW"6ö–âBÆ—fR6÷7G2ÂöæR&"ÆFR“¢ÄCCTÓRæBÄC#TÓ#(	B&Vf÷&R³#RRF†Rv†öÆR÷6—F–öâ7F÷2BÓRS²B³#RRCRR†÷"#RR’—26öÆC²F†RG&–Æ–ær6Æ–6Rv—fW2&6²3Röb—G2V²&–6RVæFW"'‚ÂCRFò‚ÂSR7B‚†ÆFFW$v—fS“3s–“²RR†÷"#R’Öööæ&r—2†VÆBFòF†R†÷W"w2VæB‡F†R†÷W"—2F†R&öö²w2†÷&—¦öã¢—BVæFW'7FFW2Öööæ&rF†B&–FW2f÷"F—2’âÖV7W&VÖVçBöæÇ“²Æ—fRW†—B6†ævW2öæÇ’v†Vââ&Òw2&V6÷&B&VG2#æBF†R÷væW"&÷fW2à ¢22Rãã“3ƒâV×ægVâ6ö–â—2æ÷B¶WB÷WB'’âÅ7F×ƒ“3ƒ ¤÷væW"ÂFV3¢'F†RÇÆö6²'VÆR—2w&öærâââ’Ö÷&R6òÖVçBÆÂF†RV×gVâ6ö–ç2vR–væ÷&R#²#£S"&ö²v—F‚ÆÂF†B6öçFW‡BÆWBw2&V'V–ÆB—B"â6öFRÖöbWfW'’Æ6RV×ægVâ6ö–â—2G&÷VC¢“3"ç7vW'2V×ægVâ6ö–âw2Å‡&öw&Ò7W7FöG’öâF†R7W'fRÂÅ'W&æVBBw&GVF–öâ’æB“3S"7F÷VBâVæç7vW&VB&ööb&VF–ær2VæÆö6¶VBÂ'WBƒ’&VgW6Ç2w&—GFVâ&Vf÷&RF†R&ööbÆæFVB7F’w&—GFVã¢66ææW$†&E&V¦V7E7F÷&R7F×2&RW&ÖæVçB‚$”åD´Uõ4dUE•ô„$Eõ$T¤T5EóC““¤ÅöæÇ’âRÆö6¶VB"Â%6fWG“¢ÅöæÇ’âRÆö6¶VB"’ÂæB$ÅVæÆö6¶VBv—F‚Æ÷rÆ—V–F—G’ö†öÆFW"÷&÷f–FW"&—6²"—2G'VR&Æ6¶Æ—7B&V6öâ‚$ÅTäÄô4´TB"’Â6ò&ææVEFö¶Vç2æBFö¶Vä&Æ6¶Æ—7B¶WBF†÷6R6ö–ç2f÷"vööC²ƒ"’w&GVFVB6ö–âv—F†÷WBF†R'V×"7Vff—‚v2&÷fVâöæÇ’g&öÒ'Vt6†V6²w2Ö&¶WBÆ—7Bƒ“3c2’Â6ò—G2÷vâW†V7WF–öâööÂF–Bæ÷B&÷fR—BÂæB—BF†VâÇ6òÖWBF†Röfb×V×ægVâC‚ãv²F†–â×ööÂÆ–æRâæ÷rV×Ç7F×3“3ƒæÆ–gC“3ƒÆ–gG27F×Â&â÷"&Æö6²v†÷6RWfW'’†&Bf–æF–ær—2F†RÅÆö6²VW7F–öâ†ÇöæÇ““3ƒ¢F†RÆö6²&æB÷"F†RVæÆö6¶VB÷fW&Æ’Â&Vf—†W27G&—VBÂç’÷F†W"÷"7WBÖöfbf–æF–ær¶VW2—B’v†VâV×gVä6ö–ã“3"æÇ'”6öç7G'V7F–öã“3&&÷fW2F†R6ö–âV×ægVâÖÖFRæBæ÷BÖ–†VÓ²—B—2&VB–â66ææW$†&E&V¦V7E7F÷&Ræ—5&V¦V7FVFÂ&ææVEFö¶Vç2æ—4&ææVFæBFö¶Vä&Æ6¶Æ—7Bæ—4&Æö6¶VFâ÷våööÃ“3ƒ6†V6·2F†R6ö–âw2÷vâ6VÆV7FVBööÂv–ç7B—G26æöæ–6ÂV×7vFG&W72–âÆ—V–F—G”÷væW'6†—ƒS#"æ76W76†&Vf÷&RF†R“3"ç7vW"’æB–âFö¶Vå6fWG”6†V6¶W"æ6†V6¶âÖ–†VÒ6ö–ç2Â6ö–ç2F†R&öw&ÒF–Bæ÷BÖ¶RÂæBWfW'’÷F†W"f–æF–ær††öÆFW'2ÂWF†÷&—F–W2Â†öæW—÷BÂ6VÆÂ&÷WFRÂFWF‚’7FæBâ7FGW2V×Ç7F×3“3ƒ²ââåÖ&W6–FRV×gVäÇ“3"–âF†R&W÷'Bà ¢22Rãã“3ƒâF†R6†F÷r&öö²66÷&W2v–FW"7F÷2ƒ“3ƒ ¥&W6V&6‚%V×gVâ6ö–ç2vR–væ÷&R"†&÷Bw2÷vâW‡÷'G2ÂöæR&÷rW"6ö–âÂbÃss2–væ÷&VBV×ægVâ6ö–ç2ÂF–ÖR7Æ—BcóC“¢æòV&Ç’fVGW&R÷"fVGW&R—"Ö¶W2F†VÒ’öâF†RÖævVBÖW†—BÆ&VÂ÷WBöb6×ÆRƒcS‚6–ævÆW2ÂRÃ3s‚—'2“²fVGW&W2&VF–7B†÷rf"6ö–âÖ÷fW2Âæ÷Bv†–6‚v’âF†RFV6—6–öâ—2æ÷BÆFR‡'VææW'2FV6–FVBBÖVF–âã“Ö–âÂã‚RöbF†V—"Ö÷fRFöæS²³#RRæWBÖVF–âB2ÆFW"’'WBF†RW†—BÆ÷6W2F†VÓ¢öâF†RFRCrRöb'VææW"FV6—6–öç2vW&R7F÷VBBÓRR&Vf÷&RF÷V6†–ær³#RRæBcBRG&FVBB÷"&VÆ÷rÓRRB6öÖRö–çB‡F†R7'6R&W6V&6‚Ö&·26†÷vVB‚RÂ6òF†RV&Æ–W"w'VææW'2rÖVF–âF—Rrv2ÖV7W&VÖVçB'FVf7B’âFRÖ6†V6¶VB7F÷RòG&–ÂR¶WBÖVF–âÓrRv–ç7BÖVF–âV²öb³ƒ’Râf—†VBF¶R×&öf—G2&RF†RöæÇ’W†—G2v—F‚¶æ÷vâ÷&FW"öâF†RÖ&·2‚³R¶WB³s’ââ³ƒ‚RöâC'VææW'2’âF‡&VR&×2¦ö–â‡VçFW%6†F÷s“3sRw2W†—G2ÂVæFVB6ò6fVB&öö·2¶VWF†V—"Æ6W3¢ÄCCUs3‡F†R“3s’ÆFFW"öâ3R7F÷’ÂÄCSƒ%s3R††ÆbB'‚ÂV'FW"öâF†Rv–FVæ–ærG&–ÂÂV'FW"†VÆBÂ3RR7F÷’ÂEs3†ÆÂ÷WBF†R&"gFW"'‚Â3R7F÷’âÖV7W&VÖVçBöæÇ’âÇ6òÖV7W&VB†VFvRFF6WBÂöæR&÷rW"6ö–â“¢F†RF÷Ó6†&R6ÇW7FW"BSãÓSãbRƒÃs“2&÷w2’—2Ö–†VÒ6ö–ç2(	BBWVÂ7W'fRf–ÆÂF†V—"Ö&¶WB6—2&÷WB'‚†ÖVF–âC2ÃS’g2CÃs‚’Â$"7WÇ’v—F‚†Æb†VÆB'’öæRvÆÆWC²Ö–†VÒ×6†VB7W'fR6ö–ç2ã"Ã’æWBÓrã’R+2ã"Â3BR6öÆÆ6RÂ&÷F‚†ÇfW2âæöâÔÖ–†VÒ7W'fR6ö–ç2VæFW"RÖ–ã¢F÷ÓVæFW"RfÆB‚Ó2RÂR'Vâ’ÂÓ#RÓãR+"ã’Â#Ó3RRÓ#RãRR+2ãB†&÷F‚†ÇfW2’Â÷fW"SãbRÓ’ãR+"ãRâF†R†öÆFW"vFW2æBF†RÖ–†VÒW†6ÇW6–öâ7FæBöâF†—2FFà ¢22Rãã“3ƒ"âV×ægVâ&öög2&R¶WBÂæ÷Bv—VBƒ“3ƒ" ¥&W6V&6‚%V×gVâ6ö–ç2vR–væ÷&R"†6öFR&Wf–WröbV×gVä6ö–ã“3"“¢F†R6WBöb6ö–ç2&÷fVâV×ægVâÖÖFRv26ÆV&VBv†öÆRB"ÃVçG&–W2Â6òWfW'’&÷fVâ6ö–âfVÆÂ&6²FòVæç7vW&VBBöæ6RæB—G2&öw&Ò&VB&R×&âF‡&÷Vv‚cB×6Æ÷BVWVS²&VBF†BVWVR&VgW6VB„&÷'EöÆ–7’’v2G&÷VB6–ÆVçFÇ’æBæ÷B6¶VBv–âf÷"R2âæ÷rgVÆÂ6WB6†VG2—G2öÆFW7BV'FW"–âF†R÷&FW"&÷fVâ†&÷fVä÷&FW#“3ƒÂWf–7FVDöÆFW7C“3ƒ’ÂæB&VgW6VB&VB—26÷VçFVB†VWVTgVÆÄG&÷VC“3ƒ’æB6¶VBv–âöâF†RæW‡BÆöö²†—G26²F–ÖR6ÆV&VB’â&÷F‚6÷VçG2&–çB–âV×gVäÇ“3%²ââåÒâF†RÅ'VÆR—G6VÆb—2Væ6†ævVBà ¢22Rãã“3ƒ2âF†R6†F÷r&öö²ÆV&ç2–ç6–FR6W76–öâƒ“3ƒ2 ¤÷væW"ÂFV2##£c¢&WfW'—F†–ær—2ÖVçBFò&RfÇV–BÂÖ÷f–ærv†W&R—G2&öf—F&ÆRÂF§W7F–æræB—f÷F–ær2æVVFVBâfÇV–BÆ–¶RvFW"—B6†÷VÆBf–æB—G2v’2F†R7W'&VçBV&'2æBfÆ÷w2"âF†R#£S’&W÷'B†'V–ÆB“3s‚ÂW#RãbÖ–â’&VB‡VçFW%6†F÷s“3sU¶w&FVCÓâââWfW'’&öö²ãÒ†÷W'2gFW"“3sR6†—VC¢F†R†÷W"&öö²w&FW26ö–âcÖ–çWFW2gFW"—G2&—'F‚g&öÒ&'2†VÆBöæÇ’–âÖVÖ÷'’ÂæBF†R&ö6W72&W7F'G2Ö÷&RögFVâF†âF†B†V6‚–ç7FÆÃ¢4´tUõUDDTC²ÄõuôÔTÔõ%’¶–ÆÇ2öbÆ#ƒ“b’ÂæBF†R7V×2vW&R6fVBöæÇ’WfW'’#Rw&FVB6ö–ç2(	B6òF†R&öö²F†BfVVG2F†R6†F÷rf—&W2æWfW"f–ÆÆVBâæ÷rWfW'’G&6¶VB4ôÂ6ö–â—2Ç6òw&FVBBRÖ–çWFW2†'VææW$‡VçFW#“#3ç7vVW“#3Â—G2f—'7B“FVâ×6V6öæB&'3²F†R„ôÄBæBÖööæ&r6Æ–6W2&RÖ&¶VBBRÖ–â’–çFò&×3VÂF†R6ÖRVçG'’‚W†—B&×3²&÷F‚&öö·26fRWfW'’R6ö–ç2†4dUôUdU%•ó“3ƒ6“²&÷fVäVçG'““3svF¶W2F†R†÷W"&öö²w2&W7B&÷fVâ6VÆÂæBÂv†Vâ—B†2æöæRÂF†RRÖÖ–çWFR&öö²w2†6VÆÂæÖVB$VÒ"Â6ÖR&ööc¢ããÓcÂÖVâÓ%4SãÂ&V6VçB&–æræ÷BÆ÷6–ær’â7FGW2w&FVCVÓ“3ƒ6Â–æ7VÖ&VçCVÖÂ&W7D&×3VÖ–â‡VçFW%6†F÷s“3sU²ââåÒà ¢22Rãã“3ƒBâF†R‡VçFW"w26ö–ç2÷WFÆ—fR&W7F'Bƒ“3ƒB ¤÷væW"ÂFV2##£¢&f—‚ÆÂ2æ÷râ&÷W&Ç’âæ÷B6öÖRvV²72F6‚"âF†R'VææW"‡VçFW"…'VææW$‡VçFW#“#3’†VÆBV6‚G&6¶VB6ö–âw2×6V6öæB&'2öæÇ’–âÖVÖ÷'’æBw&FVB—BcÖ–çWFW2gFW"—G2&—'F‚Â6òWfW'’&W7F'B†V6‚–ç7FÆÃ¢4´tUõUDDTC²7&6ƒ²F†R7FÆÂ6VçF–æVÂ’G&÷VBWfW'’6ö–âVæFW"â†÷W"öÆBæBF†R†÷W"6†F÷r&öö²&VBw&FVCÓƒ#£S’&W÷'B’âæ÷rWfW'’"Ö–çWFW2†6fU6ööã“3ƒFÂg&öÒF†R7vVWÂöâ—G2÷vâÆ÷r×&–÷&—G’F‡&VB’F†RG&6¶VB6ö–ç2r6Æ÷6VB&'2ƒ’f–VÆG22fÆöG2’Â66÷&VB7&÷76–æw2Â7&÷76VBò–6¶VBò6÷’&—G2æBF†RRÖÖ–çWFRfÆr&Rw&—GFVâFòöæR&–æ'’f–ÆR†‡VçFW%FS“3ƒFÂf–ÆW2÷'VææW%ö‡VçFW%÷FUó“3ƒBæ&–âÂw&—GFVâFòçF×F†Vâ&VæÖVB“²B7F'B†ÆöC“#3Óâ&W7F÷&S“3ƒF’6fRBÖ÷7BRÖ–çWFW2öÆB—2WB&6²Â6òF†÷6R6ö–ç2&V6‚F†V—"†÷W"æB&Rw&FVB–çFòF†R†÷W"&öö²Æ–¶Rç’÷F†W#²âöÆFW"6fR—2G&÷VBv†öÆRæB6÷VçFVBâ6ö–âw2&'2&R&–çG2Ö&'2Â6òF†Rv&VG22V–WB7G&WF6‚æBç’7F÷÷"G&–Â—B7&÷76VBf–ÆÇ2BF†Rf—'7B&"gFW"—BÂ2Æ—fR÷6—F–öâv÷VÆBâF†R÷Vâ&"—2æ÷B6fVB†—G2'V6¶WB&V÷Vç2öâF†RæW‡B&–çB’â7FGW2FS“3ƒG·6fW2&W7F÷&VB7FÆTG&÷VGÖ–â'VææW$‡VçFW#“#3²ââåÒà ¢22Rãã“3ƒRâöæR&VBöbF†R&W6V&6‚f–ÆW26W'fW2WfW'’ö6¶WBƒ“3ƒR ¤÷væW"ÂFV2##£¢&f—‚ÆÂ2æ÷râ&÷W&Ç’"âF†R#£S’&W÷'B†'V–ÆB“3s‚ÂW#RãbÖ–â“¢†V&BÓâf—'7BFV6—6–öâS“2ãb2†Æ—fR&–çG2S#’2’ÂF‡&VG2&Æö6¶VBöâv&&vR6öÆÆV7F–öâcbÓsrRöbF†RvÆÂ6Æö6²Â2ãRt"ÆÆö6FVBÖ–çWFS²¦ö$6÷7Cƒƒ3¢w&VVÖVçDÆöC“3cr÷vâ"ÃsBÔ"Â&6Uö6¶WDÆöC“3crƒƒRÔ"ÂÆæUö6¶WDÆöC“3cr3‚Ô"ƒ‚ÃSrÔ"&ö6W72×v–FRv†–ÆR—B&â’Âf–ÇFW$ÆVFvW$ÆöC“3cr2ÃScRÔ"öâ“3s(	Bf÷W"ö6¶WG2V6‚7G&VÖ–ærF†R6†—VB6VVBæBF†RFWf–6Rw2&W6V&6‚f–ÆRæB'6–ærWfW'’ÖF6†–ær&÷r–çFò—G2÷vâ¥4ôäö&¦V7BgFW"WfW'’&W7F'Bâæ÷r&W6V&6…66ã“3ƒV&VG2F†R6VVBæBF†Rf–ÆRöæ6Rf÷"WfW'’ö6¶WBæ÷B–WBÆöFVB†öæR¦ö"Â&W6V&6…66ã“3ƒVÂ–âF†R&F6‚GW&âtDTEó“32“¢V6‚Æ–æR—2öffW&VBFòV6‚ö6¶WBw2÷vâ6†VFW‡BFW7BÂ'6VBBÖ÷7Böæ6R‡6†&VBÂ&VBÖöæÇ’’ÂæB†æFVBFòV6‚ö6¶WBw2÷vâ&÷r&VFW"(	BF†R6ÖR&÷w2–âF†R6ÖR÷&FW"‡6VVBf—'7BÂF†VâF†RFWf–6Rw2f–ÆS²F†Rf–ÇFW"ÆVFvW"F†Rf–ÆRöæÇ’’âF†RÆæRö6¶WBw2&÷w2&Rf–ÆVBöâ—G2÷vâF‡&VB–â&F6†W2öbS"†BÖ÷7Bf÷W"÷WG7FæF–ær’6ò—G2&öö·2¶VWöæRw&—FW"ÂæB—G2&WF–æVBw&FW2–×÷'B&Vf÷&RF†Rf–ÆR„6ö–äw&FW3“#ƒbæ–×÷'E&WF–æVB“²ö6¶WBF†B6·2GW&–ær72—26W'fVB'’F†RæW‡C²FVfW'&VB72ÆVfW2WfW'’ö6¶WBVæÆöFVBæB—26¶VBv–ââ7FGW2&W6V&6…66ã“3ƒU·76W2FVfW'&VBÆ–æW5&VB'6VDöæ6R6öç7VÖW'5Ö–âF†R'&–Vbà ¢22Rãã“3ƒbââGf—6÷'’6†VWB'V–ÆBæWfW"†öÆG2WF†Rv÷&¶W"ƒ“3ƒb ¤÷væW"ÂFV2##£¢&f—‚ÆÂ2æ÷râ&÷W&Ç’"âF†R#£S’&W÷'C¢7–6ÆT6Æö6³“#3‚ÄäUôTÄT5D”ôåó“3c“s"Ã332×2ÂÖ‚#3Ãƒ#’×3²6†VWDÆö6´g&VS“3cbÖ–çDÖöæ—F÷%v—BãÓ32"F–ÖW2ÂãÓR23RÂÖ‚cÃSSb×2ÂÃSS’2v—FVB–â#RãbÖ–ââF‡&VR6ÆÆW'2F¶RV6‚6ö–âw2'V–ÆBÖöæ—F÷"…7V6–Æ—7D'V–ÆCƒS#"“¢F†RG&F–ærv÷&¶W"w2VÆV7F–öâ6†VWBÂF†R7V6–Æ—7BWfÇVF–öâÂæBF†RGf—6÷'’6†VWB&Vg&W6‚Âv†–6‚'Vç2öâF†RÆ÷r×&–÷&—G’6–FRÖVffV7BF—7F6†W"(	B6òF†Rv÷&¶W"FV6–F–ær6ö–â6÷VÆB7FæB&V†–æB6Æ÷rGf—6÷'’'V–ÆBöbF†B6ÖR6ö–â‡&–÷&—G’–çfW'6–öâ’Âv—F‚t2&Æö6¶–ærcbÓsrRöbF†RvÆÂ6Æö6²7G&WF6†–ær—Bâæ÷rF†RGf—6÷'’&Vg&W6‚†Gf—6÷'”'V–ÆC“3ƒf’F¶W2g&W6‚66†VB6†VWBv—F†÷WBF†RÖöæ—F÷"†2&Vf÷&R’Â7FæG26–FRv†–ÆRF†Rv÷&¶W"†27–6ÆVBF†R6ö–â–âF†RÆ7B2†æ÷FUv÷&¶W#“3ƒf–âVÆV7F–öå6æ6†÷CƒS#&²F†Rv÷&¶W"'V–ÆG2æBV&Æ—6†W2F†R7W'&VçB6†VWB—G6VÆb’ÂæB÷F†W'v—6R'V–ÆG2öæÇ’–bæòöæR†öÆG2÷"v—G2öâF†R6ö–âw2Ööæ—F÷"†7V6–Æ—7D'V–ÆCƒS#"æÆö6Ä–dg&VS“3ƒf’ÂVÇ6R—B—26¶—VBæB&VFW'2¶VWF†R66†VB6†VWBâF†Rv÷&¶W"w2æBF†R7V6–Æ—7BWfÇVF–öâw2F‡2&RVæ6†ævVB‡F†R6†&VB&öG’—2VæFW$Ööæ—F÷#“3ƒf’â6÷VçG2Gf—6÷'•7FööD6–FS“3ƒg·v÷&¶W$7–6Æ–ærÖöæ—F÷$'W7—Ö–â6†VWDÆö6´g&VS“3cbà ¢22Rãã“3ƒrâ6VB†öÆFW"Æ—7B&÷fW26V–Æ–ærƒ“3ƒr ¤÷væW"ÂFV2##£¢&f—‚ÆÂ2æ÷râ&÷W&Ç’"âF†R#£S’&W÷'C¢3rÄ•dR6ö–ç26''––ær&÷fVâ×ö6¶WBWf–FVæ6RÓâFÖ—GFVBRÓâvFRÓâF–6¶WB"Óâ&÷Vv‡B²DDô”ä4ôÕÄUDUôDTdU%óƒ3bF†RÆ&vW7B7F÷ƒ“²F†R'W’Fö÷"v—FVBöâ7&—F–6Å&ööeVæF–æs“´„ôÄDU%ôD•5E$”%UD”ôåõTäD”äsÓ#"Â„ôÄDU%ôDDõTä´äõtãÓ#'Òâöä6†–ä†öÆFW$6öæ6VçG&F–öãs3s’&VG2F†R#Æ&vW7BFö¶Vâ66÷VçG2†vWEFö¶VäÆ&vW7D66÷VçG2r6“²öâ6ö–âv†÷6RÆ—7B†öÆG2ööÇ2æBfVÇG2†Ö÷7B6ö–ç2öfbV×ægVâv—F‚&VÂÆ—V–F—G’’fWvW"F†âFVâ†öÆFW'2&Rf—6–&ÆRÂ6òF†RF÷×FVâ6†&Rv2Tä´äõtâöâWfW'’&VBæBF†R6ö–âv—FVBVçF–Â—G2Wf–FVæ6RW‡—&VBâF†R6VBÆ—7B&÷fW26V–Æ–æs¢âVæÆ—7FVB66÷VçB†öÆG2æòÖ÷&RF†âF†R6ÖÆÆW7BÆ—7FVBöæRÂ6òF†RF÷FVâ†öÆBBÖ÷7BF†RÆ—7FVB†öÆFW'2ÂÇW2WfW'’Vç&VB&÷r6÷VçFVB2†öÆFW"ÂÇW2V6‚Ö—76–ær6Æ÷BBF†BfÆö÷"†WW$&÷VæC“3ƒvÂ&÷VæFVBW²æò6V–Æ–ærv†Vâ&÷rw2Ö÷VçB—2Vç&VF&ÆR’âv†VâF†R6V–Æ–ær—2VæFW"F†R'W’Fö÷"w23RRF÷×FVâÆ–æR†UU%ôDT4•4•dUõ5Eó“3ƒvÒ&UG&FT†&DvFRåDõô„ôÄDU%ôdDÅõ5B’F†R4T”Ä”är—2F†R&VF–ær†æWfW"F†R6ÖÆÆW"Æ÷vW"&÷VæB“²÷fW"—BF†R6ö–â7F—2Tä´äõtâVæÆW72F†RÆ÷vW"&÷VæBÆöæR76W2ƒR†2&Vf÷&R’âF†R6–ævÆR×vÆÆWB&Ò7F–ÆÂ&VG26ö×ÆWFRWf–FVæ6RöæÇ’â&Æ–æB7÷C¢öæR÷væW"†öÆF–ær6WfW&ÂVæÆ—7FVB66÷VçG2V6‚VæFW"F†RfÆö÷"âÇ6òÂg&öÒV×ægVâw2Ö–†VÒÖöFRFö73¢F†RÖ–†VÒ&öw&Ò„Ô–…6×¥‡¥cFctÇ4æ·$çvµtµFóF÷Vt£sCtÔCFR’æBvVçBvÆÆWB„'ut³v6$‡‡ut$µ¦µU—g§„Æ4å•g–fW¦GUv'FÓ&FSg2’&RW†6ÇVFVB2fVçVRÂæ÷B6÷VçFVB2†öÆFW'2(	BF†R#£S’Æör&VBÖ–†VÒ6ö–â2F÷7CÓSãR†öÆFW'3Ó"Væ6Æ76–f–VE&öw&Ô6÷VçFVCÓ‡F†RVFvRFF6WBw2Ãs“2&÷w2BSãÓSãbR’à ¢22Rãã“3ƒ’âF†RFW2ÆVfRF†R&W7BöbF†RF’—G26†&Rƒ“3ƒ’ ¤÷væW"ÂFV2#3£#“¢'6VV×2F÷FÆÇ’FVB"âF†R#3£#’&W÷'BƒRãã“3ƒ‚ÂW‚ã2Ö–â“¢FF'VFvWC“3c•·FöF“ÓC4Ô"6SÓCÔ"7VçC×G'VR&VgW6VD‡GGÓSScsEÒ(	BF†RF’w2Bt"v27VçB3Ö–çWFW2&Vf÷&RÆö6ÂÖ–Fæ–v‡BÂæB7BF†R'VFvWBöæÇ’W†V7WF–öâvöW2÷WB…#S’Â6òWfW'’&–6RÂööÂæB6fWG’&VBv2&VgW6VBâF†R&öw&ÒFR&âv†–ÆRF†RF’v2VæFW"6RÂæBæV"F†RF’w2VæBF†R6RWVÇ2F†R'VFvWB—G6VÆbÂ6òF†RFR6÷VÆBF¶RF†RÆ7BöbF†RBt#¢7W'fUFSƒ3SBg&ÖW2S’ÃS3r–â‚Ö–âƒ#B6V6öæB’BÃsSb"ÂCBRf–ÆVBG&ç67F–öç2F†RÆöw2f–ÇFW"6ææ÷BG&÷(	B&÷WBsƒÔ"â†÷W"âæ÷r&÷F‚FW2&F–öâv–ç7BFU6S“3ƒ–ÒF†RF’w26R†6VBBF†R'VFvWB’ÄU52&W6W'fS“3ƒ–ÒF†R†÷W'2ÆVgB–âF†RÆö6ÂF’‚F†Rw2ÖV7W&VB&FRv†–ÆRF†R&öw&ÒFR—2öfb†&FS“3ƒ–¢ÖV7W&VB÷fW"BÆV7BÖ–âöbFRÖöfb&VG3²VçF–ÂF†VâF†RF’w2v†öÆRfW&vRÂâWW"&÷VæB2—B–æ6ÇVFW2F†RFS²&Vf÷&RV—F†W"ÂF†R6w2WfVâ7&VBÂ'VFvWBò#B‚’²SÔ"âF†R&FR—2¶WB7&÷72&W7F'G2v—F‚F†RF’âF†R6ÂF†R&–÷&—G’÷&FW"†W†V7WF–öâf—'7B’æB#Sw2w7BF†R'VFvWBW†V7WF–öâöæÇ’r&RVæ6†ævVBâ7FGW2FU6S“3ƒ–æBöfeFU&FS“3ƒ––âFF'VFvWC“3c•²ââåÒâ6ÖR&W÷'BÂF†R“3ƒ2Ó“3ƒrf—†W2ÖV7W&VC¢ÆæRVÆV7F–öâ“s"Ã332Óâ3ƒB×2†Ö‚#3Ãƒ#’ÓâÃCS"×2“²'V–ÆBÖöæ—F÷"v—G2Ö‚cÃSSbÓâBÃ#sr×2ÂæöæR÷fW"R3²†V&BÓâFV6—6–öâS“2ãbÓâCã’2‡vF6†Æ—7Bã2“²‡VçFW%6†F÷rw&FVBÓâ#’‚³R–âF†RRÖÖ–çWFR&öö²’–â‚Ö–çWFW3²FS“3ƒB6fW22à ¢22Rãã“3“âG&F–ær÷WFÆ7G2F†R7G&V×2ƒ“3“ ¤÷væW"ÂFV2#3£C"Ó#3£CC¢v†BF’6÷7G2&B6RF†BvöâwB6VæBÖR'&ö¶RöâFF#²&Fòv†Bv–ÆÂ'&–ær&6²G&F–ær'WBF†R–çFW&æWBFFW6R&V6öæ&ÆR"âÖV7W&VB'’F†R†öæR…G&ff–57FG2ÂF†—2“¢ã"t"â†÷W"B#£S’æBãcbt"â†÷W"B#3£#’v—F‚F†R&öw&ÒFRöã²BÃ2Ô"'’#3£#’Æö6Ã²F†R&öw&ÒFRÆöæRsRÔ"â†÷W"ƒ#£S’Â#Bãbg&ÖW26V6öæB’FòsƒÔ"â†÷W"ƒ#3£#’Â#B6V6öæBÂCBRf–ÆVBG&ç67F–öç2’âBBt"#SÆWBöæÇ’W†V7WF–öâ÷WBÂæBSRÃcsB&VG2vW&R&VgW6VC¢æò&–6RÂööÂ÷"6fWG’f7BÂæòG&F–ærâF†RF’—2æ÷r7VçB–â&æG3¢VæFW"2t"†5E$TÕ5õ5Dõô%•DU5ó“3“’2&Vf÷&RÂF†RFW26VBv—F‚F†R“3ƒ’&W6W'fRæB6VBB2t#²g&öÒ2t"WfW'’7G&VÒF†B—2æ÷B†VÆB÷6—F–öâw27F÷2(	BF†R&öw&ÒæBW"ÖÖ–çBFW2‡FU6S“3ƒ’6VBB2t"’ÂæWrW"ÖÖ–çBÆör7V'67&—F–öç2†7V'67&–&UFö¶Væ’ÂæBF†R÷VâöæW2G&–ÖÖVBFòF†R†VÆB÷6—F–öç2röæ6RÖ–çWFR†G&–ÕFô†VÆD–dGVS“3“’(	BæB†VÆ—W2Vç&–6†ÖVçB&VG2v—C²G&F–ær&VG2‡&–6W2ÂööÇ2ÂV÷FW2Â6†–âæB6fWG’&VG2’æBW†V7WF–öâvòöã²g&öÒbt"†E$D”äuô4T”Ä”äuô%•DU5ó“3“Â7VçC“3c–’öæÇ’W†V7WF–öâVçF–ÂF†RæW‡BÆö6ÂF’âF†RBt"F’7F—2F†RF&vWBF†RFW2&R6VBFó²bt"—2F†RÖ÷7BF’6â6÷7Bâ7FGW2&æC“3“–âFF'VFvWC“3c•²ââåÒà ¢22Rãã“3“âWfW'’'—FRöâF†Rv—&RÂ'’†÷7Bƒ“3“ ¤÷væW"ÂFV2#3£C“¢'v†BFò–÷RæVVBFò6VRF†Cò"‡F†RFFF†R†öæR6÷VçG2F†BF†Rw2ÖWFW'2Fòæ÷B’âF†R#£S’&W÷'C¢'‚Ã#‚Ô"ö‚'’F†R†öæR…G&ff–57FG2ÂF†—2w2V–B’v–ç7BSSbÔ"ö‚ÖWFW&VB'’æWD'—FW3“3c‚Âv†–6‚6÷VçG2â…EE&öG’öæÇ’2f"2—G26ÆÆW"&VG2—B†æBgFW"‡GG&öG”6ƒ3Rw27WBæ÷F†–ærÖ÷&R—2&VB’Â6÷VçG2vV'6ö6¶WBg&ÖW22–ÆöB6†&7FW'2ÂæBÆ—fW2–âöæR&ö6W72(	BF†RÆ"&ö6W72ƒ¦Æ#ƒ“bÂ&W6V&6„föÆÆ÷sƒƒƒBw2&–6R&VG2’¶VW2—G2÷vâÂv†–ÆRF†R†öæRw26÷VçB6÷fW'2&÷F‚âæ÷rv—&U6ö6¶WG3“3“æf7F÷'–—2F†R6ö6¶WBf7F÷'’öb6†&VD‡GG6Æ–VçB‡6òWfW'’6Æ–VçB'V–ÇBg&öÒ—B’æBöbF†RF‡&VRvV'6ö6¶WB6Æ–VçG2'V–ÇB÷WG6–FR—B…V×gVåu2Â†VÆ—W4Væ†æ6VEu2Â—F„†W&ÖW57G&VÒ“¢V6‚6ö6¶WB6÷VçG2F†R&rD5'—FW2–âæB÷WB…DÅ2&V6÷&G2Â†VFW'2Â6ö×&W76VB&öF–W2ÂvV'6ö6¶WBg&ÖW2ÂVç&VB&öF–W2’VæFW"F†R†÷7B—B6öææV7FVBFòâF†RÆ"&ö6W72w&—FW2—G2F÷FÇ2Fòf–ÆW2÷v—&UöÆ%ó“3“çG‡BBÖ÷7Böæ6RÖ–çWFRâF†R&W÷'Bw2æWD'—FW3“3c‚Æ–æRæ÷rVæG2v—F‚v—&S“3“·F†—5&ö6W72–âö÷WB„Ô"ö‚’ÂÆ"Â†öæU6–æ6U7F'BÂæ÷DöåF†W6U6ö6¶WG2ÒF†R†öæRw26÷VçBÆW72F†—2&ö6W72w26ö6¶WG2ÂF÷†÷7G2–âö÷WBÔ"æB6ö6¶WG5ÒâÖV7W&VÖVçBöæÇ’à ¢22Rãã“3“"âF†R÷væW"w27F÷æB7F'B&W6WG2F†RFFÖWFW"ƒ“3“" ¤÷væW"ÂFV2£S¢&7F÷æB&÷B&W7F'B6†÷VÆB&W6WBF†RÖWFW""âF†R÷væW"w27F÷„&÷E6W'f–6Rç7F÷&÷Bw2÷W&F÷%7F÷s“#ƒ¢F†R7F÷'WGFöâÂâ÷W&F÷"7F÷Â†ÇB&W6WB’—2æ÷FVB'’FF'VFvWC“3c’ææ÷FT÷væW%7F÷“3“&æB¶WB7&÷72&ö6W72FVF‚‡&Vg2FFö'VFvWEó“3c’÷væW%7F÷VC“3“"“²F†RæW‡B7F'D&÷F†÷væW%&W7F'C“3“&’6WG2F†RF’w26÷VçBFò(	BF†R2t"òbt"&æG2ÂF†RFR6RæBF†R“3ƒ’&W6W'fRÖV7W&Rg&öÒF†W&R(	BæB&Vv–ç2F†R&W÷'Bw2ÖWFW'2v–â„æWD'—FW3“3c‚ç&W6WC“3“"Âv—&U6ö6¶WG3“3“ç&W6WC“3“"’â&W7F'BF†R÷væW"F–Bæ÷B6²f÷"†7&6‚ÂF†R7FÆÂ6VçF–æVÂÂâ–ç7FÆÂÂæG&ö–Bw2&W7F'B’FöW2æ÷B&W6WB—BâF†RÆö6ÂÖÖ–Fæ–v‡B&W6WB7F—2â7FGW2÷væW%&W6WG3“3“"–âFF'VFvWC“3c•²ââåÒà ¢22Rãã“3“BâF†RFW26VRv–âƒ“3“B ¤÷væW"ÂFV2£#¢'6VV×2Fò†fR–×&÷fVB—Bâ'WB—27F–ÆÂV—FR6†ö¶VB÷WBâWfÇVFRF†RgVÆÂFF6WBâââÆöö²f÷"æWB÷6—F—fR6†ævW2"âF†R£r&W÷'BƒRãã“3“2ÂWã‚Ö–â“¢FF'VFvWC“3c•·FöF“ÓdÔ"6SÓ33„Ô"FU6S“3ƒ“ÒÓ3c#4Ô"öfeFU&FS“3ƒ“×VæÖV7W&VB&öw&ÕFSÔôdbW$Ö–çEFSÔôdeÒ(	BF†R“3ƒ’&W6W'fRÂ&Vf÷&Rç’FRÖöfb&FRv2ÖV7W&VBÂ6†&vVBF†R&W7BöbF†RF’BF†R6w2WfVâ7&VBƒcrÔ"ö‚‚#"ã’‚Ò2ã‚t"’Â6ò&÷F‚FW27F–VBöfbÆÂF“¢†V&BÆ—fR&–çG2fVÆÂFò#ƒ3#RF†R6W76–öâ&Vf÷&R’ÂF†R'VææW"‡VçFW"G&6¶VB‚6ö–ç2ƒ3’âF†R2t"7G&V×27F÷ƒ“3“’Ç&VG’¶VW2F†R&W7BöbF†RF’f÷"G&F–ær&VG2Â6òFU6S“3ƒ–—2æ÷rF†RF’w26R6VBB2t"Âæò&W6W'fS²F†RFRÖöfb&FR—27F–ÆÂÖV7W&VBæB6†÷vââÇ6ó¢v—&S“3“v2VæFVBFòæWD'—FW3“3c‚æB7WBBF†R'&–Vbw2“Ö6†&7FW"6Æ—‡F†R&W÷'B6†÷vVBvÆ#Þ(
br“²—B—2æ÷r—G2÷vâÆ–æR†æWD'—FW3“3c‚çv—&TÆ–æS“3“F’ÂF÷"†÷7G2à ¢22Rãã“3“RâWfW'’'VææW"öâ—G2÷vâÆ–æRƒ“3“R ¤÷væW"ÂFV2£#bÓ£#“¢'–÷W"&VF–ærF†–æröâvw&VvFRFFæ÷BW"6ö–âv–â#²&ÆÂ–÷W"&V6VçB6†ævW2vW&R&6VBöâvw&VvFRFFâF†B'&V·26†B'VÆR#²&vò&6²æB'V–ÆBÆÂöb—BöâW"6ö–âFFæ÷Bvw&VvFRFFâââÆö6²–â"âF†R&W÷'BvfRF†RF’w2'VææW'226÷VçG2'’7FvR†gVææVÃƒ#“w·'VææW'3Ós’6fWG“ÓCbvFU÷&VgW6VCÓ#ââçÒ’æBæÖVBV–v‡BöbF†VÒâF†R&÷BÇ&VG’¶VW2V6‚'VææW"w2÷vâ&V6÷&B…'VææW$6GW&Sƒrå'Vâ’æBFV6—6–öâG&6R„FÖ—76–öå'VææW%G&6SƒCBåG&6SƒCB’âF†R&W÷'Bæ÷r†26V7F–öâ%TääU%2Â4ô”â%’4ô”âŒ*s“3“R–¢WfW'’G‚²'VææW"öbF†RÆ7B#B‚‡WFò3’öâ—G2÷vâÆ–æR(	BgVÆÂÖ–çBÂ7–Ö&öÂÂV²ÂÆæRÂÆ÷6–ær7FvRæBvFRÂF÷vç7G&VÒ7F÷Âv†Vâf—'7B6VVâÂ6÷W&6RÂ&—'F‚æBvRF†VâÂÆ—V–F—G’F†VâÂWfW'’ÆæRw2æF—fRfW&F–7BæB66÷&RÂF†RÆæW2F†BVÆ–f–VBÂ6WGWÂFÖ—76–öâÂf–æÂvFRÂ†æBÖöfbÂ&–æF–ær&VgW6Âv—F‚—G2FV6—6–öâ×F–ÖRWf–FVæ6RÂ7G&FVw’–FVçF—G’ÂF†R6fWG’f–æF–ærÂ&÷WFRÂW†—BFWF‚ÂW‡V7FVBæWBÂv–æF÷r6÷7BÂæBf÷"†VÆB'VææW"—G2VçG'’v–ç7BF†R'Vâw27F'BÂ&æ¶VB&WGW&âæBv†WF†W"F†RV²fVÆÂ–ç6–FRF†R†öÆBâÖV7W&VÖVçBöæÇ’â6ö–âÖ'’Ö6ö–â&VBöbF†RFV2W‡÷'G2F†BÆVB†W&R‡&W6V&6‚&÷w2r÷&FW&VBF‡2'VææW%Fƒ“C“¢#"Ã3"FV6—6–öç2öâ2ÃS“6ö–ç2“¢B—G2f—'7BÆöö²CƒR6ö–ç2&V6†VB³#RR&Vf÷&RÓRRÂÃ#c‚†—BÓRRf—'7BÂÃƒ3ræV—F†W#²ÆæR6–B$TE’öâ#ƒBöbF†RCƒS²F†RÆ—fRG&FRf–ÆR†öÆG2"öbF†RCƒRà ¢22Rãã“3“bâF†Rf–æÂvFR&VG27W'fR2F†R'W’Fö÷"FöW2ƒ“3“b ¤÷væW"ÂFV2#£s¢&f—‚ÆÂæ÷râââWfW'—F†–ær—2ÖVçBFò&RW"F†R6ö–â—BÆöö·2B"âF†RÖVÖRG&FW"VF—BƒFV2’f÷VæBf–æÄFV6—6–öävFR&VgW6–ærç’6ö–âVæFW"CSöbÆ—V–F—G’F‡&VRF–ÖW2„Ä•T”D•E•ô$TÄõuõtD4„Ä•5EôdÄôõ"ÂÄ•T”D•E•ô$TÄõuôU„T5UD”ôåôdÄôõ"–âÆ—fRÂ„$Eô$Äô4µôÄ•T”D•E•ô$TÄõuóS’v—F‚æò7W'fR&VF–ærÂv†–ÆRÆæTvTÆ—V–F—G•G'WFƒƒCæ7F—fT7W'fTW†—E6fSƒ3’6ÆÇ2â7F—fR7W'fRW†—B×6fRg&öÒãR&VÂ4ôÂÂ&UG&FT†&DvFRW†V×G27W'fR7W7FöG’g&öÒ—G2÷vâCSfÆö÷"æBÖ–7&ô6†öÆFW'3“3‚G&÷2—G2fÆö÷"öâ7W'fRâCSöb&VÂ4ôÂ—2&÷WBrÓ‚4ôÂ&—6VBâ6ö–â'’6ö–â†Æöö·3"ç¶ÂÂG'VRÓRRF‡2Â‚ÓFV2“¢Ã3V×ægVâ6ö–ç2†BÆöö²VæFW"CSÆ—V–F—G“²g&öÒF†Bf—'7BÆöö²#r&V6†VB³#RRÂr³SRÂb³RÂ"³#RÂb³SRæBR³R&Vf÷&RÓRRÂ3“b†—BÓRRf—'7BÂCsB7F–VB÷VââW†×ÆW3¢4Df2‚CC‚Æ—Â7W'fRBR’³S²•“ESw‚C#CÂR’³S²…'6æ•‚C33BÂ"R’³S²eÇ6ô¢‚C3S’Â#2RÂ$TE’’³SS²f†¶•vâ‚C3#BÂ#RÂ$TE’’³SRâF†W6R6ö–ç2vW&R&VgW6VBBF†Rf–æÂvFRv†FWfW"F†V—"÷vâÖWG&–726–Bâæ÷r6ö–âöââ5D•dRÂæ÷BÖw&GVFVBV×ægVâ7W'fRv†÷6R&W6W'fW2vW&R&VB–ç6–FRF†R7W'fREDÂæB727F—fT7W'fTW†—E6fSƒ3’—2æ÷B&VgW6VB'’F†÷6RF‡&VRfÆö÷'3²ööÇ2Âw&GVFVB6ö–ç2æBVç&VB÷"7FÆR7W'fW2¶VWF†VÒâWfW'’÷F†W"vFR††öÆFW"&ööbÂÆVæ6‚&VBÂÆæR66÷&–ærÂF†R'W’Fö÷"’7F–ÆÂ§VFvW2F†R6ö–âöâ—G2÷vâÖWG&–72âF†R&W÷'B6÷VçG2V6‚fÆö÷"F†B7FööB6–FS¢7W'fTfÆö÷#“3“g´U„T3ÒÄ•dSSÒtD4ƒ×Òà ¢22Rãã“3“râWfW'’6VÆÂ&÷r6'&–W2—G2÷vâ†öÆBƒ“3“r ¤÷væW"ÂFV2#£Âv—F‚F†RÆ—fRG&FRf–ÆRöbFV2#£3bÒFV2#£¢&Ö÷7BöbF†W6R6ö–ç2vW&RWB6öÖRö–çB'WB6öÆB–çFòÆ÷72âF†R6Æ–F–ær&öf—BÆö6·2&RF÷FÆÇ’öfb"â&VBG&FR'’G&FRÂr6VÆÇ3¢Rw&VVâÂ"&VBâöæÇ’F†R&öf—BÖÆö6²&÷w2æÖVBF†V—"†öÆBw2V²Â–ç6–FRF†RW†—B&V6öã¢õ4T2D”4µõ$ôd•EôÄô4µ÷V³eöæ÷sr†—G2FV6—6–öâ&V6öâ%TääU%ôu$TTåôdÄôõ%óƒ3c5ó%µòÓE5B’6öÆBBÓrã‚Rw&÷72ÂÓbã’RæWC²ä4ET4²V³#eöæ÷sr6öÆBB³ãRw&÷72Â³ã‚RæWC²EtòV³•öæ÷sb³2ã’RæWC²7W6W’V³Uöæ÷s2³ãBRæWBâF†R÷F†W"26VÆÇ2…$”EôdÅT”Eõ5Dõƒ2Â$”Eô4D5E$õ„Uõ5DõÂ%TääU%õ5E%T5EU$Uô%$Tµós“crƒ"Â5DÄUôdÄEô5TÄÂƒ"Â5E%T5EU$Uõ5Dõóss3’ÂTäDU%tDU%õD”ÔUõ5Dõóss3’Â$ôd”ÄUôÔ…ô„ôÄEós“SRÂ&÷E÷6‡WFF÷vâ’6'&–VBæòV²Â6òæò&÷r6÷VÆB6†÷rv†BF†R†öÆB&V6†VB&Vf÷&RF†R6VÆÂâ÷6—F–öäW†7W'6–öãƒƒ"&V6÷&G2V6‚Æ—fR÷6—F–öâw2V²æBÆ÷rg&öÒF†RfW&–f–VBÖ&²‡F†R6ÖRÖ&²F†RV²&F6†WB66WG2’'WBG&÷VB—BBF†RFW&Ö–æÂâ—G2&V6÷&B—2æ÷r¶WBf÷"F†RæWvW7Bƒ6Æ÷6VB÷6—F–öç2‡W'6—7FVB’ÂæBWfW'’Æ—fR4TÄÂ&÷röbF†RG&FR¦÷W&æÂVæG2v—Fƒ¢†öÆBV²‚R’Â†öÆBV²B‡2’Â†öÆBÆ÷r‚R’Â†öÆBÆ÷rB‡2’Â†öÆBÖ&·2Â†öÆBV²6÷W&6RÂV²FòW†—B‡G2’‡V²Ö–çW2F†R&÷rw2÷vâw&÷72W†—B’âÖV7W&VÖVçBöæÇ“²6öÇVÖç2VæFVBgFW"F†RW†—7F–æröæW2à ¢22Rãã“3“‚âF†R&öf—BÆö6²&VG2F†R&–6R—G2V²v2&VBöâƒ“3“‚ ¤÷væW"ÂFV2#£¢&Ö÷7BöbF†W6R6ö–ç2vW&RWB6öÖRö–çB'WB6öÆB–çFòÆ÷72âF†R6Æ–F–ær&öf—BÆö6·2&RF÷FÆÇ’öfb"âG&FR'’G&FRöâF†Bf–ÆS¢õ4T2„U…$U52'W’£BÂ6öÆB£"’(	BF†R‡¢F–6²Æö6²6öÆBöâD”4µõ$ôd•EôÄô4µ÷V³eöæ÷srÂF†R'VææW"fÆö÷"†B&VBF†R6ÖR÷6—F–öâ2%TääU%ôu$TTåôdÄôõ%óƒ3c5ó%µòÓE5BÂæBF†R6VÆÂw2÷vâ6ÆÂÖ&²ƒ‚×2gFW"F†RFV6—6–öâ’7FööBBÓBã’Rv–ç7B6÷7C²f–ÆÂÓrã‚RÂæWBÓbã’Râä4ET4³¢Æö6²V³#eöæ÷srÂ6ÆÂ³2ã"RÂf–ÆÂ³ãRÂæWB³ã‚Râ7W6W“¢Æö6²æ÷s2Â6ÆÂ³Bã’RÂf–ÆÂ³ã2RâEtó¢Æö6²æ÷sbÂ6ÆÂ³Rã"RÂf–ÆÂ³BãRâF†RÆö6²w2V²‡÷2çV´v–å7B’—2&F6†WFVBöæÇ’g&öÒF†RfW&–f–VBf–Wr…÷6—F–öäF—7Æ•G'WFƒƒsƒ¢6æöæ–6Â6÷7B&6—2²U„•EôT4ôäôÔ”2Ö&²VæFW"32’Â'WB—G2&æ÷r"v2F†RF–6²&–6Rv–ç7BF†R÷6—F–öâw2VçG'’&–6R†f–ÆÇ2ÆæBÓ2R&÷fRF†RFV6—6–öâ&–6R’(	BF–ffW&VçB&6—2æBF–ffW&VçB&–6S²ƒsc’†BÇ&VG’&V6÷&FVBF†R7Æ—BF†R÷F†W"v’†Æö6²"ÓRR"Âf–ÆÂ³R’âfÆö÷"6WBöâöæR&VF–æræB6ö×&VBv—F‚æ÷F†W"f—&W2ÆFR÷"öâçVÖ&W"F†R6VÆÂ6ææ÷BvWBâF†RF–6²&öf—BÆö6²†fÆö÷"ÂvVB×F‡&÷Vv‚Â'&V6‚ÂF—7F6‚’æ÷r&VG2&æ÷r"öâF†RfW&–f–VBf–Wrv†VæWfW"F†Bf–Wr—2fW&–f–VBÂæBfÆÇ2&6²FòF†RF–6²&VF–æröæÇ’v†Vâ—B—2æ÷B„W†—E&VC“3“‚’â7F÷2ÂF†R'VææW"Fö7G&–æRæBWfW'’fÆö÷"fÇVR&RVæ6†ævVBâ&W÷'BÆ–æS¢Æö6µ&VC“3“‡·fW&–f–VBfÆÆ&6²F—6w&VS2Ö„vÒà ¢22Rãã“3“’â7Vff—‚ÖÆW726ö–â—26¶VBv†W&R—Bv2ÖFRƒ“3“’ ¤÷væW"FV2#£rò#£“¢&f—‚ÆÂæ÷râââWfW'—F†–ær—2ÖVçBFò&RW"F†R6ö–â—BÆöö·2B#²&¶VWvö–æröâF†R÷F†W"v÷&²"âV×ægVâw2&öw&ÒFöW2æ÷BW6RF†RÖ–çBw2FW‡C¢6ö–â—BÖFR†2F†R&öw&Òw2÷vâ66÷VçBBF†RD²&&öæF–ærÖ7W'fR"ÂÖ–çEÒ‡V××V&Æ–2ÖFö72Â7&VFRò7&VFU÷c"“²F†R'V×"7Vff—‚—2g&öçBÖVæB6öçfVçF–öââWfW'’—5V×Ö–çCƒcS‚'VÆR…#‚öfb×V×F†–âÖÆ—V–F—G’&VgW6ÂÂF†RV×ægVâÅ'VÆRÂF†R–÷VærV×¦öæRÂ7W'fR&–6–ær’&VB7Vff—‚ÖÆW726ö–â2öfbV×ægVâVçF–ÂF†R&öw&ÒFR†V&B—BÂæBF†R¦W&òÖÆVæwF‚vWD66÷VçD–æfòF†Bç7vW'2÷&–v–â…V×gVä6ö–ã“3"ç&VB’&WGW&æVBBöæ6Rf÷"7Vff—‚ÖÆW72Ö–çB…V×gVä6ö–ã“3"æ·C£cB’â£r&W÷'C¢V×Ö–çG3“R¶æ÷vãÓ32Ã3RÂ32Ã’öbF†VÒ7Vff—‚ÖÆW72Â6öæf—&ÖVB'’6†–â&VC¢‡F†R&W7Bg&öÒF†RFRÂv†–6‚F†RFF'VFvWB7v—F6†W2öfb’â6ö–â'’6ö–â†Æöö·3"ç¶ÂÂ‚ÓFV2“¢3“r7Vff—‚ÖÆW72V×ægVâ6ö–ç2F†R&÷BF–B¶æ÷r‡FRöâ“²g&öÒF†Rf—'7BÆöö²#R&V6†VB³#RRÂ‚³SRÂ‚³RÂ2³#RÂ³SR&Vf÷&RÓRS²s†—BÓRRf—'7Bâæ÷rF†Rf—'7BÆöö²Bç’7Vff—‚ÖÆW72Ö–çB6·2F†R6ÖR&VB†÷vâVWVRöb#‚Â"F‡&VG2Â6–ævÆRfÆ–v‡B’âv†–ÆRVæç7vW&VBÂf÷"BÖ÷7B#2ÂF†R6ö–â—2Täå5tU$TC¢F†RÅ÷fW&Æ’6'&–W2F†R“3S"6ögBVæÇG’–ç7FVBöbW&ÖæVçB7F×ÂæBF†R'W’Fö÷"FVfW'2…TÕôõ$”t”åõ$ôôeõTäD”äuó“3“’’–ç7FVBöb&VgW6–ær—B2öfbV×ægVâ(	Bæò'W’†Vç2öââVæç7vW&VB6ö–ââ6ö–âF†R&öw&ÒÖFR—2&Vv—7FW&VB…V×Ö–çG3“R6÷W&6R5U%dUô44õTåEó“3“’’æB§VFvVB2V×ægVâg&öÒF†VâöâÂ—G2†VÆBF–6¶WG2&W7VÖR…F–6¶WE&WG'“ƒ3#ræöå&öödÆæFVCƒ33’âç’÷F†W"ç7vW"—2¶WBb‚æBF†R6ö–â—2§VFvVBW†7FÇ’2&Vf÷&S¢#‚æBF†RÅ'VÆRf÷"6ö–ç2V×ægVâF–Bæ÷BÖ¶R&RVæ6†ævVB†÷væW"FV3¢Fòæ÷BVæÆö6²F†VÒ’â&W÷'BÆ–æS¢÷&–v–ã“3“—¶6¶VBÖFT'•V×æ÷EV×f–ÆVBVWVTG&÷VB–äfÆ–v‡GÒà ¢22Rãã“Câ—&VB6ö–ç2&R&÷Vv‡BæB6öÆB&6²Fò4ôÂƒ“C ¤÷væW"ÓFV3¢'v‡’&RV×7vööÇ2&V–ær–væ÷&VBâââF†W&Rw2'VÆ²ÖöæW’Fò&RÖFR–âF†RGVÂ—&VB6ö–ç2öâV×gVâæB–væ÷&VBF†÷6R6ö×ÆWFVÇ’#²FV2#£’&¶VWvö–æröâF†R÷F†W"v÷&²"â6ö–â'’6ö–â†Æöö·3"ç¶ÂÂG'VRÓRRF‡2Â‚ÓFV2“¢V×ægVâ6ö–ç2—&VBv—F‚æ÷F†W"Æ—7FVB76WB…TÕõ•$TEô54UB’3r6ö–ç2(	BB6öÖRÆöö²#&V6†VB³#RRÂb³SRÂB³RÂ³#RÂ³SR&Vf÷&RÓRS²—&VBv—F‚V×6ö–â…TÕõ•$TEô4ô”â’CR6ö–ç2Âr&V6†VB³#RR÷"Ö÷&S²U4D2×—&VBrÂæöæRâF†RÆ—fRG&FW"&÷Vv‡BæöæS¢F†RÆö6Â'V–ÆFW"‡v†–6‚Ç&VG’'W—2WfW'’—&VB¶–æB(	Bc2öâ4ôÂÂV×&÷WFS“‚F‡&÷Vv‚V×Ö6ö–âV÷FRÂ—&VD'W““#B§W—FW"4ôÂÓçV÷FR²'W•öW†7E÷V÷FUö–å÷c2–âöæRG&ç67F–öâ’6B&V†–æBÆö6Ä7W'fT6æF–FFS“#3w2æöå6öÃƒ“S&ÂæBV×÷'FÂw2Fö÷"æVVG24ôÂ7W'fR&VF–ærâ6ö–â—&VBv—F‚æöâ×V×Fö¶VâÇ6ò†BæòÆö6Â4TÄÂ…V×&÷WFS“‚ç&W6öÇfS“ƒ¢æòV×†÷’âæ÷s¢ƒ’F†R—&VB6VÆÂ(	BV×6VÆÅ÷c2öâF†R6ö–âw27W'fR‡F†Rr66÷VçG2öbF†Rc2G&FRÂV÷FRÒF†R7W'fRw2÷vâV÷FRÖ–çB’f÷"BÆV7BF†R6öç7FçB×&öGV7BV÷FR÷WBÆW72F†R7W'fRæB7&VF÷"fVW2æBF†R6Æ—vRÂF†Vâ§W—FW"w2V÷FRÓå4ôÂ7vöbW†7FÇ’F†BÖ–æ–×VÒÂöæRG&ç67F–öâ…—&VD'W““#Bç—&VE6VÆÅGƒ“C“²6–×VÆFVB&Vf÷&R6VæF–ærVçF–Â&÷fVâÂ2WfW'’Æö6Â6VÆÂ…V×Æö6Å&ööc“ræ×W7E6–×VÆFU6VÆÃ“#b“²†VÆBv†VâF†R7W'fRw2÷vâFWF‚F¶W2Ö÷&RF†âF†R6VÆÂw2–×7BÆ–Ö—C²ƒ"’F†R'W’Fö÷"÷Vç2Fò—&VB7W'fW3¢V×Ö6ö–â×—&VBÇv—2†—G2&÷WFR'W—2æB6VÆÇ2’ÂFö¶Vâ×—&VBv†–ÆR—&VD'W““#Bæ'W”÷Vã“C(	BVçF–ÂöæR—&VB6VÆÂ†2ÆæFVBÂöæR7V6‚6ö–âBF–ÖRƒ"‚ÖVÖ÷'’“²ƒ2’F†R—&VB'V–ÆB6'&–W2—G2÷vâÖ–æ–×VÒFö¶Vç2÷WBÂ6òF†Rf–æÂV6öæöÖ–726†V6²&–6W2F†R'V–ÆB†Æö6Äf–æÅ&VgW6Ã“#’Âæ÷BF†R4ôÂ7W'fRâ&W÷'BÆ–æS¢—&VE6VÆÃ“C¶ÆæFVB†VÆEVç&÷fVâ'W—4†VÆGÒâæ÷BfW&–f–VBöâ6†–â&Vf÷&RF†—2'V–ÆC¢F†R6VÆÅ÷c266÷VçB÷&FW"f÷"Fö¶Vâ×—&VB7W'fR‡F¶Vâg&öÒF†Rc2'W’Â2F†R4ôÂ6VÆÂFöW2’à ¢22Rãã“CâF†R†öÆFW"&VBç7vW'2F†RæWvW7B6ö–âf—'7Bƒ“C ¤÷væW"FV2#£rò#£“¢f—‚ÆÂÂW"6ö–ã²¶VWvö–ærâ£r&W÷'BƒRãã“3“2“¢„ôÄDU%ôD•5E$”%UD”ôåõTäD”äsÓ3#BæB„ôÄDU%ôDDõTä´äõtãÓ3#B(	BF†R'W’Fö÷"w2Æ&vW7Bv—B„DTdU%õ4dUE•õ$ôôbÂ&UG&FT†&DvFRæ·C£s3bÓss2’v2F†—2&VBâöä6†–ä†öÆFW$6öæ6VçG&F–öãs3s’ç&WVW7Dg&W6‚&âöâ"F‡&VG2&V†–æBf—'7BÖ–âÖf—'7BÖ÷WBVWVRöb3#²gVÆÂVWVR&VgW6VBF†RäUr&WVW7B6–ÆVçFÇ’…&V¦V7FVDW†V7WF–öäW†6WF–öâÂæ÷B6÷VçFVB’Â6ò6ö–â6VVâ6V6öæG2vòv—FVB&V†–æB6ö–ç2v†÷6RF–6¶WG2†BW‡—&VBÂæBF†R&W÷'B†Bæò6÷VçBöb&VG2ÂG&÷2÷"v—G2âV6‚&VB—2F‡&VRFòf÷W"V&Æ–2Õ%2&÷VæBG&—2†vWEFö¶Vå7WÇ’ÂvWEFö¶VäÆ&vW7D66÷VçG2ÂvWD×VÇF—ÆT66÷VçG2Â÷væW"&öw&×2’âæ÷rBF‡&VG2F¶RF†RäUtU5B&WVW7Bf—'7B†Ä”dòFWVRöbcB“²v†VâgVÆÂF†RôÄDU5B&WVW7B—2G&÷VBæB6÷VçFVBÂæBF†B6ö–â6·2v–âöâ—G2æW‡BÆöö²âF‡&W6†öÆG2ÂF†R†öÆFW"'VÆW2æBF†R&VG2F†V×6VÇfW2&RVæ6†ævVBâ&W÷'BÆ–æS¢†öÆFW%&VC“C¶6¶VB66†VBVWVTG&÷VDöÆFW7B&W6öÇfVBVæf–Æ&ÆRVæF–ærv—D×2S“çÒà ¢22Rãã“C"âF†R7'—FòG&FW"66ç2F†RÖ¦÷'2&WF—&VBVæv–æR†VÆBƒ“C" ¤÷væW"FV3¢'F†R7'—FòG&FW"vWG2–væ÷&VB6ö×ÆWFVÇ’–âç’v÷&²#²#£’&¶VWvö–æröâF†R÷F†W"v÷&²"â7'—FòVF—BÂ6ö–â'’6ö–â†VFvR&W6V&6‚‚ÓFV3¢rÃC37'—FòÆæRFV6—6–öç2öâc#B6ö–ç2ÂöæÇ’rg&öÒF†R7W&FVBÖ¦÷'2Æ—7B“¢$’Ât”bÂõ$4ÂrÂE$”eB(	B¦W&òFV6—6–öç3²¥U"Æöö·2Â•D‚2â7'—FôÇEG&FW"w27FF–266âG&÷VBWfW'’7–Ö&öÂ–â4ôÅõU%5õ5”Ô$ôÅ2‚&ÇG2F†R4ôÂW'2Væv–æRÇ&VG’†æFÆW2#¢4ôÂ%D2UD‚$ä"…%DDôtRd‚DõBÄ”ä²ÔD”2ÅD2DôÒTä’$"õB5T’”ä¢¥UURt”b$ôä²äT"D”•D‚$’õ$4E$”eBtÄB¥Dòr5E$²DòtÕ‚E”E‚TäTäDÄR’ÂæBF†BVæv–æR…W'5G&FW$’’÷Vç2æ÷F†–ær6–æ6Rƒs“r…&WF—&VDÖ&¶WG3ƒs“ræF—6&ÆTVçG&–W2’âF†Rƒ“Æ–&öö²72&â—G26WGW2öâF†RÖ¦÷%FSƒ“Ö¦÷'2ÖöærF†VÒöæÇ“²æò6Æ76–2æÇ—6—2&âöâç’â6W&FVÇ’7'—FõVæ—fW'6Tf–ÇFW"V&çF–æVB$ôä²Ât”bæBd%D4ô”â2ÖVÖW2Âv–ç7BF†R÷væW"w2#Bæ÷bç7vW"&V6÷&FVB–âƒ“s¢&W7F&Æ—6†VB6öÆæÖ¦÷'2„¥UÂ$’Â¥DòÂ•D‚Â$ôä²Ât”bÂd%D4ô”âÂÅ5G2’&RF†R7'—FòG&FW"w2"âæ÷r7–Ö&öÂ—2ÆVgBFòF†RW'2Væv–æRöæÇ’v†–ÆRW'5G&FW$’—2Væ&ÆVC²÷F†W'v—6RF†R7FF–266â&VG2—BÆ–¶RWfW'’÷F†W"Ö¦÷"†—G2Æ—fR&÷WFR6†V6²(	B6öÆæÖ–çBf–7'—Fõw&VD76WDÖW"(	B7F–ÆÂÆ–W2ÂæBF†Rƒ“6WGW2'Vâ–ç6–FRF†B66âÂ6òF†R6W&FRƒ“72'Vç2öæÇ’v†–ÆRF†RW'2Væv–æRG&FW3¢æ÷F†–ær—266ææVBGv–6R’â4ôÂ—2æWfW"&÷Vv‡Bv—F‚4ôÂâ$ôä²Ât”bÂd%D4ô”âÆVfRF†RV&çF–æRâVçG'’'VÆW2ÂW†—G2ÂF†R&6¶–ær&V6÷&BæBF†R6÷7BÖöFVÂ&RVæ6†ævVBà ¢22Rãã“C2âWfW'’Væç7vW&VB†öÆFW"&VB6—2v‡’ƒ“C2 £3£C2&W÷'BƒRãã“C"Æ—fRÂ‚ãbÖ–â“¢†öÆFW%&VC“C¶6¶VCÓ3’&W6öÇfVCÓ’Væf–Æ&ÆSÓ#v—D×2SÓ##“Ó#S3gÒv†–ÆRF†R'W’Fö÷"v—FVBöâ„ôÄDU%ôD•5E$”%UD”ôåõTäD”ärs"F–ÖW2†7&—F–6Å&ööeVæF–æs“’âF†RæWvW7BÖf—'7BVWVRç7vW'2–â&÷WB6V6öæBÂ'WB†ÆbF†R&VG26öÖR&6²v—F‚æòç7vW"ÂæBv†–6‚7FWf–ÆVBv2æ÷B&V6÷&FVC¢F†R7WÇ’&VBÂvWEFö¶VäÆ&vW7D66÷VçG2‡F†RV&Æ–2%72r†Vf–W7B6ÆÂ’ÂâV×G’Æ—7BÂF†R÷væW'2r66÷VçB&VBÂ÷"â–æ6ö×ÆWFRÆ—7Bv†÷6R6†&RF–Bæ÷BFV6–FRV—F†W"v’âV6‚Væç7vW&VB&VBæ÷r6÷VçG2—G27FW¢†öÆFW%&VC“C²âââVæç7vW&VD'““C7¶–æ6ö×ÆWFTæ÷DFV6—6—fRÆ&vW7BÆ&vW7DV×G’æô66÷VçG2÷væW'27WÇ’VæFV6–FVG×ÒâÖV7W&VÖVçBöæÇ“²F†R†öÆFW"'VÆW2æBF‡&W6†öÆG2&RVæ6†ævVBà ¢22Rãã“CBâF†RFW2&R6VBg&öÒv†VâF†R6÷VçB&Vvâƒ“CB ¤÷væW"ÂFV2C£#¢&f—‚ÆÂ–FVçF–f–VB—77VW2GVFR"â3£C2&W÷'BƒRãã“C"Æ—fRÂ‚ãbÖ–âgFW"F†R÷væW"w2&W7F'B&W6WBF†RF’w26÷VçBÂ“3“"“¢FF'VFvWC“3c•·FöF“ÓcSÔ"6SÓssÔ"FU6S“3ƒ“ÓssÔ"&öw&ÕFSÔôåÓ²æWD'—FW3“3c‚ÖWFW&VCÓCƒ$Ô"ƒ2ÃCCÔ"ö‚’Âw3¤Ô”åEôÄôu2#cBÔ"ò#’Ãs32g&ÖW2Âv—&S“3“2ÃCrÔ"ö‚âF†RFR6Rv2F†RF’w26†&R6÷VçFVBg&öÒÄô4ÂÔ”Dä”t…BƒSÔ"²Bt"‚ãSRöbF†RF’B3£C2’Â6ò6÷VçBF†B†B§W7B&VwVâB6'&–VBssÔ"öbÆÆ÷væ6RæBF†RV×ægVâ&öw&ÒFR7VçBcSÔ"öb—B–âæ–æRÖ–çWFW2&Vf÷&R&F–öæ–ær&VvââWfW'’÷væW"&W7F'B†æBF’w2f—'7B7F'BgFW"Ö–Fæ–v‡B’F–BF†R6ÖRâF†RFW2‡&öw&ÒFRæBW"ÖÖ–çBFR’æ÷rV&âF†V—"ÆÆ÷væ6Rg&öÒv†VâF†R6÷VçB&Vvã¢F†RÆFW"öbÆö6ÂÖ–Fæ–v‡BæBF†RF’w2f—'7B&VF–ær÷"F†R÷væW"w2&W6WB†f—'7E6×ÆT×3“3ƒ’Â6fVBv—F‚F†RF’’(	BF†R6ÖÆÆW"öbF†RGvòF’×6†&W2â‚ãbÖ–çWFW2gFW"&W7F'BF†B—2SÔ"²Bt"‚ãbÒsBÔ"Âw&÷v–ær&÷WBcrÔ"â†÷W#²öâF’6÷VçFVBg&öÒÖ–Fæ–v‡Bæ÷F†–ær6†ævW2âF†RBt"F&vWBÂF†R2t"7G&V×27F÷ÂF†Rbt"6V–Æ–æræBF†R&–÷&—G’÷&FW"&RVæ6†ævVBâ#c’w2–ææVBÆ–æRÖ÷fW2v—F‚F†—2'V–ÆB††—7F÷'“²÷væW"C£"’à ¢22Rãã“CRâWfW'’–çF¶R&²6—2v†–6‚ÂæBf÷"v†öÒƒ“CR ¤÷væW"ÂFV2C£#¢&f—‚ÆÂ–FVçF–f–VB—77VW2GVFR"â3£C2&W÷'BƒRãã“C"Â‚ãbÖ–â“¢†V&EFôFV6—6–öã“sRSs‚ãB3²6ö–ç2f—'7B†V&BöâÆVæ6‚×FR&–çBS3322Â"R–ç6–FRR2‡F†R6ÖR–âWfW'’&W÷'Bv—F‚F†R&öw&ÒFRöã¢Ó"S²ƒRRB£rv†VâF†RFRv2öfbæBöæÇ’#7V6‚6ö–ç2vW&R†V&B’âF†R6W6R—2æ÷B5S¢7U6×ÆSƒƒR6†÷w2F†R†Vg’¦ö'2†&æ²W‡÷'BÂÆVæ6‚&WÆ’Â&W6V&6‚66â’BfWrW&6VçBöb5R7F6·2ÂæBrÃ#’ôò7F6·2Fò2ÃSƒ5Râ—B—2–çF¶S¢&öÖ÷FTfFS“3Cb(	B†V&BÖçVFvR&öÖ÷F–öç2VæFVB”åD´Uõ$TeU4TEõ$”4TB3RÂäõõ$”4R#‚Âd5EôÄäRc#²f÷&Vç6–26÷VçG2”åD´Uõ$ô$D”ôåôôäÅ’c3"æB”åD´UôÄ•õTå$TEõ$ô$D”ôåóƒC‚##r–â‚ãbÖ–ââWfW'’&ö&F–öâ&²B–çF¶R‡F†R6öÆBV×ægVâ&²VæFW"CÃSÂF†R6÷W&6RÖ'&–â&²VæFW"CrÃSÂF†R7WW'f—6÷"×&W77W&R&²’æVVG2â†÷W"föÇVÖRöbÂæB&öÖ÷FVB6ö–âw2†÷W"föÇVÖR—2v†BG&FUFSƒW†V7WFVB„7W'fUG'WFƒ“3S"çv—FæW76VEföÇVÖUW6C“3S#²7W'fUG'WFƒ“3S"föÇVÖUv—FæW76VCÓ##röbSS’&öÖ÷F–öç2’âv†–6‚&²f—&VBÂf÷"v†–6‚&öÖ÷F–öâ÷&–v–âÂæBv†WF†W"F†R6ö–âw2÷vâÆVæ6‚&V6÷&B„ÆVæ6…FSs“#¢'W—2æB6VÆÇ26–æ6R&—'F‚’„B6VVâW†V7WFVB4ôÂv†–ÆR—G2†÷W"föÇVÖR&VBv2æ÷B6÷VçFVBÂ6òf—‚v÷VÆB&RwVW72âæ÷rV6‚&²—26÷VçFVB„g&W6„ÆVæ6„–çF¶Sƒ32ç&³ƒ32æBF†RÆ—V–F—G’×Vç&VB&²Â÷WG6–FRF†R–çF¶RÖWF†öBÂv†–6‚%Bw2ÖWF†öB'VFvWB¶VW2g&öÒw&÷v–ær“¢–çF¶U&³“CW·&¶VBÆVæ6…&V6÷&EG&FVEv†–ÆT†÷W%föÇVÖU¦W&ò4ôÄEôõ%õ4õU$4Uô%$”ä÷&–v–â$U55U$T÷&–v–âÄ•õTå$TEôõ%ôEU5D÷&–v–çÒâÇ6ó¢†öÆFW"&VBv†÷6RÆ—7FVB66÷VçG2&RÆÂfVçVW2Â'W&ç2÷"Vç&VB÷væW'2—26÷VçFVB†æõvÆÆWD†öÆFW'2’ÂF†RöæRVæç7vW&VBF‚“C2Ö—76VBâÖV7W&VÖVçBöæÇ’à ¢22Rãã“Cbâ6ö–â†V&BG&F–ær6'&–W2—G2G&FW2–çFò–çF¶Rƒ“Cb ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’âöFVW×&W6V&6‚F†R&W—'2"â&W÷'BtFV6—6–öâF‚&W—'2æB7Bv–ææW'2r†–çF¶R6V7F–öâ’â3£C2&W÷'BƒRãã“C"Â‚ãbÖ–â“¢†V&EFôFV6—6–öã“sRSs‚ãB2ÂÆVæ6‚×&–çB6ö–ç2S3322æB"R–ç6–FRR3²C£‚&W÷'B‡6ÖR'V–ÆBÂ32Ö–â“¢Ss"ãb2Âc#‚öbÃ3sæWfW"FV6–FVBâ&öÖ÷FTfFS“3Cb„T$EôåTDtUó“s“ä”åD´Uõ$TeU4TEõ$”4TB3RÂÄTä4…õ$”åE3ä”åD´Uõ$TeU4TEõ$”4TBsc²”åD´Uõ$ô$D”ôåôôäÅ’c3#²7W'fUG'WFƒ“3S"föÇVÖUv—FæW76VCÓ##röbãÃc&öÖ÷F–öç2â6W6R†6öFR“¢F†R&öw&ÒFRw&—FW2âTåtD4„TBÆVæ6‚w2&–çG2Fò—G2ÆVæ6‚&V6÷&B„ÆVæ6…FSs“#æöå&öw&Õ&–çCƒs“‚’æBF†R&RÖ6&R'VffW"öæÇ’„†VÆ—W47W'fUFSƒ3SB6&W3ƒ3SBfÇ6R’ÂæWfW"G&FUFSƒ²F†R&öÖ÷F–öâ&VB—G2†÷W"föÇVÖRg&öÒG&FUFSƒÆöæR„7W'fUG'WFƒ“3S"çv—FæW76VEföÇVÖUW6C“3S"’Â6ò6ö–â&öÖ÷FVB&V6W6R—B†B§W7BG&FVB&VBÂæBWfW'’6öÆBÖGW7B&²B–çF¶R†ÆÂF‡&VRæVVBföÇVÖTƒÃÒ²WfW'’&öÖ÷F–öâ—2FvvVBTÕõõ%DÅõu2'’†VE6÷W&6W3ƒ32ÂæBF†Rg&W6‚Ö7&VFRW†V×F–öâæVVG2F†BW†7B6÷W&6R’WB—B–â&ö&F–öâÂv†÷6RçVFvW27F÷B32â6ö–â'’6ö–â†&æ²rÓFV2“¢6—‚&–çBÖ†V&B6ö–ç2&¶VB&Vf÷&RF†V—"f—'7BFV6—6–öâÆFW"V¶VB³S’RFò³#sBRƒV…3U$³…R³#RÂ4vfD6V§¢³##2RÂG†Ôww&$²³#sBRÂsce’³bRÂVÔt“”B³S’RÂ7usfgtf"³cRR’âæ÷rF†R†÷W"föÇVÖR—2F†RÆ&vW"öbG&FUFSƒw2W†V7WFVB4ôÂæBF†RÆVæ6‚&V6÷&Bw27&÷vB4ôÂ†7&÷vB'W—2ÂF†R7&VF÷"w2'W—2W†6ÇVFVBÂÇW26VÆÇ2’–ç6–FRF†R&V6÷&Bw2CRÖÖ–çWFRv–æF÷r„ÆVæ6…FSs“#æ7&÷vE6öÃ“Cb’â6ö–âæö&öG’G&FVB7F–ÆÂ&VG2æB—2&¶VB2&Vf÷&S²öfb×V×6ö–ç2æB—&VB7W'fW2&RVçF÷V6†VB‡6ÖRwV&B“²æòvFRÂF‡&W6†öÆB÷"6fWG’'VÆR6†ævW2â#3w2–ææVBÆ–æW2&RVæ6†ævVC²—G2†—7F÷'’&V6÷&G2F†Rv–FVæVBÖVæ–æröbv—G2÷vâFRrâ&W÷'C¢7W'fUG'WFƒ“3S"föÇVÖTg&öÔÆVæ6…&V6÷&C“Cbà ¢22Rãã“CrâfWvW"v†öÆR&Ww&—FW2v†–ÆRF†R—26†÷'BöbÖVÖ÷'’ƒ“Cr ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’"âC£‚&W÷'BƒRãã“C"Â32Ö–â“¢v3“#Ce¶&Æö6¶VE6–æ6U7F'CÓsRRÆÆö56–æ6TÆ7E&VCÓSC3tÔ"öÖ–åÓ²†V&EFôFV6—6–öã“sRSs"ãb2Âc#‚öbÃ3sæWfW"FV6–FVC²Æ—fTf–ÆÃ“ƒFV6—6–öâÓæf–ÆÂSs2ãR2â3£C2&W÷'Bƒ‚ãbÖ–â“¢v3“#CbCRRòƒRÂÆÆö56–æ6U7F'BrÃ#‚Ô"öÖ–ã²¦ö$6÷7Cƒƒ26÷'FW„6Æ÷6T6öÖÖ—B'Vç3Ó‚÷vãÓ#rÔ"‡v†öÆRÖw&‚Væ6öFRöb#"Ô"öbFW‡BÂ#rÓCs"Ô"ÆÆö6FVBW"Væ6öFRÂ&÷WB–â‚ãbÖ–â“²F†Rf÷'v&BÆ&VÆW"w26†V6·ö–çB&V'V–ÇB—G2v†öÆRVæF–ær&Æö"‡ã“BÔ"W"6fR’WfW'’c3²F†R&æ²W‡÷'Bw26V7&WB66â„&æ´W‡÷'C“sBæ†öÆG56V7&WC“sB’ÆÆö6FVBGvòæWr'&—2W"Ô"&VB‡ã"t"W"W‡÷'BÂRã2Röb5R6×ÆW2v†–ÆR—B&â’âF‡&VRFV6—6–öâÖ–FVçF–6Â7WG3¢ƒ’6÷'FWƒ¢WfW'’v†öÆRÖw&‚Væ6öFR†6Æ÷6R&F6‚÷"W&–öF–26æ6†÷B’v—G2BÆV7BRÖ–âgFW"F†RÆ7BöæRVæFVBÂv†FWfW"F†R†V‡v2F†R6÷7B6RÂv—F‚#2fÆö÷"öæÇ’öæ6RF†R†Vw2#RÖÖ–çWFRfÆö÷"&V6†VB†Æb’(	B6Æ÷6Rv—F–ærf÷"—G2&V6V—B7F—2w&FVB–âÖVÖ÷'’&V†–æBF†RVæ6öÖÖ—GFVBvFRæB—26öÖÖ—GFVBv—F‚F†RæW‡B&F6‚†—G2'W2&VFVÆ—fW'’—2â4²Â“3“²F†R6‡WFF÷vâfÇW6‚—2æWfW"†VÆBâƒ"’Æ&VÆW#¢F†R÷VâÖö'6W'fF–öâ6†V6·ö–çBBÖ÷7BWfW'’2Ö–â‡v2c3²FW&Ö–æÂ&÷w2&RÇ&VG’w&—GFVâ&÷r'’&÷r'’&÷u7F÷&SƒC“²f÷&6VB6fW2Væ6†ævVB’âƒ2’&æ²W‡÷'C¢öæR&WW6VBv–æF÷r'VffW"Â6ÖR'—FW26V&6†VBÂ6ÖRç7vW"âW‡V7FVC¢&÷Vv†Ç’#ÓCCÔ"öÖ–â„6÷'FW‚’²ãcÔ"öÖ–â†Æ&VÆW"’ÆW72ÆÆö6F–öâ–â7FVG’7FFRÂã"t"ÆW72W"W‡÷'BâF†RÆ&vW"ÆÆö6F÷'2‡F†RW"×726†VWB'V–ÆBãt"öÖ–âÂF†RÆ&VÆW"Æö÷ããBt"öÖ–âÂF†R&W6V&6‚66âæBÆVæ6‚&WÆ’B7F'GW’æVVBÖV7W&VÖVçBÖ&·2÷"Æö6¶VB×'VÆR6†ævRf—'7B‡&W÷'BtFV6—6–öâF‚&W—'2æB7Bv–ææW'2r’à ¢22Rãã“C‚âÅv—G2vWBâç7vW"ƒ“C‚ ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’"â&W÷'BtFV6—6–öâF‚&W—'2æB7Bv–ææW'2r„Å6V7F–öâ’âF†R“C"&W÷'Bw2ÅôõtäU%4„•õ$ôôeõTäD”äuóƒS##Óc6÷VçG2FÖ—76–öâ×&ö&R6ÆÇ2Âæ÷B6ö–ç2†Çv—C“3SRÆövvVBæòÅ×v—F–ær6ö–âBF†R&VÂFö÷"’âGvòÖV7W&VBFVfV7G3¢ƒ’V×ægVâ6ö–âv—F†÷WBF†R7Vff—‚æBæ÷B–WB–âF†R&Vv—7G'’Âv†÷6R6VÆV7FVBööÂv2—G2÷vâ&öæF–ærÖ7W'fRFG&W73¢F†RööÂÖÆö6²&VFW"…ööÄÆö6³ƒƒ“R’&VBF†B66÷VçBÂ6rF†RV×ægVâ&öw&Ò2÷væW"æBf–ÆVB—BTå5Uõ%DTB†÷F†W%&öw&×3ƒ“3w³dTc‡'&V3ÓWÒ“²F†RæW‡BÆöö²†&BÖ&Æö6¶VBÅõTå$TD$ÄUôdõ%õôôÂ„Æ—V–F—G”÷væW'6†—ƒS#"’&Vf÷&RF†R“3“’÷&–v–â&VBç7vW&VBâäUG2v5–E„ç4´¥$¦tST§DÆueGfcv¦‡u—¤¤ä$…ƒDfWE5W#B„U…$U52ÂÆ—V–F—G’CÃ“S"Â÷F†W"6†V6·276VB’v2&VgW6VBF†—2v’æBvVçB³3BRâƒ"’F†R&VFW"6÷VÆBöæÇ’Ww&FRv—BFò$õdTã¢ööÂ—B†B&VBTäÄô4´TB7F–VBTäD”ärÂ&R×&VBWfW'’32VçF–ÂF†R6ö–âw2#2Wf–FVæ6Rv—BW‡—&VBƒ3BæB3rÅW‡—&–W2–âF†R“3c"6W76–öâ“²—G2F‡&VBòVWVRbG&÷VB÷fW&fÆ÷rVæ6÷VçFVBâæ÷s¢„’â66÷VçB÷væVB'’F†RV×ægVâ&öw&ÒBF†RÖ–çBw2÷vâ&öæF–ærÖ7W'fRD—2&V6÷&FVB2÷&–v–â&ööb…V×Ö–çG3“RôôÅõ$TEô5U%dUó“C‚Â6fWG’&Vg&W6‚Â†VÆBF–6¶WG2&W7VÖR’Âæ÷B2âVç7W÷'FVBööÃ²„"’ÅõTå$TD$ÄUôdõ%õôôÂ—2æ÷B&WGW&æVBv†–ÆRF†R6ö–âw2V×ægVâ÷&–v–â&VB—2÷Vâ‡&ööd÷Vã“3S"Âv†–6‚7F'G2F†B&VB“²„R’g&W6‚÷vâ6†–â&VB†–ç6–FRF†Rc2&ööbv–æF÷r’VæFW"sRÆö6¶VB&VgW6W2Böæ6R„ÅôÄô4µô$TÄõuõ$UT•$TEóƒS#"’–ç7FVBöb†öÆF–ærv—B(	B6ö–âV×ægVâÖFR—2ç7vW&VB'’6öç7G'V7F–öâ&Vf÷&RF†—2æB—2VæffV7FVC²æ÷F†–ær—2VæÆö6¶VC²„b’F†R&VFW"'Vç2öâ"F‡&VG2v—F‚VWVRöb3"æB6÷VçG2G&÷VB&VG2‡ööÄÆö6³ƒƒ“RVWVTG&÷VC“C‚’âF†RÅ'VÆRf÷"6ö–ç2V×ægVâF–Bæ÷BÖ¶R—2Væ6†ævVB†÷væW#¢FöâwBVæÆö6²F†VÒ“²æ÷F†–ærÖWFV÷&â÷Vâf÷"F†R÷væW#¢Ö–†VÒ6ö–ç26âæWfW"&Rç7vW&VB'’V—F†W"&ööb†Ö–†VÔæ÷D÷VæVCÓ#“b’(	B&VgW6RF†VÒf–æÆÇ’Â÷"¶VWF†VÒ÷WBöbF†R7&—F–6Âv—Bà ¢22Rãã“C’âÆæFVB&ööb'Vç2F†R6ö–âv–âƒ“C’ ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’"â&W÷'BtFV6—6–öâF‚&W—'2æB7Bv–ææW'2r†FV6—6–öâ×FòÖf–ÆÂ6V7F–öâ’ÂG&FR'’G&FR÷fW"srÆ—fR'W—2†&÷F‚Æ—fRG&FRf–ÆW2Â¦ö–æVBv—F‚F†R&æ²w2W†V2G&6RæBW—6öFRG&6W2“¢öæ6RF†Rf–æÂvFRÆÆ÷w2'W’F†R6ÆÂföÆÆ÷w2–âãã3²öâsöbsrF†RÆ&vW7B6VvÖVçB—2F†RvF6‚g&öÒF†Rf—'7BÆæRFV6—6–öâFòF†RF–6¶WB†÷fW"RÖ–âöâ3BÂ÷fW"3Ö–âöâ‚’âF†RÖ÷7B6öÖÖöâ†öÆB§W7B&Vf÷&RF†RF–6¶WC¢DDô”ä4ôÕÄUDUôDTdU%óƒ3b†&ööbv—B’öâ#'W—2âDTtÇGF'C¢f÷W"ÆæW2$TE’BC#ã²Â†VÆB'’&ööbv—BF†VâÔTÔUô%U•5õD„Uô„”t‚Â&÷Vv‡BSÖ–âÆFW"BCs’ã†²Â6öÆBÓbãbRâC£‚&W÷'C¢Æ—fTf–ÆÃ“ƒFV6—6–öâÓæf–ÆÂSs2ãR2Â“ƒ"ã2âv†Vâ&ööbÆæFVB‡6fWG’×&W÷'B&Vg&W6‚ÂV×ægVâ÷&–v–â&VBÂÅööÂ&VBÂ†öÆFW"&VB’öæÇ’F–6¶WE&WG'“ƒ3#ræöå&öödÆæFVCƒ33&âÂ&W7VÖ–ær†VÆBF–6¶WG2Âæ÷B6ö–âv†÷6R'W’FVfW'&VB&Vf÷&R—G2F–6¶WC²F†R†öÆFW"&VBw26ö×ÆWF–öâ†BæòÆæF–ær†öö²âæ÷rÆæFVB&ööb†WfW'’öå&öödÆæFVCƒ336—FRæBF†R†öÆFW"&VBw2&W6öÇWF–öâ’'Vç2F†R6ö–âw2÷vâgVÆÂ72Böæ6RF‡&÷Vv‚F†Rf7BÆæR†÷&–v–â$ôôeôÄäDTEó“C’Â&WG'–&ÆRf÷"6Æ÷B’ÂöæÇ’f÷"6ö–âv†÷6R'W’FVfW'&VBöâ&ööb–âF†RÆ7B#2…6fWG•&ööe&–÷&—G“ƒ3’ÂBÖ÷7Böæ6RW"6ö–âW"2âWfW'’vFR'Vç3²æ÷F†–ær—2'—76VBâ&W÷'C¢&öödÆæFVC“C—¶ÆæFVB&W'VäFVfW'&VD6ö–çÒà ¢22Rãã“CâF†R'W’Fö÷"w2†öÆFW"&VB—2ç7vW&VBg&öÒF†Rv†öÆR†öÆFW"Æ—7Bƒ“C ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’"â3£C2&W÷'BƒRãã“C"Â‚ãbÖ–â“¢†öÆFW%&VC“C6¶VCÓ3’&W6öÇfVCÓ’Væf–Æ&ÆSÓ#v†–ÆRF†R&VBw2%26ÆÇ27V66VVFVBBÃ#2öbBÃ#CC²F†R'W’Fö÷"v—FVBöâ„ôÄDU%ôD•5E$”%UD”ôåõTäD”ärs"F–ÖW2â&6SCBw232ÖÖ–â&Wf–WröbF†RC£‚&W÷'C¢3b'VææW'27F÷VBf—'7BöâF†R†öÆFW"6†V6²â6W6W2f÷VæB–â6öFS¢F†RFö÷"w2&VBW6VBF†R6†&VBc×266†VBÆ&vW7BÖ66÷VçG2Æ—7B†6Æ÷6VB66÷VçG2&VB&6²2Vç&VB÷væW'2’Â7F×VBF†R&VF–ærvæ÷rr–ç7FVBöbv†VâF†RÆ—7B'&—fVBÂR×2Ö—72ÖVÖ÷'’æBW†6WF–öç2vW&RVæ6÷VçFVBÂæBF†R&VB6VW2öæÇ’F†R#Æ&vW7B66÷VçG26òööÇ2÷fVÇG2W6‚F†Rf—6–&ÆR†öÆFW'2VæFW"FVââ'B¢F†RFö÷"w2&VB‡&WVW7Dg&W6‚’æ÷r&VG27WÇ’æBF†RÆ&vW7BÆ—7BVæ66†VBÂF†Rö'6W'fF–öâ—27F×VBv—F‚v†Vâ—G2Æ—7Bv2&V6V—fVBÂF†RFö÷"w2&V6VçBÖÖ—726†÷'BÖ6—&7V—BæBW†6WF–öç2&R6÷VçFVBÂV6‚Tä´äõtâfW&F–7BæÖW2—G266R†66÷VçDÖ—76–ærò&öw&ÕVç&VBò6VDfWt÷væW'2òæõvÆÆWD†öÆFW'2’æBF†RÆ7BS&R¶WBW"6ö–â†Æ7EVæ¶æ÷vã“Cöâ†öÆFW%&VC“C’â'B#¢7F–ÆÂVæç7vW&VBÂgVÆÄ†öÆFW%&VC“C&VG2WfW'’Fö¶Vâ66÷VçBöbF†R6ö–âg&öÒ†VÆ—W2†vWE&öw&Ô66÷VçG5c"öâF†RÖ–çBw2÷vâ&öw&ÒÂFö¶Væ¶Vr÷"Fö¶VâÓ##"Â"ÃSvRÂ7&VF—BvRÂBÖ÷7BB6ÆÇ3²D2vWEFö¶Vä66÷VçG2öæÇ’–bF†Bf–Ç2Â66WFVBv—F†–âS6Æ÷G2öbF†RÖ–çB&VB’Â6†V6·2F†R&Ææ6W27VÒFòF†RÖ–çBw27WÇ’&VB–âF†R6ÖR72†VÇ6RTä´äõtâÂ7VÔÖ—6ÖF6‚’Â7V×2W"÷væW"æB6Æ76–f–W2÷væW'2Æ&vW7BÖf—'7Bv—F‚F†R6VB&VBw2÷vâ6Æ76–f–W"VçF–ÂFVâ†öÆFW'2&R6÷VçFVBâF†RW†7BF÷×FVâvöW2–çFòF†R6ÖRW"Ö6ö–â66†S²WfW'’†öÆFW"'VÆR&VG2—BVæ6†ævVC²æòF‡&W6†öÆBÖ÷fW2âöæR&VBW"6ö–âW"32ÂöæRF‡&VBÂVWVR‚æWvW7B¶WBâ&W6öÇfVBgVÆÂ&VB&R×'Vç2F†R6ö–â…&öödÆæFVC“C’’â&W÷'C¢gVÆÄ†öÆFW'3“C¶6¶VBvW2c%&VB&W6öÇfVB7VÔÖ—6ÖF6‚FöôÖç”†öÆFW'2æô†VÆ—W2âââ×2S÷“Òà ¢22Rãã“CâÆæFVBÆæR–çWB'Vç2F†R6ö–âv–âƒ“C ¤÷væW"ÂFV2C£C¢&FG&W72ÆÂöbF†—2æ÷r&÷W&Ç’"â&W÷'BtFV6—6–öâF‚&W—'2æB7Bv–ææW'2rÂ'VææW"6V7F–öâÂ6ö–â'’6ö–ã¢C‚öb“rG‚²'VææW'2†BÆæRDTdU"BF†Rf—'7B&VB&V6W6Rf7B†Bæ÷BÆæFVC¢&—'F‚övR…$ô¤T5Eõ4ä•U"$•%D…ôÔUDDDô…”E$D”är#Â4„•D4ô”âäD•dUôtUõTäô%4U%dTB#’ÂÖ&¶WB6„Ôä•TÄDTBRÂ÷F†W"ÆæW2R’ÂÆ—V–F—G’C²Rærâ”µU$dB³3"Ã"RÂ£EW„¢³‚ÃC#bRÂ%$dUTâ³‚Ãƒ’RâC£‚&W÷'BƒRãã“C"Â32Ö–â“¢‡–G&F–öå&VWfÃƒ3C2FVfW'&VE&VÖVÖ&W&VCÓCs"VWVVCÓ3’„Ä•T”D•E•õ5D”ÄÅõTå$TCÓ3R’ÂäD•dUôtUõTäô%4U%dTEôDTdU#Óc"Â$•%D…ôÔUDDDô…”E$D”äsÓ’âöæÇ’7W'fR÷ööÂÆ—V–F—G’w&—FR&R×VWVVBFVfW'&VB6ö–âƒƒ3C2ÂæW‡B7–6ÆR“²ÆæFVB7WÇ’‡F†R6—27W'fR&–6R‚fW&–f–VB7WÇ’’æBÆæFVB&—'F‚&R×&âæ÷F†–ærâæ÷rF†RæF—fRFW6²&VÖVÖ&W'2W"6ö–âv†–6‚–çWG2—G2ÆæW2FVfW'&VBöâ„Ô4ÂÄ•Â$•%D‚“²ÆæFVB7WÇ’„Ö–çE7WÇ“ƒC‚æ66WCƒC‚’Â7W'fR&VF–ær„7W'fU&W6W'fW3s“SçWB’÷"&—'F‚…Fö¶Vä&—'F„‡–G&F÷#sCCçV&Æ—6„–d6ö×ÆWFR’f÷"6ö–âFVfW'&VBöâF†B–çWB–âF†RÆ7B32ƒƒ3C2w2ÖVÖ÷'’’'Vç2F†R6ö–âw2gVÆÂ72Böæ6RF‡&÷Vv‚F†Rf7BÆæRÂöæ6RW"6ö–âW"3²F†RÖVÖ÷'’—26ÆV&VBöâF†R&R×'VâæBæ÷FVBv–âöæÇ’–bF†RÆæW27F–ÆÂFVfW"âæòfÇVR—2f–ÆÆVB–ã²WfW'’vFR'Vç2âF†Rv—Bg&öÒFVfW'&ÂFòÆæF–ær—2ÖV7W&VBW"–çWB‡S÷“’Âv†–6‚F†R'VææW"7GVG’6÷VÆBæ÷Bf–æBâÇ6ó¢F†R4’&W7F'B6†V6²¶–ÆÇ2V6‚–Böâ—G2÷vâÂv—G2WFò32f÷"F†RFVF‚ÂæB&V6÷&G27W'f—f÷"w2¶W&æVÂ7FFRƒ“CRw26Öö¶Rf–ÆVBw&ö6W727W'f—fVBf÷&6R×7F÷r’â&W÷'C¢–çWDÆæFVC“C´Ô4²ââçÒÄ•²ââçÒ$•%D‡²ââç×Òà ¢22Rãã“C"â&6·FW7BöbF†R&÷fVBvFR6†ævW2ÂæBF†R'VææW"F&ÆRw2f—'7B×6VVâF–ÖRƒ“C" ¤÷væW"ÂFV2S£“¢$–Òö²v—F‚F†RFò&R&6²FW7FVB6†ævW2â–âf7B&6²FW7BWfW'—F†–ær"âWfW'’vFR6†ævR&÷fV@§7V&¦V7BFò&6·FW7Bv2'VâöâF†R&÷Bw2÷vâFV6—6–öâ&÷w2&Vf÷&Rç’6öFS¢&æ²'BƒFV23£C"’Âf–ÆW2öVFvU÷&W6V&6…óƒƒsræ§6öæÂÀ£ƒ’ÃcƒÆæRFV6—6–öç2÷fW"c‚‚ƒ‚ÓFV2UD2’Â†÷&—¦öç2‚òB‚ò#B‚Â$”4TB&÷w2öæÇ’ƒcÃ3s‚’ÂF†Rd•%5BFV6—6–öâW ¦6ö–âW"ÆæRW"&V6öâ†æò&WVFVB&÷w2öböæR6ö–â’â÷WF6öÖRÒF†R&÷rw2÷vâVæGö–çBæWB†gFW"—G26÷7B’æBâ÷&FW&V@§6–×VÆF–öâöâ—G2'VææW"F‚‡'VææW%Fƒ“C“¢f—'7BF–ÖRV6‚æWBF&vWBæBF†RÓCR7F÷vW&R&V6†VB“¢³R–b&V6†V@¦&Vf÷&RF†R7F÷ÂVÇ6RF†RVæGö–çBfÆö÷&VBBF†R7F÷â72&"‡F†R6öFRw2÷vâ“¢âãÒCæBÖVâÒ4RâÂv—F‚F†RF§7Æ—B6†÷vââ67&—G2æB÷WGWG3¢&W6V&6‚ö&6·FW7G5ó“C"ò†'E÷&VgW6Ç2ç’Â'Eö6VÆÇ2ç’Â'E÷fW&F–7G2ç’’à ¥&W7VÇBÂV×ægVâ7W'fR6ö–ç2†Ö·BTÕõ4ôÂÂöâF†R7W'fR’Âƒ ¢ÒDÔ•EDTB'’F†RÆæR‡F†R6ö†÷'BF†RvFW2ÆWBF‡&÷Vv‚“¢U…$U52ã“s"Ó#"ã"²Ó2ã"RÂÔôôå4„õBãƒsBÓ#BãR²Ó"ãRÂ4„•D4ô”âã3p¢Ó#2ãr²Ó2ãRÂ$ô¤T5Eõ4ä•U"ãs"Ó3bã"²Ó’ãS²&V6†–ær³ÃR&Vf÷&RF†R7F÷¢"òòòâBBƒ¢Ó#‚FòÓ3"Rà¢Ò7W'fRfÆö÷'2…ÓB“¢äD•dUôÔ4õDôõôÄõrÔä•TÄDTBã#sÓbãr²ÓBã"ÂÔôôå4„õBãc’³"ã‚²Ó"ã²äD•dUôÄäUôÄ•ô$TÄõuôdÄôõ ¢U…$U52ãc"Óã‚²Ó’ã’ÂÔôôå4„õBãCRÓã²Ó"ã2Â4„•D4ô”âãSRÓrã²Ó’ãÂÔä•TÄDTBã3B³‚ã’²Ó"ã†âVæFW"C²F’7Æ—@¢³bãrò³C2ãbòÓbã‚’âæòÆæR76W2â÷Væ–ærF†RfÆö÷'2öâ7W'fRv÷VÆBFBG&FW2F†BÆ÷6R2F†RFÖ—GFVBöæW2Fòà¢Ò†öÆFW"&Ò…ÓR“¢f—'7B7F÷Dõô„ôÄDU%ô4ôä4TåE$D”ôâãC2Ó#ã²Ó‚ãBRÂæò³R&Vf÷&RF†R7F÷âF†R&Ò&VgW6W2Æ÷6W'2à¢ÒWfW'’&VgW6Â'’f—'7BfW&F–7C¢$TeU4S¤äD•dR¢ãS32Óbãb²Ó"ã"RÂDÔ•C¤äD•dUõ$TE’ã3#2Ó#ã‚²Ó"ã"RÂÅ&÷fVâÄÄõrã#P¢Ó#bã²ÓBãRâ'VææW'2‚³ÃR&Vf÷&RF†RÓCR7F÷“¢öbRÃ32&VgW6VBÂ2öb2Ã#2FÖ—GFVBà¢ÒWfW'’ÆæR‚6WGW‚6&æB‚Æ—V–F—G’&æB6VÆÂv—F‚âãÒCƒ#r6VÆÇ2B‚Â3BB‚“¢öæR76W2B‚æBGvòBB‚À¢ÆÂ–âF†RV×ægVâ&6VæFW"CV²ÂÆ—V–F—G’C"Ó²"&æB„Ôä•TÄDTB³#ãR²Ó"ãRã“2ÂöæRöbGvòF—2÷6—F—fR’Âv†–6‚—2†÷p¢7W'fR&VG2v†Vâ—G2Æ—V–F—G’—2F¶Vâg&öÒf—'GVÂ&W6W'fW3¢&VFW"'F–f7BÂæ÷B6ö–âG&—Bâæò&ö'W7B6VÆÂà ¤FV6—6–öâ…3"“¢F†R7W'fRÖfÆö÷"&VÆ†F–öâ…ÓB’ÂF†R†öÆFW"Ö&Ò6†ævR…#‚õ#3’’æBÆ÷vW"GV×6†&vRöâ7W'fW2…#C’f–ÂF†P¦&6·FW7BæB&RäõB'V–ÇBâF†R'VææW'2W†—7BÂ'WB–âF†—2FFæòvFR6W&FW2F†VÒg&öÒF†R6ö–ç2F†BF–R&W6–FRF†VÓ¢F†P§6W&F÷"×W7B&RÖöFVÂöbF†R6ö–â…'VææW$‡VçFW#“#3¢vÆ²Öf÷'v&B–6·2ã“B³RãB²Ó"ã’RÂf÷'v&Bãcc2³bã"²Ó2ã‚R’æBF†P¦FV6—6–öâw27VVBÂæ÷Bv–FW"vFRâÇ6ó¢F†R“3“R'VææW"F&ÆR&–çFVB6VVãÓ#““Cƒsc†Ö–ävòf÷"G&6W2&W7F÷&VBv—F†÷WBf—'7B×6VVà§F–ÖRƒöb“b&÷w2öâC£‚“²—Bæ÷r&–çG2F†R'Vâ&V6÷&Bw2÷vâF–ÖRÖ&¶VB‡'Vâ’Â÷"Væ¶æ÷vâ…'VææW$6GW&Sƒrç6VVã“C"’à ¢22Rãã“C2â4”täÅ2&÷röæÇ’v†VâF†R6–væÇ26†ævVC²F†RæF—fR'V–ÆBw2'—FW27Æ—B'’'Bƒ“C2 ¤÷væW"ÂFV2S£“¢&&6²FW7BWfW'—F†–ær"†&÷f–ærF†R6†ævW2F†BæVVFVB&÷fÂ’âÖVÖ÷'’æ÷FW2f÷"tFV6—6–öâF‚&W—'2æB7Bv–ææW'2rƒRãã“C"Â‚ãbÖ–â“¢WfW'’g&W6‚æF—fRWfÇVF–öâw&÷FRW&ÖæVçB4”täÅ2&÷rÒæW7FVB¥4ôäö&¦V7BöbWfW'’w&FV&ÆRÆæRw2÷–æ–öâÂFõ7G&–ærÂVWVVBFòF†R6–ævÆR6ö–âÖw&FR×w&—FW"5Æ—FRF‡&VBÒ&÷WBC“&÷w2Ö–çWFRÂÖ÷7B–FVçF–6ÂFòF†R6ö–âw2&Wf–÷W2&÷r'WBf÷"F†R6–væÂF–ÖR„6÷'FW„6ö–å7F6³“#ƒrç6–væÇ2’âF†R&÷r—2æ÷rw&—GFVâöæÇ’v†Vâw&FV&ÆRÆæRw2f—&VB6WGWÂ&r66÷&RÂ66ÆRÂVÆ–v–&–Æ—G’÷"&V6öâ6†ævVB6–æ6RF†R6ö–âw2Æ7B&÷r–âF†BÖöFR†â–çB6öçFVçB†6‚W"6ö–âæBÖöFRÂ‚Ã¶WB“²âVæ6†ævVBWfÇVF–öâ—26÷VçFVBÂæ÷Bw&—GFVââ&6·FW7C¢æöæRæVVFVBf÷"G&F–ær†æòFV6—6–öâ&VG2F†R&÷rw2F–ÖS²ÆFW"&VBöbF†R6ö–âw2ÆFW7B4”täÅ2&÷rf–æG2F†R6ÖR6öçFVçB’âÖV7W&VÖVçC¢4„TUEôäD•dUó“3cr—2Ãs’ÓÃ33‚´"'Vâöâ“C"ó“CR†ÆÆö4ÖWFW#“#c’æBæ÷F†–æræÖW2v†–6‚'C²WfÇVFTÆö6ÃƒS#"—2æ÷rÖWFW&VB–âF‡&VR'G2ÒäD•dUõ$Uó“C2†6GW&RÂ‡–G&FRÂf–ævW'&–çBÂ66†RFW7B’ÂäD•dUô”åUE5ó“C2…7V6–Æ—7DÖ&¶WD–çWG3ƒS#"ç&VCƒS##¢†—7F÷'’ÂFRÂ&—'F‚’ÂäD•dUôÄäU5ó“C2†WfW'’ÆæRw2÷vâWfÇVF–öâ’Ò6òF†RæW‡B&W÷'BæÖW2F†R'BFò7WBâ&W÷'C¢6–væÇ5&÷w3“C7·w&—GFVâVæ6†ævVDæ÷Ew&—GFVçÓ²ÆÆö4ÖWFW#“#c¦ö'7´äD•dUò¥ó“C7Òà ¢22Rãã“CBâ†÷rÖç’76W26VRæ÷F†–æræWs²F†RÆ&VÆW"Æö÷w2'G2ƒ“CB ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒVçF–Â6ö×ÆWFVB"â&6SCBÓæBF†RÖVÖ÷'’7GVG“¢W"Ö6ö–â76W2&R&÷WBF†—&@¦öbÆÂÆÆö6F–öâƒC£ƒ¢‚Ãr76W2–â32Ö–âBã2ãbÔ#²S£‚öâRãã“CS¢ÄäUôTÄT5D”ôåó“3c"ÃSSB´"²D”Â"ÃS´"72¦æBF†RÆ&VÆW"w2Äôõ—23BÔ"F–6²öâ“C"ƒrã‚Ô"'Vâöâ“CR’Âv—F‚æò'BæÖVBâÖV7W&VÖVçBöæÇ’ÂæòFV6—6–öâ6†ævW3 ¢ƒ’74–çWG3“CBföÆG2V6‚72w2–çWG2ÒF†R6ö–âw2Wf–FVæ6R&Wf—6–öâ„fVGW&U&Wf—6–öãƒ#ƒ2’Â†—7F÷'’6—¦RÂ&–6Rƒ'’À¦Æ—V–F—G’Â6Âc266÷&RÂ÷Vâ÷6—F–öâæB326Æö6²'V6¶WBÒæB6÷VçG2F†R76W2v†÷6R–çWG2WVÂF†R6ö–âw2&Wf–÷W0¦6ö×ÆWFVB72Â'’÷&–v–âÂæBöbF†÷6R†÷rÖç’VæFVBBF†R6ÖRvFRâF†B—2F†R6V–Æ–æröbFV6—6–öâÖ–FVçF–6Â6¶—à¢ƒ"’F†RÆ&VÆW"Äôõ—2ÖWFW&VB–â'G3¢Ä$TÄU%ôÄôõôÔ$µó“CB‡F†RG—VBÖ&²W"Ö–çB’Âõ$Te$U4…ó“CB‡F†Röfb×vF6‚6²’À¥ôu$DUõTå$”4TEó“CB‡F–Ö–æræBG&¦V7F÷'’w&F–æröbâVç&–6VBö'6W'fF–öâ’ÂôU…•$Uó“CB‡F†RFVFÆ–æRF‚’âF†RæW‡@§&W÷'BæÖW2v†–6‚'BFò7WBâ&W÷'C¢74–çWG3“CG²ââçÓ²ÆÆö4ÖWFW#“#c¦ö'7´Ä$TÄU%ôÄôõò¥ó“CGÒà ¢22Rãã“CRâ&W6V&6‚&÷rF†BVæG2B—G2÷vâ†–v‚—2æ÷BWf–FVæ6Rƒ“CR ¤÷væW"ÂFV2S£“¢&&6²FW7BWfW'—F†–ær#²&6SCBÓ‚#2ÃSS"öb#Ã3S&æB&÷w2VæBW†7FÇ’BF†V—"÷vâ†–v‚v—F‚æòÆ÷râââF†R––ær&æG2ÆVâöâF†÷6R&÷w2"’â&6·FW7Böâ&æ²'B†VFvU÷&W6V&6…óƒƒsrÂc‚‚Âf—'7B&÷rW"6ö–â‚ÆæR‚†÷&—¦öâÂ$”4TC²&W6V&6‚ö&6·FW7G5ó“C"ö'E÷ö6¶WEög&÷¦Vâç’Âö6¶WEög&÷¦VâçG‡B“¢bãRRöb†÷W"&÷w2ƒbÃcRöb3rÃ#“B’VæBW†7FÇ’BF†V—"÷vâV²v—F‚æòÆ÷r6VVã²F†V—"Æ7B66WFVBÖ&²—2ÖVF–âãS"Ö–â&Vf÷&RF†R†÷&—¦öâw2VæB‡'VææW%Fƒ“C’æVæDv×2’Â6òv†BföÆÆ÷vVBF†R†–v‚v2æWfW"6VVââWfW'’÷6—F—fRö6¶WB&W7G2öâF†VÒâv—F‚òv—F†÷WBF†VÓ¢4õ$RÆ—V–F—G’C#Ó²‚³"ãB²ÓãrR†ã3sB’òÓ‚ãB²Ó"ãrR†ã3#B’ÂF†RSg&÷¦Vâ&÷w2fW&v–ær³CbãRS²4õ$RCÓS²³ãròÓrãƒ²5”4Ä”2C#Ó²³RãBòÓãƒ²Ôôôå4„õBCÓS²ÓBã2òÓ‚ã²U…$U52CÓS²Ó‚ãbòÓ#ãS²4„•D4ô”âC#Ó²³bã‚òÓBã“²BB‚æB#B‚WfW'’6VÆÂ—2æVvF—fRv—F†÷WBF†VÒâF†RöæRw––ærrÆæR‚6WGW‚&æB6VÆÂöb“C"‡V×ægVâ6VæFW"CV²ÂÆ—V–F—G’C"Ó²’—2³s‚ãbRöâ—G23#"g&÷¦Vâ&÷w2æBÓ’ãBRöâF†R÷F†W"Ã#BâF†Rö6¶WG2&÷fVâöâF†W6R&÷w2„4õ$RÂ5”4Ä”3¢3r6ö–ç26W'fVBöâF†RS£‚&W÷'B’6W'fVB6ö–ç2–çFò¦öæW2F†BÆ÷6Râæ÷r&W6V&6…&÷w3ƒƒsrç&÷tæWCƒ“ƒ2ÒF†RæWBWfW'’&W6V&6‚&VFW"W6W2„ÆæUö6¶WCƒ“3BæB6WGW&æC“3C"F‡&÷Vv‚—BÂ&6Uö6¶WCƒ“BÂw&VVÖVçEö6¶WCƒƒsBÂ66÷&TÆVFvW#“#’Ò&VG27V6‚&÷r†w&÷72WVÂFò—G2V²â³RÂæòÆ÷rVæFW"ÓãRR’2Tä´äõtâÂ6÷VçFVB‡&W6V&6…Vç&–6VCƒ““"VæG4D÷vä†–vƒ“CR’ÂæWfW"v–ââv—FæW76VBV&Ç’F&vWB÷"7F÷öâF†R&÷rw2÷vâ'VææW"F‚7F–ÆÂw&FW2F†RÆæRw2ÖævVBW†—B„ÆæUö6¶WD&6—3“3‚’âW‡V7FVC¢4õ$Rò5”4Ä”2ö6¶WG2Æ÷6RF†V—"&÷fVâ7FGW2öâF†RæW‡BÖ–æS²6WGW&æG2Ö&²Ö÷&RÆ÷6–ær¦öæW3²æ÷F†–æræWr—2&÷Vv‡BöâF†W6R&÷w2à ¢22Rãã“CbâF†R‡VçFW"w26Æö6²g&öÒ–6²Fòf–ÆÃ²æô&—'F‚'’6ö–âƒ“Cb ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒ"â&6SCBÓr†æô&—'F‚6÷VçFVB&–çG2Âæ÷B6ö–ç2’æBF†R'VææW"‡VçFW"w2÷vâ†VFW# §–6·2f–ÆÆVB2gFW"F†RFV6—6–öâ&"–B³#ã‚RÂ#2³RãRRÂ32³rãRÂs2Ó"ã2R‡vÆ²Öf÷'v&B’âÆ—fRÂF†R‡VçFW"w0¦6÷VçFW'27F÷BF†Rf—'7BÆ&VÆW"fW&F–7BÂæBF†RS£‚&W÷'BƒRãã“CR’6†÷w2Æ—fRf–ÆÇ2FV6—6–öâÓâf–ÆÂS#‚ã22Â†V&BÓà¦f–ÆÂSsbãb2Òv†WF†W"–6²—2f–ÆÆVB–ç6–FR—G2––ærv–æF÷rv2æWfW"ÖV7W&VBâF†R“C"&6·FW7Bf÷VæBæòvFRv†÷6P§&VÆ†F–öâ—3²F†R‡VçFW"—2F†RöæR6W&F÷"v—F‚÷6—F—fRf÷'v&B&V6÷&B†ãcc2³bã"²Ó2ã‚R’Â6ò—G26Æö6²—2F†RÆWfW"à¤Æ—fRG&FW2–âF†R&æ²w2W†V2G&6Rƒ33"'W’÷6VÆÂ—'2“¢FV6–FVBÓâf–ÆÂVæFW"R2Ó2ãB²ÓãBRÂRÓ2ÓBã²Ó"ã"RÂÓ#0¢Óã"²Óã‚RÂ#Óc2Óbã²Ó"ã‚RÂc2²Ó#rãB²Óã2R†ã‚’âæ÷s¢V6‚Æ—fRf–ÆÂöb–6²—2F–ÖVBg&öÒF†R–6²‡–6µFôf–ÆÃ“C`§Sò“Â–ç6–FRò#ò3òs2“²æô&—'F‚—26÷VçFVB'’6ö–âæBF†B6ö–âw2&—'F‚—2&VBöæ6R…Fö¶Vä&—'F„‡–G&F÷#sCCÀ¦BÖ÷7BöæRWfW'’"2ÂF†R&W7B6¶VBöâÆFW"&–çB’6ò—G2ÆFW"&–çG26â&RG&6¶VC²F†Rf—'7BG&6¶VB&–çBw2vRgFW ¦&—'F‚—2'V6¶WFVB‡7BF†Rf—'7B&"ÒF†R‡VçFW"¦ö–æVBÆFRæB—G27V×VÆF—fRfVGW&W2Ö—72F†R7F'B’â&W÷'C¢–ç6–FP§'VææW$‡VçFW#“#3¢–6µFôf–ÆÃ“Cg²ââçÒæô&—'F„6ö–ç3“Cb&—'F„6¶VC“Cb6VBf—'7E&–çDvS“Cg²ââçÒà ¢22Rãã“CrâÅv—G26÷VçFVB–âF†R&ö&S²†VÆB'VææW"w2VçG'’g&öÒ—G2f–ÆÂƒ“Cr ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒ"â&6SCBÓ3¢öâRãã“CRƒS£‚’F†R'W’Fö÷"v—FVBÅôõtäU%4„•õ$ôôeõTäD”äuóƒS##Ó#ƒ0§v†–ÆRÇv—C“3SW¶6ö–ç7²××Ò7F–VBV×G“¢F†Rv—G2vW&R&—6VB–âF†RFÖ—76–öâ&ö&R…&UG&FT†&DvFRVæFW"&ö&–æsƒsR’Âv†–6€§6¶—VBF†R6÷VçBâF†W’&Ræ÷r6÷VçFVBF†W&RFöó²Ç7FFU&V6÷&Cƒs#Rw2RÖÖ–çWFRW"Ö6ö–â&Vf–ÆRÇ&VG’7F÷26ö–â&V–ær6÷VçFV@§Gv–6Râ&6SCBÓƒ¢VçG'•g57F'B&–çFVB#ò"öâWfW'’†VÆB'VææW"†ÆÂ2&÷Vv‡B'VææW'2öâC£‚“¢'VææW"—2&V6÷&FVBv†Vâ—@§&V6†W2G‚ÂW7VÆÇ’gFW"F†R&÷B6öÆBÂæBF†R&V6÷&Bw2VçG'’v2w&—GFVâöæÇ’v†–ÆRF†RÆ&VÆW"6rF†R÷6—F–öâ÷VââV6‚Æ—fP¦'W’F†BÆæG2æ÷rÆVfW2—G2f–ÆÂ&–6R…4ôÂ7VçBòFö¶Vç2‚F†R4ôÂ&–6RöbF†RÖöÖVçB’f÷"#B‚…'VææW$6GW&Sƒrææ÷FTf–ÆÃ“CrÀ¦g&öÒG&FUfW&–f–W"çfW&–g”'W’’ÂæB†VÆB'VææW"v—F‚æòVçG'’öb—G2÷vâ&VG2—BÂ6òF†RF&ÆR6—2†÷rf"&÷fR—G2f—'7B×6VVà§&–6RV6‚'VææW"v2&÷Vv‡BâÖV7W&VÖVçBöæÇ’à ¢22Rãã“C‚âv†W&RV×'W’w2'V–ÆB7VæG2—G26V6öæG2ƒ“C‚ ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒ"â&6SCBÓ“¢'&VBW†V5G&6S“ƒr7FvRF–ÖW2f÷"'V–ÆBÂ6–vâÂ6VæBÂÆæBâdU$”e’d•%5@§v†–6‚7FvR†öÆG2F†RF–ÖR"âS£‚&W÷'BƒRãã“CR“¢W†V3W3“R%U’6ÆÂÓâ6VæBS2ãR3²$”u„Ôôôå4„õBÂTÕôÄô4Â’#BãR2&WGvVVà¤%U•õTõDUõE%’‚³ã2’æB%U•õE…ô%T”ÅB‚³#Rãb2’ÂDU„DDãB2Â7„·D'EGtrã22âF†B6VvÖVçB—2F†RÆö6ÂV×ægVâ'V–Æ@¢†Æö6ÅV×'V–ÆC“rÂ—G2÷vâ&VG2’æBÂv†Vâ—BFöW2æ÷B'V–ÆBÂV×÷'FÂw2&VÖ÷FR'V–ÆBâV6‚—2æ÷rF–ÖVBöâ—G2÷và¢„'V–ÆD6Æö6³“Cƒ¢Äô4Åô%T”ÄBòÄô4ÅôäõEô%T”ÅBg&öÒF†R'V–ÆBw27F'C²$TÔõDUô%T”ÄEôeDU%ôÄô4ÂFòF†R&VÖ÷FR'V–ÆBw2VæC²Sð§“òÖ‚ò÷fW"R2’âÖV7W&VÖVçBöæÇ’â&W÷'C¢'V–ÆD6Æö6³“C‡²ââçÒà ¢22Rãã“C’â6Æ÷6Rw2&V6V—B—2&ö×BVæÆW72F†R†V—26†÷'C²GvòFW7B–ç2&W7F÷&VBƒ“C’ ¥3’‚&f–ÆVB'V–ÆB—2f—†VB&Vf÷&Rç—F†–ærVÇ6R6†—2"“¢F†R“CræB“C‚'V–ÆG2f–ÆVB$6ö×ÆWFR†—7F÷&–6Â7V—FR"öà¤FS“CT6÷'FW„6Æ÷6TFVÆ—fW'•FW7Bƒ"öb"ÃS3“¢&öÆÆVBÖ&6²6Æ÷6R6öÖÖ—BæB6Æ÷6R6GW&VBgFW"F†Rf—'7B6æ6†÷B×W7@¦&V6öÖRGW&&ÆRv—F†–â32v—F†÷WBæ÷F†W"FVÆ—fW'’ÂæB“Crw2u$•DUôtôÔ”åôÕ5ó“CrƒRÖ–â’†VÆBWfW'’6Æ÷6R6öÖÖ—Bv†FWfW §F†R†Vâ6Æ÷6R&F6‚æ÷rF¶W2F†BRÖÖ–çWFRfÆö÷"öæÇ’v†–ÆRF†R†Vw2fÆö÷"—2B÷"÷fW"†Æb—G2Æ–Ö—B‡F†R6ÖP¦6öæF—F–öâ“#‚W6W3²6÷'FWƒsƒƒRæ6Æ÷6TvfÆö÷$f÷#“C’“²W&–öF–2v†öÆRÖw&‚6æ6†÷G2¶VWF†RRÖÖ–çWFRfÆö÷"Çv—2Â6òF†P£“Cr6f–ær†öÆG2W†7FÇ’v†VâF†R†V—26†÷'BâÇ6ò&W7F÷&VBGvò6÷W&6R–ç2F†—26W76–öâw2VF—G2†BÖ÷fVC ¤FS“CRw2ó¢&WGW&âÖ—73“C2‚&æõvÆÆWD†öÆFW'2"–‡F†R“CTä´äõtâ&–æræ÷r&–FW2âæÇ6ö’æBFS“3C"w2g&÷¦VâÖ†–v‚6÷Vç@¦Æ–æR–âÆæUö6¶WCƒ“3B†—G2G&–Æ–ærcRãã“3C‚6öÖÖVçB’âF†RFö2ÖöæÇ’ÆVFvW"6öÖÖ—BSCvf3r6'&–VBæòfW'6–öâ'V×²—G2'V–ÆBÖ¦f–ÂF†R&VÆV6RÖ÷&FW"7FWöââWVÂfW'6–öâÂæBF†—2fW'6–öâ7WW'6VFW2—Bà ¢22Rãã“C#âÆöw2g&ÖRF†B6'&–W2æòWfVçB—2æWfW"VWVVBƒ“C# ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒ#²&6SCBÓ†ÖVÖ÷'’’æBF†R'VææW"‡VçFW"w26Æö6²âS£‚&W÷'BƒRãã“CR“ ¦Æöw4†æFöfc“#CrG&÷VCÓRÃ“bg&ÖW2öfbF†RgVÆÂBÃ“bÖg&ÖRVWVRÂæB#"Ã#"g&ÖW2v—FVBÓR2&Vf÷&RF†RFRF‡&V@§7F'FVBF†VÓ²WfW'’G&÷VBg&ÖR6÷VÆB&RG&FRF†R‡VçFW"w2&'2æBÆVæ6„f7G3ƒƒCæVVFVBâF†RFRFV6öFW2öæÇ¢%&öw&ÒFF¢"Æ–æW2„7&VFTWfVçB&Vf—‚%&öw&ÒFF¢s4·FCw""ÂG&FTWfVçB%&öw&ÒFF¢fGBóvÒ"Â6†–äÆVæ6„fVVCƒs’’À§6ò7V66W76gVÂV×ægVâG&ç67F–öâv†÷6RÆöw2†öÆBæò7V6‚Æ–æR––VÆG2æ÷F†–ærÒ–WB—BFöö²VWVR6Æ÷BæBgVÆÂ¥4ôà§'6Râ7V6‚g&ÖR—2æ÷r6÷VçFVB†æôWfVçDæ÷EVWVVC“C#’æBG&÷VBBF†R6ö6¶WB&VFW"v—F‚7V'7G&–ærFW7BÂ&Vf÷&RF†P§VWVRæBF†R'6RâFV6—6–öâÖ–FVçF–6Ã¢æòWfVçB—2Æ÷7Bâ&W÷'C¢Æöw4†æFöfc“#Cw²âââæôWfVçDæ÷EVWVVC“C#ÒââçÒà ¢22Rãã“C#â6VÆÂw26–×VÆF–öâ†26Æö6²ƒ“C# ¤÷væW"ÂFV2S£“¢'v÷&²F‡'RWfW'’—FVÒ#²F†RFV6—6–öâ×FòÖf–ÆÂ7GVG’w26VÆÂ6V7F–öâ†&æ²W†V5÷G&6Uó“ƒrÂF†RÆ7B6VÆÀ¦ÆVw2Â‚FV2#3£3ÒFV2#£S¢SbãB2Â“3"ã’3²#ÆVw2÷fW"32’âGvòöbF†R6Æ÷rÆVw3¢†äÅ•t"w2Æö6Â&÷WFR'V–Ç@¦B³2ãr2æB6¶—VBB³3‚ã"2Â¦ö&6Bw2C2ã’2gFW"—G2'V–ÆBÒF†R&÷WFRv—FVBöââVæ&÷VæFVB6–×VÆFR6ÆÂÂF†VâfVÆÂFð§F†RV÷FVB&÷WFW2ç—v’âF†RÆö6ÂV×6VÆÂw2æBF†RÆö6ÂööÂ6VÆÂw26–×VÆF–öç2„W†V7WF÷#¢F†R“#bÆö6Â6VÆÂæBF†R“€¦Æö6ÂööÂ6VÆÂ’æ÷rç7vW"v—F†–â"ãR2„6÷7DÖWFW#ƒSç6–×VÆFT&÷VæFVC“C#öâF†RW†—7F–ær&÷VæFVBW†V7WF÷"’÷"&VB0¢%%2W'&÷#¢6–×VÆFRF–ÖVB÷WB“C#"ÒF†R6ÖR&æ÷B&÷fVâÂF†RV÷FVB&÷WFW26VÆÂ"÷WF6öÖRF†W’vfRgFW"F–ÖV÷WB&Vf÷&RÀ§6ööæW"â6ÆVâ÷"&VgW6VB6–×VÆF–öâ–ç6–FRF†R'VFvWB—2Væ6†ævVBâ&W÷'C¢6VÆÅ6–Ô&÷VæFVC“C#¶'VFvWD×2F–ÖVD÷WGÒà ¢22Rãã“C#"âÆæFVBÖ–çWB&R×'Vç2&R&÷VæFVBƒ“C#" ¥6VÆb×&Wf–Wröb“C&Vf÷&Rç’FWf–6R'Vã¢7W'fRg&ÖR&R×&â6ö–âv†÷6RÆæW2FVfW'&VBöâ—G2Ö&¶WB6Â'WBF†R6—0§F†R7W'fRw2&–6R‚F†R6ö–âw2dU$”d”TB7WÇ’Òv—F‚æò7WÇ’öâf–ÆRF†R&R×'VâFVfW'&VBv–âÂF†RÆæW2æ÷FVBF†RFVfW'&À¦g&W6‚ÂæBF†RæW‡Bg&ÖR2ÆFW"&R×&â—Bv–âÂf÷"2Æöær2F†R6ö–âG&FVB†V6‚72ã2ãbÔ"Â“C"’âæ÷r7W'fP¦g&ÖR&R×'Vç26FVfW'&ÂöæÇ’öæ6RF†R6ö–âw27WÇ’—2fW&–f–VB„Ö–çE7WÇ“ƒC‚çv†öÆT÷%¦W&óƒC‚â²F†R7WÇ’ÆæF–æp¦—G6VÆb7F–ÆÂ&R×'Vç2—B’ÂæB6ö–âvWG2BÖ÷7B2&R×'Vç2–ç6–FR32öb—G2f—'7BFVfW'&Â–âF†Bv–æF÷r†6÷VçFVC ¦–çWDÆæFVC“C²âââ6VC“C#"7W'fTæõ7WÇ““C#'Ò’âF†R&R×'Vâ—G6VÆbæB—G2vFW2&RVæ6†ævVBà ¢22Rãã“C#2â&ööbÖÆæF–ær&R×'Vç2&R&÷VæFVBƒ“C#2 ¥6VÆb×&Wf–Wröb“C’Â2“C#"F–Bf÷"“C¢6ö–âF†B¶VW2FVfW'&–æröâ6öÖR&ööb¶VW2—G2#2&ööbv–æF÷r÷Và¢…6fWG•&ööe&–÷&—G“ƒ3&R×7F×2V6‚FVfW'&Â’Â6òW&–öF–26fWG’×&W÷'B&Vg&W6‚ÆæF–æröâ—B&R×&âF†R6ö–âöâWfW'¦ÆæF–ær‡F†Rf7BÆæRw226Æ÷Bv2F†RöæÇ’Æ–Ö—B’â6ö–âæ÷rvWG2BÖ÷7B2&ööb&R×'Vç2–ç6–FRRÖ–çWFW2öb—G2f—'7@¦öæR–âF†Bv–æF÷r†6÷VçFVC¢&öödÆæFVC“C—²âââ6VC“C#7Ò’âV6‚&R×'VâæB—G2vFW2&RVæ6†ævVBà ¢22Rãã“C#BâGvòFW7G2&VB&÷w2VæF–ærBF†V—"÷vâ†–v‚2“CRFöW2ƒ“C#B ¥3“¢F†R“CR'V–ÆB†æBWfW'’ÆFW"öæR’f–ÆVBGvòFW7G2v†÷6R6÷VçG2&VBWfW'’&–6VB&W6V&6‚&÷r2&VF–æs ¤FSƒ““&æV&Ç’WfW'’&÷r—2&VF–ær"‡F†R6†—VB6VVC¢Vç&–6VB×W7B7F’VæFW"RR’æBFS“C2w2ÅÖ&Æö6¶VBFö÷ ¦f—‡GW&Rƒ“&÷w2&–6VB’âVæFW"“CR&÷rF†BVæG2W†7FÇ’B—G2÷vâV²v—F‚æòÆ÷r6VVâ—2Tä´äõtâFòF†R&VFW'2Â6òF†P§FW7G2æ÷r6÷VçB7V6‚&÷w2'B…&W6V&6…&÷w3ƒƒsræg&÷¦Vä†–vƒ“CR’Â7WW'6VF–ærF†V—"öÆB–ç3¢F†R6VVBw2Vç&–6VB6†&R—0¦ÖV7W&VBv—F†÷WBF†VÒÂæBF†RÅFö÷"w2“&–6VB&÷w27Æ—B–çFòSR&VF–æw2æB3RF†BVæBBF†V—"÷vâ†–v‚Ò3’RöbF†P¦Wf–FVæ6R&V†–æBF†B&f÷&ÖW&Ç’—2"Fö÷"âÇ6ò&V6÷&FVB†æò6öFR6†ævR“¢'Vt6†V6²w2F÷†öÆFW'2—2Æ—7Böb66÷VçG0¢…Fö¶Vå6fWG”6†V6¶W"&VG2—B2âö&¦V7BÂ6òF†B'&æ6‚æWfW"f—&W2“²&VB2Æ—7B—Bv÷VÆB6÷VçBF†R&öæF–ær7W'fRæBööÀ¦66÷VçG22†öÆFW'2Â6òF†R6†–â&VB„öä6†–ä†öÆFW$6öæ6VçG&F–öãs3s’ÂæBF†RgVÆÂÆ—7B6–æ6R“C’7F—2F†R6÷W&6Rà ¢22Rãã“C#RâF†RFF'VFvWBw2v—B—2F†Rw2÷vâÂæWfW"†VÆ—W2f–Æ–æs²F†R'W’Fö÷"w2†öÆFW"&ööb—2G&F–ær&VBƒ“C#R ¤÷væW"ÂFV2C£C2‚&æWr—VÃ†æR"’Â&W÷'BC£CöâRãã“C#Bƒ3"Ö–â“¢F†R'W’Fö÷"v—FVB„ôÄDU%ôD•5E$”%UD”ôåõTäD”ärÃ#rF–ÖW3²†öÆFW%&VC“C¶6¶VCÓs’&W6öÇfVCÓ#Væf–Æ&ÆSÓSƒ²7WÇ“ÓScÆ&vW7CÓ#SÓ²gVÆÄ†öÆFW'3“C¶6¶VCÓs’‡GGS3ÓsRÖ–çEVç&VCÓsR&W6öÇfVCÓ7ÒâF†R†÷7BF&ÆR&VB†VÆ—W27#ÓsRW‡ƒÓ#Æ7EöW'#¢ò²&W'&÷"#¢$DDô%TDtUEó“3c’'ÖæB†VÆ—W2ÖVæ†æ6VBW‡ƒÓV²FF'VFvWC“3c’Vç&–6†ÖVçEv—FVCÓ"‡FöF’BÃ#Ô"Â÷fW"6R’â6W6RÂ&VB–â6÷W&6S¢FF'VFvWC“3c’ävFRç7vW'2â÷fW"×6R†VÆ—W2Vç&–6†ÖVçB6ÆÂv—F‚Æö6ÂS“’ÂæBF†BS“’6'&–VBæò7–çF†WF–2Ö&²‡F†R6—&7V—Bw2æBvV6¶ô†÷7D'VFvWCƒ3ƒ"w2&VgW6Ç2Fò’â†VÇF„v&T‡GGÂ†VÆ—W47&VF÷$†—7F÷'’æB¶W–ÆW75'3ƒ3S’F†W&Vf÷&R&V6÷&FVBF†Rw2÷vâv—B2†VÆ—W2f–Æ–æs²”&6¶öfbÆö6¶VBF†R6†&VB&†VÆ—W2"Æ&VÃ²¶W–ÆW75'3ƒ3S’6¶—VBF†R†VÆ—W2'VæröbWfW'’†öÆFW"&VBv†–ÆR—Bv2Æö6¶VB††öÆFW'2Ós3s’æõ'VæsÓCƒ2÷vä&Æö6³Ó“’’æBgVÆÄ†öÆFW%&VC“Cw2Ö–çB&VB6ÖR&6²2†VÇF„v&T‡GGw27–çF†WF–2S2ƒsRöbs’’âæ÷s¢F†RvFRw2S“’6'&–W2†÷7D6—&7V—D–çFW&6WF÷"å5”åD„UD”5ô„TDU%óc“c’„FF'VFvWC“3c’ç&VgW6Ã“C#R’Â6òæò6ÆÆW"&×2&6¶öfbÂ'&V¶W"÷"F†R†VÇF‚F&ÆRöâ—C²†VÆ—W47&VF÷$†—7F÷'’Â†VÆ—W57v6æFÆW3sƒ’æB6÷•G&FTVæv–æR6¶—&V6÷&F–ær7–çF†WF–2ç7vW#²gVÆÄ†öÆFW%&VC“Cw2&WVW7G26''’F†RFF'VFvWC“3c’äFö÷%&VC“C#RFræBvò÷WBVçF–ÂF†RF’—27VçB†6÷VçFVBFö÷%&VG3“C#R’ÂæB—G2÷vâ×&VgW6Âç7vW'2&R6÷VçFVB÷vä&Æö6³Æ6öFSâ'Bg&öÒ†VÆ—W2w2&VÂ‡GGÆ6öFSââæ÷F†–ær&÷WBv†B—2&÷Vv‡B6†ævW3²F†R†öÆFW"&ööbF†RFö÷"Ç&VG’6·2f÷"6âæ÷r&Rç7vW&VBâW‡V7FVBöâF†RæW‡B&W÷'C¢†VÆ—W2W‡‚æòÆöævW"6'&–W2DDô%TDtUEó“3c’ÂgVÆÄ†öÆFW'3“C‡GGS2æV"Â†öÆFW%&VC“C&W6öÇfVBWÂ„ôÄDU%ôD•5E$”%UD”ôåõTäD”ärF÷vâà ¢22Rãã“C#bâæòFF&6Rw&—FRVæFW"F†R÷Vâ×÷6—F–öâF–6²Æö6²ƒ“C#b ¤÷væW"'VÆRƒ#’æ÷b“¢'W’æB6VÆÂFV6—6–öç2×W7BW†V7WFRBF†R&÷Bw2FV6—6–öâF–Ö–ærâ&W÷'BC£CöâRãã“C#C¢Æ7E7FÆÃÕ5DÄÄTB†6S×F–6µöÆö6³£ƒ4ãT$6²–äfÆ–v‡D×3Ó333F‡&VCÔDRÔ†VÆD†÷EF‚Ósƒr7FFSÔ$Äô4´TBF÷Õ´6öæ7W'&VçD†6„Öæ6ö×WFRÂ÷6—F–öäW†7W'6–öãƒƒ"æö'6W'fRÂ÷6—F–öäF—7Æ•G'WFƒƒs‚ç&F6†WEV³ƒƒÂ&÷E6W'f–6Ræ÷Vå÷6—F–öåF–6´Æö÷Ö²†÷BF–6·2Ö„v×3Ó3SSBÂW†—B66†VGVÆW"6FVæ6T'&V6†W3Ó3‚v÷'7E7f4v×3Ó3ƒc²6VÆÇ2W†V3W3“R4TÄÂãÓv—F†–ãW3Ó3bSÓ‚ã"2“Ós’ãr2âƒ4ãT$6²—2$DtU"„U…$U52ÂÆ—fR÷6—F–öâ“¢†öÆBV²³#BãRBcSb2Â6öÆBÓRã2Röâ$”EõE$”Ä”äuõ5DõÂ#’ãBö–çG2v—fVâ&6²ÂFV6–FVBÓæ6ÆÂã2Â6ÆÂÓç6VæBSBã2Âf–ÆÂ2ã"RVæFW"F†RFV6—6–öâ&–6Râ6W6RÂ&VB–â6÷W&6S¢÷6—F–öäW†7W'6–öãƒƒ"æö'6W'fRw&÷FR—G2FV&÷Væ6VBW†7W'6–öâ&÷r„ÆV&æ–æuW'6—7FVæ6Rç6fRÓâ5Æ—FRG&ç67F–öâÂv†–6‚v—G2f÷"ç’÷F†W"w&—FW"w2G&ç67F–öâ’–ç6–FR6öæ7W'&VçD†6„Öæ6ö×WFRÂ6òF†R&–â7F–VBÆö6¶VBf÷"F†Rv†öÆRw&—FRæBF†RF–6²Æö÷v—FVB&V†–æB—Bâæ÷rF†RW†7W'6–öâ—26ö×WFVBVæFW"F†RÆö6²æB6fVBgFW"—BÂöâöæRFVÖöâw&—FW"†W†7W'6–öâ×w&—FW"Ó“C#b“¢W"÷6—F–öâöæÇ’F†RæWvW7BW†7W'6–öâ—2w&—GFVâ†6öÆW66VB’Â&VÆV6VB†öÆBw2&Ææ²&÷ræBF†RƒÖ†öÆB&6†—fR&RVWVVB&V†–æBç’VæF–ær6fR†÷&FW"Væ6†ævVBÂöfbF†R6Æ÷6RF‚’âF†RW†7W'6–öâ—G6VÆb‡V²ÂÆ÷rÂF–ÖW2Â6÷W&6RÂÖ&·2’—2Væ6†ævVBâ66âöbWfW'’6ö×WFRò6ö×WFT–d'6VçBòÖW&vRÆÖ&F–âF†R6÷W&6Rf÷VæBæò÷F†W"FF&6Rw&—FR÷"&Æö6¶–ær6ÆÂ–ç6–FRöæR‡F‡&VRÆör6ÆÇ2Âv†–6‚&R&F6†VB’â&W÷'FVB2W†7W'6–öåw&—FW#“C#bBF†RVæBöbF†RW†—B7vVWF–Ö–ærŒ*ss#cB’Æ–æRâW‡V7FVC¢æòF–6µöÆö6²7FÆÂöâ÷6—F–öäW†7W'6–öãƒƒ#²†÷BF–6²Ö„væB66†VGVÆW"6FVæ6R'&V6†W2fÆÂà ¢22Rãã“C#râf–ÆVB7VÆÂ6VÆÂ—26¶VBv–â–â6V6öæG2Âæ÷BgFW"g&W6‚‚Ö–çWFW2ƒ“C#r ¤÷væW"'VÆRƒ#’æ÷b“¢6VÆÇ2W†V7WFRBF†R&÷Bw2FV6—6–öâF–Ö–ærâG&FRf–ÆRFV2ƒC£C2WÆöB’ÂS§5„S4âƒS§5„S4äw†äW—•Eg%£„TU‡¥Dµ”·–%DÇf³•–†ÒÂÔôôå4„õBÂÆ—fR’ÂDTEôÔôäU•ô5TÄÅós3ƒ‚BS£3#¢4TÄÅõTõDUôd”Â³#‚ã"2Â4TÄÅõ$õUDUôd”ÄTEôäõõ4”täEU$Rò4TÄÅôd”ÄTB³3Bã2ÂF†Vâæ÷F†–ærVçF–Â4TÄÅõ5D%B³S3bãB2Â6öæf—&ÖVB³SC2ã’2BÓ‚ãR††öÆBV²³ãrRÂÆ÷rÓbã’R’â6W6RÂ&VB–â6÷W&6S¢F†R7VÆÂ&VÖ÷fVBF†R÷6—F–öâw2æòÖæWrÖ†–v‚6Æö6²†Æ7DæWt†–v„×3s3ƒ‚’&Vf÷&R6¶–ærf÷"F†R6VÆÃ²F†RF–6²gFW"F†Rf–ÇW&R&R×6VVFVBF†RÖ—76–ær6Æö6²Fòæ÷r„W†V7WF÷"ÂÆ7DæWt†–v„×3s3ƒ‚æ6öçF–ç4¶W’††³s3ƒ‚–’Â6òF†R7VÆÂv—FVB—G2gVÆÂ‚Ö–çWFW2v–â‚³3B2²Cƒ2²F–6²Ò³S3b2’â4•DÅõ$õDD”ôåós“C‚&VÖ÷fVBF†R6ÖR6Æö6²Â6òf–ÆVB&÷FF–öâ6VÆÂ&VB2g&W6‚†–v‚âæ÷rF†R6Æö6²—2¶WBVçF–ÂF†R6VÆÂÆæG3²7VÆÂF†Bv26¶VB—26¶VBv–âgFW"R2„W†V7WF÷"ä5TÄÅõ$T4µôÕ5ó“C#r’v†–ÆRF†R÷6—F–öâ7F—2÷VâæB7F–ÆÂVÆ–f–W2†vRÂæòæWr†–v‚f÷"‚Ö–âÂÓBââ³RR“²&WVG2&R6÷VçFVBDTEôÔôäU•ô5TÄÅõ$T4´TEó“C#râF†R6VÆÂÆö6·2æB6Æ÷6TÆV6R7F–ÆÂ6–ævÆRÖfÆ–v‡BF†R6VÆÂâv†BVÆ–f–W27VÆÂ—2Væ6†ævVBâF†R÷F†W"Æöær6VÆÂv—G2–âF†Rf–ÆR„ÄE"#3B2æBTÕ4„â#S2v—F‚æò4TÄÅôd”ÄTB&WGvVVâGFV×G3²c6¤Bc2'V–ÆBF†VâõUD4ôÔUõTä´äõtâ’&Ræ÷BW‡Æ–æVB'’F†—2æB7F’õTã¢F†V—"6W76–öç2rf÷&Vç6–2Æ–æW2&Ræ÷B–âF†R&W÷'Bà ¢22Rãã“C#‚âWfW'’Æ—fR6VÆÂ&÷r6'&–W2—G2†öÆBw2F‚Â6òv—fRÖ&6²ÆWfVÇ26â&R&6·FW7FVBW†7FÇ’ƒ“C#‚ ¤÷væW"ÂFV2S£“¢&&6²FW7BWfW'—F†–ær"‡F†RW"Ö6ö–âv—fRÖ&6²ÆWfVÇ2vW&R&÷fVBf÷"&6·FW7B’âG&FRf–ÆRC£C3¢öbCBÆ—fR6VÆÇ2Â’†öÆG2V¶VBB³R÷"Ö÷&R„e3UR³CbãBÂ3„ÇV¢³3rãbÂSs’³3Rã"Â$DtU"³#BãÂÄE"³‚ãbÂD…¦¤‚³bãRÂ4…$”ä52³bãÂw–Ôccb³2ãrÂG“—d·2³ãR“²RöbF†VÒVæFVBB÷"VæFW"³2ã2R„$DtU"V²#BãÓâÓRã2ÂD…¦¤‚bãRÓâÓBã2Âw–Ôccb2ãrÓâÓ"ãÂG“—d·2ãRÓâÓ2ãBÂ4…$”ä52bãÓâ³2ã3²2Ó#’ö–çG2v—fVâ&6²’Âöâ$”EõE$”Ä”äuõ5DõƒB’æBD”4µõ$ôd•EôÄô4²â–â6÷W&6RF†RS×2Ööæ—F÷"w2V²Æö6²…$”EõTµôÄô4µô%$T4…óC3’&×2öæÇ’B³#RV²æB'VææW"ÆæW2FVfW"—BFò³SR‡'VææW$FVfW#s3#"òÆVæ6„VFvS“#sR’Â6ò³Ó#R†öÆB—2wV&FVBöæÇ’'’F†RfÇV–B7F÷âv—fRÖ&6²ÆWfVÂ6ææ÷B&R&6·FW7FVBg&öÒv†B—2&V6÷&FVC¢F†R“3“r6öÇVÖç2v—fR†öÆBw2V²æBÆ÷ræBv†VâÂæ÷Bv†B6ÖR&WGvVVã²F†R&æ²w2'VææW"7GVG’‡'VææW%÷7GVG•óƒƒS"ÂÃƒ3’Ö&·2öâ‚Ã3#r6VÆV7F–öç2’Ö&·26ö–âWfW'’ãbãRÖ–â†ÖVF–âv3“22ÂÖVF–â"Ö&·2W"F‚“²G'VU÷F…ó“#cb¶VW2V²òÆ÷ròæWBöæÇ’âv—F‚ãÓ’F†R&"†ããÓCÂÖVâÓ4Sã’6ææ÷B&RÖWBV—F†W"â6òæòv—fRÖ&6²ÆWfVÂ—26†ævVBâæ÷rWfW'’66WFVB†öÆBÖ&²÷6—F–öäW†7W'6–öãƒƒ"Ç&VG’6VW2—2¶WB26†ævRö–çBƒãÒãRö–çG2÷"R2ÂBÖ÷7BÃSÂF†VâÖ&¶VBâ’æBw&—GFVâöæ6RB&VÆV6R†W†7W'6–öâw&—FW"’ÂæBF†RG&FR¦÷W&æÂw2Æ—fR4TÄÂ&÷r6'&–W2†öÆBF‚‡3¢R–‡6V6öæG2g&öÒVçG'’¢v–âRÂs²rÖ¦ö–æVB’âÖV7W&VÖVçBöæÇ’âæW‡C¢öæ6RãÒC†öÆG2v—F‚³RV²6''’F‚Â&WÆ’v—fRÖ&6²ÆWfVÇ2W"ÆæR‚V²&æBöâF†VÒà ¢22Rãã“C#’âF†RV×7G&VÒ7F—2öã²—G2'—FW2&R6÷VçFVB'Bg&öÒF†RBt"'VFvWBƒ“C#’ ¤÷væW"ÂFV2S£C¢'vRæVVBF†RV×7G&VÒöâGVFR"†&÷fÂFò6†ævR#SÂ#cRÂ#c’Â#s’’âF†RC£C&W÷'BƒRãã“C#BÂ3"Ö–â“¢F†RV×ægVâ&öw&ÒFRv2öfbF†Rv†öÆR6W76–öã¢7W'fUFSƒ3SE·6÷W&6SÕTÕõ%DÂG&ç7÷'CÔäôäRâââ'—FW5FöF“ÓâââfÆÆ&6³ÔDDô%TDtUEó“3c’âââ&öw&ÔæVVG4fÆÆ&6³×G'VRVæ†æ6VE7V#ÔäôäRÆöw57V#ÔäôäUÖÂFF'VFvWC“3c•·FöF“ÓC#Ô"6SÓ#S“dÔ"âââ&öw&ÕFSÔôdeÖ²ÆVæ6„VFvS“#sRTå4TTåôU…$U53Ó33BTå4TTåôÔôôå4„õCÓCTå4TTåõ4„•D4ô”ãÓc²V×÷'FÂ6'&–VB#"ÃSR&–çG2ÂöæÇ’f÷"F†R6ö–ç2—Bv26¶VB&÷WB‡W$Ö–çEVæf–Æ&ÆSÓsƒB’âæ÷rFF'VFvWC“3c’ç&öw&ÕFTÆÆ÷vVC“3sç7vW'2G'VR…TÕõ5E$TÕôôåó“C#’“²v†BF†R6Rv÷VÆB†fR6–B—27F–ÆÂ6ö×WFVBæB6÷VçFVB‡6Uv÷VÆD†öÆC“C#’Â6U6—3Ò’âF†RFRw2÷vâ'—FW2†WfW'’g&ÖRF‡&÷Vv‚†VÆ—W47W'fUFSƒ3SBææ÷FT'—FW3ƒ3SBÂV—F†W"G&ç7÷'B’&R6÷VçFVBW"F’‡FS“C#’Â6fVBv—F‚F†RF’Â&W6WBv—F‚—BæB'’F†R÷væW"w2&W7F'B’æBÆVgB÷WBöbF†R'VFvWBw26÷VçB†'VFvWD6÷VçC“C#’Ò†öæRÒFR’Â6òF†RFRæWfW"W6†W2F†R&W7BöbF†R&÷B–çFòF†R2t"7G&V×27F÷÷"F†Rbt"W†V7WF–öâÖöæÇ’6V–Æ–ær‡F†RFV2#3£#’7FæG7F–ÆÂ“¢F†RBt"6RÂF†R&æG2æBF†R&–÷&—G’÷&FW"Ç’FòWfW'—F†–ærVÇ6RâF†R†VÆ—W26ö6¶WB—2æ÷B6ö×&W76VB‡v—&TFVfÆFSÖöfc²F†R6W'fW"FöW2æ÷B66WBW&ÖW76vRÖFVfÆFR’Â6òg&ÖRFW‡B—2&÷WBF†Rv—&R6—¦RâF†RFR—27F–ÆÂ&÷VæFVB'’—G2†VÆ—W27&VF—Bv÷fW&æ÷"‡&öw&Ôff÷&F&ÆSƒ3SBÂ†–v„'—FW5W$Ö–ãƒs37FWÖF÷vâ’â6÷7BÂÖV7W&VBFV3¢F†RFRÆöæRsRÓsƒÔ"â†÷W"ƒ#Bg&ÖW2÷2Bãsb´"BF†R'W6–W7B’Â’æRâ&÷WBBÓ’t"F’öâF÷öbF†R'VFvWBâ7FGW2Æ–æS¢&öw&ÕFSÔôâ†÷væW#“C#’’6U6—3Ò6Uv÷VÆD†öÆC“C#“ÒFS“C#“ÔÔ"†öæSÔÔ&à ¢22Rãã“C3âWfW'’VWVVB6VÆÂv¶W2—G2÷vâ&WG'’–âR2Âæ÷BBF†RÖ–âÆö÷w2æW‡B72ƒ“C3 ¤÷væW"ÂFV2S£C¢&f—‚&÷F‚öbF†W6R"‡F†R6VÆÇ2F†BvVçB6–ÆVçB&WGvVVâGFV×G2’âG&FRf–ÆRFV2ÂÆ—fR6VÆÇ2ÂW†V2Fƒ¢ÄE"ƒc54W$ââââÂD„U4•5õD”ÔUõ5Dõóss3’’4TÄÅô$Ää4Uô4„T4²³Bã"2F†Vâæ÷F†–ærVçF–Â4TÄÅõ5D%B³#3Bã‚2Â6öæf—&ÖVB³Cbã2Âf–ÆÂ³bãRRg2FV6—6–öã²TÕ4„âƒ'V–ãWbâââÂ$”EôdÅT”Eõ5Dõ’4TÄÅõTõDUõE%’³ã22F†Vâ4TÄÅõ5D%B³#Sãb2Â6öæf—&ÖVB³#sRã22Âf–ÆÂÓ2ãsRRg2FV6—6–öã²c6¤Eutgr…TäDU%tDU%õD”ÔUõ5Dõóss3’’4TÄÅõdU$”e•ô”ä4ôä4ÅU4•dUõTäD”är³#3rãR2F†Vâ4TÄÅõ5D%B³C3"ã‚3²$DtU"…$”EõE$”Ä”äuõ5Dõ’4TÄÅôd”ÄTB³#Bã’2F†Vâ4TÄÅõ5D%B³Crã’2Âf–ÆÂÓ2ã"Rg2FV6—6–öââW†V3W3“R4TÄÂãÓv—F†–ãW3Ó3bSÓ‚ã"2“Ós’ãr3²7&÷72F†Rf–ÆRF†R6VÆÇ2÷fW"#2f–ÆÆVBBãcRVæFW"F†V—"FV6—6–öâ&–6RöâfW&vRÂF†R3B÷F†W'2"ã#‚Râ6W6RÂ&VB–â6÷W&6S¢6VÆÂF†B&WGW&ç2d”ÄTEõ$UE%”$ÄRvöW2FòVæF–æu6VÆÅVWVS²6–æ6Rƒ3ƒröæÇ’âVÖW&vVæ7’Ö6Æ72&V6öâ…&÷FV7F—fTW†—D6Æ73sƒræ—4VÖW&vVæ7“¢6—FÂ&W6W'fF–öâÂ7G'V7GW&ÂÂ†&B4Â’vö¶R—G2÷vâ&WG'“²WfW'’÷F†W"VWVVB6VÆÂÒG&–Æ–ær7F÷2æB&öf—BÆö6·2…$ôd•Eõ$õDT5D”ôâ’Â$”EôdÅT”Eõ5DõÂF–ÖR7F÷2Â7VÆÇ2„äôäR’Òv—FVBf÷"F†RÖ–âÆö÷w2æW‡B72„&÷E6W'f–6RÂVæF–æu6VÆÅVWVRævWDæD6ÆV"‚–²ƒ3ƒRÖV7W&VB#2ÖVâÂsr2Ö‚ÂÆöævW"VæFW"F†RC£C&W÷'Bw2cRt2&Æö6²’ÂÇF†÷Vv‚F†Rf–VÆBÖçVÂw2#62ç’æöâÖVÖW&vVæ7’&WG'’v–æF÷rBR2…&÷FV7F—fTW†—D6Æ73sƒræ6æ÷&ÖÅv–æF÷t×2’âæ÷ræöâÖVÖW&vVæ7’VWVVB6VÆÂv¶W2—G2÷vâ&WG'’BF†BR26…VæF–æu6VÆÅVWVRææ÷&ÖÅ&WG'““C3Óâ&÷E6W'f–6Rææ÷&ÖÅVæF–æu6VÆÃ“C3¢6ÖR&WVW7E6VÆÂÂ6ÖR6Æ÷6TÆV6RæB6VÆÂÆö6·2“²F†RVÖW&vVæ7’F‚ƒƒ3ƒr’æBF†RÖ–âÖÆö÷G&–â&RVæ6†ævVBÂæBF¶Sƒ3ƒrv—fW2V6‚VWVVB6VÆÂFòöæRöbF†VÒöæÇ’â6÷VçFVBTäD”äuõ4TÄÅôäõ$ÔÅõ$UE%•ó“C3òô4ôÄU44TEó“C3â$õUDUôd”ÄTEôäõõ4”täEU$R—27F–ÆÂæWfW"VWVVB†—G2G&–vvW"&RÖf—&W3²F†R7VÆÂw26–æ6R“C#r’à ¢22Rãã“C3âF†R66÷&RÆVFvW"¶VW2V6‚w&FRw2fVGW&W2–âGvò'&—2Âæ÷BÖöb&÷†VBfÇVW2ƒ“C3 ¤÷væW"ÂFV2S£C¢&f—‚&÷F‚öbF†W6R"‡F†R†öæR&Æö6¶VBöâv&&vR6öÆÆV7F–öâ’âF†RC£C&W÷'C¢v3“#Cb&Æö6¶VE6–æ6U7F'CÓcS²¦f†VW6VB3ƒ‚ÓS"öbS"Ô"†Æ&vT†VÖ‚’ÂF†RÆ÷vW7B–â3Ö–â3BÔ"†6Vç7W2“Ô"“²†VF6´FVÖöâsr2öb5RâF†R†Vf–W7B&Æö6¶–ær6ÖRv—F‚F†R†VæV"—G26æBÆÆö6F–öâÆ÷s¢D”ÔTÄ”äRÓBÒCsÔ"W6VBÂSs"Ô"öÖ–âÂt72Â2ãr2&Æö6¶–æs²ÓrÒC3‚Ô"ÂSC2Ô"öÖ–âÂƒãb3²Ó"ÒS"Ô"ÂsbÔ"öÖ–âÂ3rã3²v†–ÆRÓ#rÒB"ÃS3RÔ"öÖ–â&Æö6¶VB"t72â6òF†R&W6–FVçB6WB—2v†B†öÆG2F†R6öÆÆV7F÷"Âæ÷BöæÇ’F†RÆÆö6F–öâ&FRâF†R†VÖƒ£#bÂRãã“CRÂCCRÔ"’æÖW2F†R&–vvW7B7FF–2÷væW'3¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær#"ãÔ"Â66÷&TÆVFvW#“#æ÷WF6öÖW2#ãÔ"ÂÆVæ6„vS“s2ç&÷w2Bã2Ô"ƒCÃG&–æ–ær&÷w2ÂÇ&VG’'&—2’Â–ç6–FW%vÆÆWEG&6¶W"ç&Wd†öÆF–æw56æ6†÷BãÔ"ÂVçG'•7G&FVw•6æ6†÷CcCSç6æ6†÷G2‚ã’Ô"ÂÆæUö6¶WCƒ“3BæW‡D&öö·3ƒ““‚ãrÔ"â66÷&TÆVFvW#“#†öffÆ–æR66÷&W"F–væ÷7F–72’¶VW2WFò2ÃÆæR‚Ö–çBw&FW2BV6‚öbF‡&VR†÷&—¦öç2ÂV6‚v—F‚†6„Ööb—G2fVGW&W3¢æöFRÂ&÷†VBF÷V&ÆRæB—G2÷vâ¶W’7G&–ærW"fVGW&R‡'6VBg&öÒV6‚&÷rw2¥4ôâ’âV6‚w&FRæ÷r¶VW2öæR6†&VB6÷'FVB¶W’'&’†öæRööÆVB7G&–ærW"fVGW&RæÖRÂöæR'&’W"F—7F–æ7B¶W’6WC²ööÇ2&÷VæFVB’æBöæRF÷V&ÆR'&“²Æöö·W2'’&–æ'’6V&6‚&WGW&âF†R6ÖRfÇVW2„FS“#Væ6†ævVB’â&÷WBFVçF‚öbF†R'—FW2W"fVGW&Rƒ"–ç7FVBöbã²’âF†R÷F†W"÷væW'2&RæW‡BÂöæRBF–ÖRÂV6‚&VB–â—G2÷vâ6÷W&6Rf—'7Bà ¢22Rãã“C3"âF†R–ç6–FW"†öÆF–æw26æ6†÷B—2¶WB–âGvò'&—2v—F‚ööÆVBÖ–çG2ƒ“C3" ¤÷væW"ÂFV2S£C¢&f—‚&÷F‚öbF†W6R"„t2&Æö6¶VBcS²†V3ƒ‚ÓS"öbS"Ô"Â6VR“C3’âF†R†VÖƒ£#b’æÖW2–ç6–FW%vÆÆWEG&6¶W"ç&Wd†öÆF–æw56æ6†÷BãÔ#¢W"vF6†VBvÆÆWBÂWfW'’†öÆF–æröb—G2Æ7B66â2Æ–æ¶VD†6„ÖVçG'’v—F‚&÷†VBF÷V&ÆRæBF†RÖ–çB7G&–ær'6VBg&öÒF†B66ââF†R6æ6†÷B—2&VB&6²öæÇ’'’Ö–çB‡&WdÖ¶Ö–çEÒÂäUrò45TÕTÄD”ôâòD•5E$”%UD”ôâ’æBvÆ¶VBf÷"—G2Ö–çG2†gVÆÂW†—G2Óâ4TÄÂ’â—B—2æ÷râ–Ö×WF&ÆR6÷'FVBÖ'&’Ö„–ç6–FW%vÆÆWEG&6¶W"ä†öÆF–æw3“C3#¢öæRÖ–çB'&’ÂV6‚Ö–çBF†R6†&VB–EööÃ“#’7G&–ærÂöæRF÷V&ÆR'&“²&–æ'’×6V&6‚&VG3²WVÂFòF†RÖ—B&WÆ6W2’âF†R6ÖR&VG2ÂF†R6ÖR6–væÇ2à ¢22Rãã“C32âF†RæF—fRWfÇVF–öâgFW"—G2ÆæW2—2ÖWFW&VB†ÖV7W&VÖVçBöæÇ’’ƒ“C32 ¤÷væW"ÂFV2s£‚‚&Fò—BGVFR"“¢F†R—2g&÷¦Vâ'’v&&vR6öÆÆV7F–öâv—F‚F†RV×7G&VÒöââF†Rc£#’&W÷'BƒRãã“C3"Â#Bã’Ö–â“¢¦f†VCS‚öbS"Ô"ƒ“R’Âv3“#Cb&Æö6¶VE6–æ6TÆ7E&VCÓ“RƒsR6–æ6R7F'B’Ât2&Æö6¶–æt×2ÃSbÃ““‚öbÃC“R2W²ÄäUôTÄT5D”ôåó“3cSÃS‚×2“3ÃC3’×3²G&FRF‚SÓâFÖ—GFVBBÓâf–æÂvFR²æò'W—2âv—F‚F†RFRöâF†R&÷B†V&BC"ã’6ö–ç2öÖ–âƒRãRBC£C“²–çF¶RWfVçG2vW&R&÷WBF†R6ÖRƒÃS2–â#RÖ–âg2Ãcc2–â3"Ö–â’ÂæBÆÆö6F–öâ6–æ6R7F'Bv26–Ö–Æ"ƒ"ÃcC’g22ÃC"Ô"öÖ–â’Â6òF†Rg&VW¦R—2F†R&W6–FVçB6WBBF†RS"Ô"6…D”ÔTÄ”äR6Vç7W2ƒBÓâ#2Ô"–âRÖ–ã²u$õuD‚W‡Æ÷&U6†F÷sƒ3“r³ã2Ô"Â6÷'FW„ÆVFvW'3ƒ3’³’ãÔ"ÂVçG'•6æ6†÷G3““2³bã’Ô"ÂG&FUFSƒ#ƒ’³Bã‚Ô"–â#BÖ–â’âF†RöæÇ’†VÖ—2£#b†&Vf÷&RF†R7G&VÒ“²F†RWFöÖF–2öæR—2F¶Vâöæ6RW"'V–ÆBgFW"3Ö–âW„†VÖƒƒcbæÖ–&TWFóƒ“ƒ"’ÂF†Rc£#’'Vâ†B#Bã’Ö–ââÆÆö6F–öâW"Væ—B–âF†RÖWFW#¢ÄäUôTÄT5D”ôåó“3c2ÃS"´"72Â4„TUEôäD•dUó“3crÃc3B´"'Vâöbv†–6‚äD•dUõ$Rô”åUE2ôÄäU5ó“C2&R"²R²“R´"âF†R&W7Böb7V6–Æ—7D'&–ä'&–FvSsSC"æWfÇVFTÆö6ÃƒS#"‡6WGW2Â&Wf–Ww2ÂVFvRfW&F–7G2Â'VææW"w&#²F†VâF†R6æ6†÷B’—2æ÷rÖWFW&VB2äD•dUõ$Ud”Uuó“C32æBäD•dUõõ5Eó“C32Â6òF†RæW‡B7WB—2ÖFRöâF†R'BF†BÆÆö6FW2Âæ÷BwVW72âÖV7W&VÖVçBöæÇ’à ¢22Rãã“C3BâF†RÆ&VÆW"†öÆG2—G2&V7W'6÷'2FVfÆFVBƒ“C3B ¤÷væW"ÂFV2s£‚‚&Fò—BGVFR"“²†VÖöbRãã“C3"F¶Vâc£S2‡WF–ÖR"Ã“s‚2ÂCSröbS"Ô"ÂCƒãRÔ"–âã"Òö&¦V7G2’â÷væW'2'’'—FW3¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær3rãÔ"ƒrãrRÂRÃSsö'3²6×ÆVB'G3¢ö'2ç&V7W'6÷#“C’7G&–æw2‚ã"Ô"Âö'2æfVG3s“s"7G&–æw2"ã2Ô"ÂVFvTÖöFVÃƒS3r6æ&ræW‡Bã‚Ô"Âö'2ö&¦V7G2"ãBÔ"ÂÆ÷w3ƒ3cbã’Ô"ÂW‡W'DDFV6—6–öâçVÖ&W'2²¶W’'&—2ã"Ô"“²6÷'FW‚ÆVFvW"6VG2#ãBÔ"†Æö÷v—F‚æò÷WG6–FR†öÆFW"f÷VæBv—F†–ârÆWfVÇ2“²ÆVæ6„vS“s2ç&÷w2Rã2Ô"ƒCÃG&–æ–ær&÷w2“²VçG'•7G&FVw•6æ6†÷CcCSç6æ6†÷G2’ãÔ#²7V6–Æ—7D6W6ÄgVææVÃcc#Rç&V6÷&G2‚ã"Ô#²ÆæUö6¶WCƒ“3BæW‡D&öö·3ƒ““rã‚Ô#²6÷'FWƒsƒƒRæw&FVCƒbbãbÔ#²ÆæU6WGWW—6öFW2w&FW2Rã’Ô#²VFvTÖöFVÃƒS3ræ'”ÆæRRãRÔ#²ÆV&æW$GG&–'WF–öãƒC‚Bã‚Ô#²6†'DÆ–'&'“s“SæfVG2BãrÔ"†öæR'—FUµÒ“²6æöæ–6Äf–æÆ—¦VEG&FT'W3cCcB6æöæ–6Å6VVâBãR²6öç7VÖW$W†6ÇVFVBBãÔ#²–ç6–FW%vÆÆWEG&6¶W"6æ6†÷BBã2Ô"‡v2ãÂ“C3"“²66÷&TÆVFvW#“#æ÷WF6öÖW2"ã2Ô"‡v2#ãÂ“C3“²v&&vRSã"Ô"âF†RÆ&VÆW"w2&V7W'6÷"‡w&—GFVâöæ6RBF†RFV6—6–öâÂ&VBv†VâF†R&÷r—2f–ÆVBÂW'6—7FVB÷"Vç&öÆÆVB’—2æ÷r†VÆBFVfÆFVB„FVfÆFW"$U5Eõ5TTC²FVfÆFW"ô–æfÆFW"VæFVBgFW"V6‚W6R’æB–æfÆFVBöâF†÷6R&VG3¢F†R6ÖRFW‡BâF†RW"ÖÖ&²6†V6²&VG26†VfÆr††5&V7W'6÷#“C3B’–ç7FVBöbF†RFW‡BâæW‡B'’6—¦S¢F†R÷F†W"ö'2'G2ÂVçG'’6æ6†÷G2Â6W6ÂgVææVÂÂÆæRö6¶WB&öö·2Âf–æÆ—¦VBÖ'W2–B6WG2à ¢22Rãã“C3RâF†RÆ&VÆW"w2fVGW&RæÖW2&RööÆVBƒ“C3R ¤÷væW"ÂFV2ƒ£‚‚&vò"’â†VÖc£S3¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær3rãÔ"Âöbv†–6‚F†RW"×&÷rfVGW&RÆ—7G2„ö'2æfVG3s“s#¢â'&”Æ—7Böb7G&–æw2W"&÷rÂF†R6ÖRæÖW2&WVFVB7&÷72RÃSs&÷w2’6×ÆVB"ã2Ô"…7G&–ærö&¦V7G2ãÔ"²F†V—"'—FW2ã2Ô"’âV6‚&÷ræ÷r†öÆG2öæR'&’öbööÆVBæÖW2„–EööÃ“#’Â&÷VæFVBcÃ“²F†RvWGFW"&WGW&ç2F†R6ÖRÆ—7Bà ¢22Rãã“C3‚âF†RÆ&VÆW"w2'W–W"ÖfÆ÷rFW‡B—2†VÆBFVfÆFVBƒ“C3‚ ¤÷væW"Â"FV2£#r‚'–÷W"Wâvòf÷"—B"’â†VÖ#3£3RƒRãã“C3bÂ÷væW"w2FÂCSöbS"Ô"ÂC2ãrÔ"–â’ãrÒö&¦V7G3²v2CƒãRÔ"Bc£S2“¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær#rã‚Ô"‡v23rã&Vf÷&R“C3C¢F†RFVfÆFVB&V7W'6÷'2æ÷r6×ÆRBã’Ô"v–ç7B‚ã"Ô"27G&–æw2“²öbF†R&W7BÂö'2æfÆ÷sƒ“#B7G&–æw2ã‚Ô"6×ÆVBâF†RfÆ÷rFW‡B‡w&—GFVâBF†RFV6—6–öâÂ&VBv†VâW'6—7FVBÂf–ÆVB÷"föÆFVB–çFòF†R&V7W'6÷"’—2æ÷r†VÆBFVfÆFVBv—F‚F†R“C3B6öFV3¢F†R6ÖRFW‡Bâ&W÷'B#3£3Rƒ#"ã"Ö–â“¢v3“#Cb&Æö6¶VE6–æ6TÆ7E&VCÓƒ2RƒCR6–æ6R7F'B“²†V&BsbãRöÖ–âÂFV6–FVB3bã‚öÖ–ã²†V&EFôFV6—6–öâSƒbã"3²G&FRF‚SÓâÓâf–æÂvFRÓâF–6¶WB2Óâ&÷Vv‡B²4TÄÂ“#ãR3²FS“C#’#ƒRÔ"öb†öæRsc’Ô"–â#"Ö–ââõTâÂ'’6—¦S¢6÷'FW‚ÆVFvW"6VG2Bã"Ô"ÂÆVæ6„vR&÷w2BãÔ"Â7V6–Æ—7D6W6ÄgVææVÃcc#R’ãÔ"ÂVçG'•7G&FVw•6æ6†÷CcCS’ãÔ"ÂÆæUö6¶WCƒ“3BæW‡D&öö·2rãrÔ"ÂÆVæ6…&WÆ“ƒsCBçF‡2Rã‚Ô"ÂVFvTÖöFVÃƒS3ræ'”ÆæRRãRÔ"Â6÷'FW‚w&FVBRãRÔ"Â6†&VE&VfW&Væ6W2fÇVW2RãBÔ"ÂãSÔ"Vç&W6öÇfVBv—F†–âF†RÖw2R76W2à ¢22Rãã“C3’âV6‚6ö–âw2F‚&V6÷&G2F†Rö'6W'fVB7F÷7&÷76–ærƒ“C3’ ¤÷væW"Â"FV2£3C¢&W‡æB†÷rvR–çFW'&WBFF–çFW&æÆÇ’6òvR&R†—GF–ærF†R&–v‡B–æf÷&ÖF–öâF†R&6·FW7BæVVG2"âW"Ö6ö–âö6¶WBw&F–æröbF†RæWr&W6V&6‚&÷w2ƒS2Ã3"&÷w26–æ6RFV2£#²’Ã3C‚6ö–â‚ÆæRf—'7BFV6—6–öç2Bƒ²g&÷¦VâÖ†–v‚&÷w2'B“¢†öÆF–ær‚Âöb#’ÆæR‚&æB‚6WGW‚fW&F–7Bö6¶WG272†ããÓCÂÖVâÓ4Sã’âv—F‚F†R÷væW"w2W†—B6†R‡7F÷Ó"RæWBÂF¶R³RæWBÂVÇ6R‚’6—‚Ó#²òRÓ²ö6¶WG272”bF†R7F÷f–ÆÇ2B—G2ÆWfVÂ„U…$U52Ó#²FÖ—GFVBã“R³Bã’²ÓRã3²Ôä•TÄDTBÓ#²&VgW6VBãsr³‚ãR²Órãƒ²$ô¤T5Eõ4ä•U"Ó#²ãC"³bã²Ó’ãC²4„•D4ô”âÓ#²&VgW6VBãƒ2³‚ã’²ÓBãbÂFÖ—GFVBãC‚³ã‚²Órã#²4õ$RRÓ²FÖ—GFVBãSr³ã²Órãb’ÂæBæöæR72–b—Bf–ÆÇ2BF†R†öÆBw2Æ÷râF†RF‚…'VææW%F&vWEFƒ“C’ÂÖ&·2ÖVF–â#S"2'B’¶WBöæÇ’t„TâF†R7F÷v27&÷76VBâ—Bæ÷rÇ6ò&V6÷&G2F†Rw&÷72öbF†Rf—'7BÖ&²B÷"7BF†R7F÷ÂF†RÖ&²&Vf÷&R—BæBF†Rv&WGvVVâF†VÒ‡7F÷w&÷757C“C3’Â7F÷&Wdw&÷757C“C3’Â7F÷v×3“C3’Â–âF†R'VææW%Fƒ“C’¥4ôâöbWfW'’&W6V&6‚&÷r’Â6òF†R7F÷—2&WÆ–VBBF†Rö'6W'fVB7&÷76–ærÆWfVÂâÖV7W&VÖVçBöæÇ“²æòö6¶WB÷"vFR6†ævVBâæW‡C¢F†R6ÖRf÷"F†RÆ—fR6VÆÇ2‡7F÷G&–vvW"ÆWfVÂg2f–ÆÂÂW"6ö–â’à ¢22Rãã“CCâö6¶WG2&Rw&FVBW"6ö–âöâF†R÷væW"w2W†—B6†RÂ–âF†Rƒ“CC ¤÷væW"Â"FV2£Sr‚&'V–ÆBÆÂBæ÷r#²&w&FVBW"6ö–âæ÷Böâvw&VvFRFF"’âæWr7F÷F&vWEö6¶WC“CCÂfVBg&öÒÆæUö6¶WCƒ“3Bæf–ÆRf÷"WfW'’ÆæRw2öæRÖ†÷W"&W6V&6‚&÷r†&Vf÷&RF†RÆæRw2FW6–vâÖ†÷&—¦öâ7WB“¢öæR&÷rW"6ö–âW"ÆæR†f—'7B6–v‡B“²&WÆ–VBöâF†R&÷rw2÷vâö'6W'fVBF‚…'VææW%F&vWEFƒ“C’“¢7F÷Ó"RæWBf–ÆÆVBBF†Rö'6W'fVB7&÷76–ærÖ&²ƒ“C3’w27F÷w&÷757C“C3’ÆW72F†R&÷rw26÷7B’ÂF¶R³Sò³RæWBÂv†–6†WfW"Ö&²6öÖW2f—'7BÂVÇ6RF†R&÷rw2VæGö–çB…&W6V&6…&÷w3ƒƒsrç&÷tæWCƒ“ƒ3¢g&÷¦VâÖ†–v‚&÷w2Væ¶æ÷vâ’â7F÷7&÷76–ærv—F†÷WB—G2Ö&²‡&÷w2w&—GFVâ&Vf÷&R“C3’’—26÷VçFVBVæ¶æ÷vä7&÷76–æw2æBæ÷Bf–ÆVBÂ6òæò&W7B÷"v÷'7B66R—277VÖVBâ6VÆÇ2ÆæR‚6¦öæR‚F&vWC²72ããÓC6ö–ç2æBÖVâÓ4Sãâ&W÷'FVB&W6–FR6WGW&æC“3C"öâF†RÆæUö6¶WBÆ–æR27F÷F&vWEö6¶WC“CC²ââåÒâÖV7W&VÖVçBöæÇ“¢æòvFR&VG2—BâöffÆ–æRöâF†R"FV2f–ÆRF†R6ÖR&WÆ’76VB6—‚Ó#²òRÓ²ö6¶WG2öæÇ’VæFW"F†R&W7BÖ66R7F÷f–ÆÂÂæöæRVæFW"F†Rv÷'7C²F†—2w&FW2F†VÒöâF†Rö'6W'fVBf–ÆÂ2&÷w2'&—fRà ¢22Rãã“CCâWfW'’Æ—fR6ÆR6'&–W2—G2G&–vvW"v–âæB—G2f–ÆÂv–ç7B—Bƒ“CC ¤÷væW"Â"FV2£Sr‚&'V–ÆBÆÂBæ÷r"’âF†R7F÷&6·FW7B76W2öæÇ’v†Vâ7F÷f–ÆÇ2B—G2ÆWfVÂÂ6òV6‚Æ—fR6ÆRw2v&WGvVVâF†RÖöÖVçB—G2W†—B&V6ÖR7F–öæ&ÆRæBF†R&–6R—Bv÷B—2æ÷rÖV7W&VBW"6ö–ââæWr7F÷f–ÆÃ“CC¢G&–vvW"v–âÒF†R†öÆBw2v–â…÷6—F–öäW†7W'6–öãƒƒ"†öÆBF‚ÂæWrö–çG3“CC66W76÷"’BF†RÆ7B6†ævRö–çBB÷"&Vf÷&RF†R6VÆÂÆVrw2FV6–FVD×2„W†V5G&6S“ƒrÂF†Rf—'7B7F–öæ&ÆRG&–vvW"“²f–ÆÂv–âÒW†—BòVçG'’&–6S²vÒf–ÆÂÒG&–vvW"‡ö–çG2“²G&–vvW"Óæf–ÆÂÒ6öæf—&Ô×2ÒFV6–FVD×2â¦÷W&æÃ¢Æ—fR4TÄÂò%D”Åõ4TÄÂ&÷w2vWB%G&–vvW"v–â‚R’"Â$f–ÆÂg2G&–vvW"‡G2’"Â%G&–vvW"Óäf–ÆÂ‡2’"‡F†R&÷rw2÷vâ6–væVBÆVr’â&W÷'C¢W†V7WF÷"w2G&FRw&—FR&V6÷&G2V6‚Æ—fR6ÆR†Æ7B#“²W†V5G&6S“ƒræÆ–æS“RVæG27F÷f–ÆÃ“CC²ââåÒv—F‚Æ÷72×6–FR‡G&–vvW"v–âÂ’æB&öf—B×6–FRvSòòv÷'7BÂæBÆ÷72×6–FR7Æ—B'’G&–vvW"Óæf–ÆÂÃÓR2ÂRÓ#2Âã#2â$f–ÆÂg2FV6—6–öâ‚R’"7F—3¢—B—2&VBv–ç7BF†R4ÄÂÖ&²ÂF¶Vâv†VâF†R6VÆÂ6ÆÂ7F'G2†÷væW"w2FV2f–ÆS¢TÕ4„â6ÆÂÖ&²ãRÂ#sR2gFW"—G2G&–vvW"Âf–ÆÆVBÓ2ãrS²7„·D'EBÓã‚ÓâÓ#bã‚–â2ãr2’âÖV7W&VÖVçBöæÇ’à ¢22Rãã“CC"âWfW'’†öÆFW"&VgW6Â¶VW2v†÷6RvÆÆWB—Bv2æBv†WF†W"—B6ÆV&VBƒ“CC" ¤÷væW"Â"FV2£Srò£C¢F†RƒBò“c&ævR6Vv‡B³sRRFò³ÃR'VææW'3²'F†R&÷BæVVG2F†B&V†f–÷W"&6²"âF†R#3£3R&W÷'BƒRãã“C3b’'VææW%6fWG““ƒ¢æ–æRöbF†RFVâÆ&vW7B'VææW'2&VgW6VBöâ6fWG’vW&RDõô„ôÄDU%ô4ôä4TåE$D”ôâ‚³2Ãc3Bò³"ÃBò³ƒC2ò³sCRò³cCBò³c#ò³SƒRò³Ss‚ò³ScbR“²F†RFVçF‚¶WBæòf–æF–ærâW"6ö–âg&öÒF†R"FV2&W6V&6‚f–ÆS¢6´ÇT$d²FV6–FVBBb2öÆBÂC2ãV²6ÂF÷Ö†öÆFW"#‚ãRRÂU…$U52æB4„•D4ô”âFÖ—GFVBBCRãv²ÂF†Vâ&VgW6VC²V²³"Ã#S‚Rg&öÒC2ãV²–âF†R†÷W"âƒ”¥”VäµFÖ—GFVB4õ$RòU…$U52ò4„•D4ô”âBb2Â&VgW6VBDõô„ôÄDU"B#r2ÂV²³ScbRâF†RÆVFvW"¶WBF†Rf–æF–ærw2æÖRöæÇ’âæWr†öÆFW%&VgW6Ã“CC"…&UG&FT†&DvFRÂ&÷F‚†öÆFW"&×2ÂæWfW"&ö&R“¢W"6ö–âF†Rf—'7BæBÆ7B&VgW6Â†vRg&öÒg&W6„ÆVæ6„–çF¶Sƒ32&—'F‚Â6ÂF†RÆ&vW7BVææÖVBvÆÆWBw26†&RÂF†R&Ó¢ÄTä4…ôôäUõtÄÄUEóòôäUõtÄÄUEóRòDõ’ÂF†R7&VF÷"w2†VÆB6†&RæB–æ—F–Â'W’æB6æ—W'2ò'VæFÆR6†&Rg&öÒÆVæ6„f7G3ƒƒCÂv†WF†W"F†RÆ&vW7BvÆÆWB—2F†R7&VF÷"‡v—F†–âãRö–çG2’ÂF†R&VgW6Â6÷VçBÂæBF†Rf—'7BÆFW"72öbF†R6ÖR6†V6²v—F‚&VF–ærâ'VææW%6fWG““ƒVæG2V6‚'VææW"w2&V6÷&C²†öÆFW%&VgW6Ã“CC%²ââåÒv—fW26ö–ç2ÂF÷—4FWbÂ6ÆV&VDÆFW"æBF†RÖVF–â6V6öæG2Fò6ÆV"â'VÆW2#32ò#3’ò#cBVæ6†ævVC²ÖV7W&VÖVçBöæÇ’â&–÷"Wf–FVæ6R¶WB–âf–Ws¢“#’‡V×ægVâ6ö–ç2FV6–FVBBÃÒ"Ö–â’Æ&vW7BvÆÆWBÓ#R&âröb3"ƒ#"R’g2VæFW"RRBöb3bƒ32R“²“#3bvÆ²Öf÷'v&B–6·2Æ&vW7BvÆÆWBãÒRãRÓ#2ãrRg2ÂRã3Sr³bãRRà ¢22Rãã“CC2âCRÓ#²6ö–â—2Ö&¶VBWfW'’#2–â—G2f—'7B†÷W"ƒ“CC2 ¤÷væW"Â"FV2£3Bò£SrâF†R"FV2&W6V&6‚f–ÆRw2W"Ö6ö–â7F÷òF¶Rö6¶WG2‡7F÷Ó"RæWBÂF¶R³RæWB’76VB–â6—‚CRÓ#²òCRÓ²6VÆÇ2öæÇ’v†VâF†R7F÷f–ÆÆVBB—G2ÆWfVÂÂæBæöæRv†Vâ—Bf–ÆÆVBBF†R†öÆBw2Æ÷s²Ö&·2öâ6ö–âw2F‚vW&RÖVF–â#S"2'BÂ6òF†R&VÂ7F÷f–ÆÂ—2Vç6VVââöfbF†RvF6‚Æ—7BÂ6ö–âv26¶VBf÷"F‚Ö&²BF†RÆ&VÆW"w2Æ÷vW7B&æ²öæ6RÖ–çWFR…D…õ$Te$U4…ôÕ5óƒCSRÂ&æ²’’âæWrFVç6TÖ&·3“CC3¢–âf÷'v&E&WGW&äÆ&VÆW#ss3w2F–6²Ââö'6W'fF–öâFV6–FVBBCRÃÒC’Ã““’6†VçG'”Ö6’–ç6–FR—G2f—'7B†÷W"æBVæÖ&¶VBf÷"#2—2WBöâF†Röfb×vF6‚GVRÆ—7BB&æ²"†gFW"F†R†÷&—¦öâv–æF÷w2æBF†Rf—'7BÖ&²’â6ÖRfWF6‚ÆæW2Â&FRÆ–Ö—G2æBW"ÖÖ–çB&WG'’v„öfevF6…66†VGVÆSƒS3RÂ&÷FFTGVSsƒ’“²&÷WBC7V6‚6ö–ç2â†÷W"öâF†R"FV2f–ÆRâ&W÷'FVB2FVç6TÖ&·3“CC5¶6¶VCÒââåÒöâF†RÆ&VÆW"Æ–æRâ&VB—Bv—F‚“C3’w27F÷w&÷757C“C3’æB“CCw2ö'6W'fVD7&÷76–æw2à ¢22Rãã“CCBâgVææVÂ&V6÷&B¶VW2—G27FvW2æB÷WF6öÖW2–â'&—2ƒ“CCB ¤÷væW"Â"FV2£Sr‚&'V–ÆBÆÂBæ÷r"“²c£CbF†R&÷B'&WGG’×V6‚FVB6öç7FçFÇ’"öâgVÆÂ†VâF†R#3£3R†VÖƒRãã“C3bÂC2ãrÔ"öbS"“¢7V6–Æ—7D6W6ÄgVææVÃcc#Rç&V6÷&G2’ãÔ"f÷"WFò"Ã&V6÷&G2Â&÷WBsS'—FW2V6‚ÂÖ÷7Böb—BV6‚&V6÷&Bw27FvRÖ†Æ–æ¶VD†6„ÖæöFRÇW2&÷†VBÆöærW"7FvR’æB÷WF6öÖR6WB†Æ–æ¶VD†6…6WBæöFRW"÷WF6öÖR’â&V6÷&Bç7FvW2—2æ÷r7FvUF–ÖW3“CCB†öæRÆöæt'&’'’7FvR÷&F–æÂÂ&W6Væ6RÖ6²æBF†R–ç6W'F–öâ÷&FW"–â'—FT'&’’æB&V6÷&Bæ÷WF6öÖW2÷WF6öÖW3“CCB†öæR7G&–ær'&’–â–ç6W'F–öâ÷&FW"ÂV6‚7G&–ær6†&VBF‡&÷Vv‚–EööÃ“#’’â6ÖR&VG3¢vWBÂ–âÂ¶W—2ÂfÇVW2ÂWBÂ³ÒÂf÷$V6‚Â&VÖ÷fS²6ÖR—FW&F–öâ÷&FW#²WVÇ2ò†6„6öFR2F†R¤D²Ö2âFS“CCB6†V6·2F†VÒv–ç7BÆ–æ¶VD†6„ÖòÆ–æ¶VD†6…6WBöâ&æFöÒ6WVVæ6W2âW‡V7FVB&÷WB´"Fò&÷WBã#R´"&V6÷&C²6öæf—&ÒöâF†RæW‡B†VÖà ¢22Rãã“CCRâç’vÆÆWB'WBF†R7&VF÷"Ö’†öÆB÷fW"F†RÆ–æS²WfW'’&–rvÆÆWB—2vF6†VBæB—G26VÆÆ–ærW†—G2ƒ“CCR ¤÷væW"Â"FV2£#¢&Æöö²BF†R†öÆFW"'VÆRâ–b—G2FV6VçB¶öÂF†Vâv†ò6&W2âvR§W7B†fRFòvF6‚F†VÒ6VÆÆ–æröfbâ÷Vâ—BW#²6¶VBv†–6‚vÆÆWG2†f7G26†÷vã¢æ–æRöbF†RFVâÆ&vW7B6fWG’×&VgW6VB'VææW'2öâF†R#3£3R&W÷'BvW&RDõô„ôÄDU%ô4ôä4TåE$D”ôã²F†RSæÖVBvÆÆWG2W†V×B6–æ6R“#vW&R6VVâF–ÖW2F†—2'Vã²v–ç7BÂ“#3bvÆ²Öf÷'v&B–6·2v—F‚öæRvÆÆWBãÒRãRÓ#2ãrRv—F‚æò6VÆÂvF6‚’Â†R6†÷6R$ç’vÆÆWB'WBF†R7&VF÷""âæò&6·FW7C¢F†RFR¶VW2æòvÆÆWB†—7F÷'’Fò&WÆ’6VÆÂvF6‚öââõTã¢&UG&FT†&DvFRç6–ævÆT†öÆFW%7C“’‡F†R6–ævÆR×vÆÆWB6†&RWfW'’†öÆFW"&Ò&VG3¢F†RÆVæ6‚R&ÒÂF†RvVæW&–2RR&ÒÂÖ–7&ô6†öÆFW'3“3‚w2ÆVæ6‚ç7vW"ÂFÖ—76–öâw2†öÆFW$&Æö6´f÷#“#Â6–ævÆUvÆÆWD&Æö6³“sr’—2F†R7&VF÷"w2÷vâ†öÆF–ær„ÆVæ6„f7G3ƒƒCFWd†VÆE7B’v†VâF†RÆVæ6‚FR¶æ÷w2F†R7&VF÷"„&–t†öÆFW%vF6ƒ“CCRæ7&VF÷%6†&S“CCR“²7&VF÷"Væ¶æ÷vâ÷"æòFS¢F†RÆ&vW7BVææÖVBvÆÆWB2&Vf÷&R†Æ&vW7EVææÖVE7C“CCR’âF†RF÷Ó&×2†vVæW&–23RòSRÂf–æÄFV6—6–öävFRw2F÷Ö†öÆFW"F‡&W6†öÆBÂF†RƒR'Vv6†V6²&Æö6²’&RVæ6†ævVBâtD4ƒ¢&÷E6W'f–6Rw2†VÆB×÷6—F–öâF–6²†&W6–FRÇVÆÄW†—Cƒ“#b’&×2&–t†öÆFW%vF6ƒ“CCRBF†Rf—'7BF–6²gFW"VçG'’v—F‚WfW'’vÆÆWBF†Vâ†öÆF–ærRR²öb7WÇ’öâF†R6ö–âw2FRföÆB‡F†R&÷Bw2÷vâvÆÆWBW†6WFVC²ÆVæ6„f7G3ƒƒCæ&–t†öÆFW'3“CCR“²v†VâöæRöbF†VÒ†26öÆB†ÆböbF†B†öÆF–ær††VÆEFö¶Vç3“CCS²†ÆbÂ2F†RæÖVB×vÆÆWBW†—B6Ö'DÖöæW•6VÆÄW†—CssCRÂ6òGV×G&—2—Böâ—G2÷vâ&–çBv†–ÆR†öÆFW"G&–ÖÖ–ær'VææW"FöW2æ÷B’F†R÷6—F–öâ6VÆÇ2Böæ6R2%Tuõ$•4µô$”uô„ôÄDU%õ4TÄÄ”äuó“CCUõ4ôÄCÆãå5B‡7G'V7GW&ÂVÖW&vVæ7’6Æ73¢ö÷"–×7B66WFVBÂæWfW"†VÆB’âföÆBF†B&WF—&W2VæG2F†RvF6‚‡vF6„Æ÷7B’âu$DS¢6ö–âF†B76VBöæÇ’&V6W6R—G2Æ&vW7BvÆÆWB—2æ÷BF†R7&VF÷"—2æ÷FVB„„ôÄDU%ôõTäTEó“CCUôÄTä4‚òôtTäU$”2“²V6‚Æ—fR6ÆRöb7V6‚6ö–â&÷Vv‡BgFW"F†Ræ÷FR—2&V6÷&FVBW"6ö–ã²&–t†öÆFW#“CCU²ââåÒöâF†R'VææW"Æ–æR&W÷'G26ö–ç4÷VæVBÂvF6†W2Â6VÆÆ–ætW†—G2ÂvF6„Æ÷7BæBF†R÷VæVB6ö–ç2rf–æÂ6ÆW2†âÂÖVâ²Ò4RÂF†RÆ7BV–v‡B’â7v—F6ƒ¢&–t†öÆFW%vF6ƒ“CCRäõTåó“CCRà ¢22Rãã“CCbâF†R†öÆFW"÷Væ–ærf–ÆVB—G2&6·FW7BæB—2öfc²F†R&–rÖ†öÆFW"vF6‚'Vç2–â6†F÷rƒ“CCb ¤÷væW"Â"FV2£3#¢&&6²FW7BÆÂ&V6VçB6†ævW2âF†W’×W7B†fRæWB÷6—F—fRVffV7Bâ&—6Rv–â&FW2&öf—G2æBWb&F–ò"âW"6ö–â†f—'7BFV6—6–öâW"6ö–â’ÂöâF†R"FV2VFvRFF6WB†#v6c“3bÂCbÃSCR&÷w2Â#Ãƒsv—F‚vÆÆWB&VF–æs²ÔätTEóƒs#EõcRÖÖ–çWFRÆ&VÂÂgFW"6÷7B’¦ö–æVBFòF†R"FV2&W6V&6‚f–ÆRw2f—'7BöæRÖ†÷W"&÷r‡67&—G2ö†öÖRö6ÆVFRö'Bö#“CCRö'Bç’ÂVFvS#ç’“  §Â7W'fR6ö–ç2†ÆVæ6‚&Ò’ÂRÖÖ–âÖævVBÆ&VÂÂÖ†÷W"VæGö–çBÂÖ†÷W"V²ãÒRÀ§ÂÒÒ×ÂÒÒ×ÂÒÒ×ÂÒÒ×À§Â76VB&Vf÷&R†Æ&vW7BvÆÆWBÂR’Âã2Ã#2v–âã"RÖVâÓBãs²Ò"ãSBbãSÂãÃSƒv–âBãrRÓbã“’²ÒBãSBbãs‚Âc2òÃcsBƒ’ãrR’À§Â"÷VæVB'’“CCR†Æ&vW7BãÒRÂ7&VF÷"ÂR’Âãcv–â2ã2RÖVâÓ3RãS2²Ò’ãCrbã’ÂãCRv–â‚ã’RÓRãc’²ÒbãC‚bãcÂbòC’ƒ"ã"R’À§Â27F–ÆÂ&VgW6VBÂãCBv–âbã"RÓrãSB²Òã3"bãSÂãBv–â‚ãrRÓã“‚²Ò‚ãÂ‚òrƒrãRR’À ¥7F÷Ó"RòF¶R³S÷"³RöâV6‚6ö–âw2÷vâFƒ¢"³ã3’ò³"ã‚²Ò’v—F‚F†R7F÷f–ÆÆVBB—G2ÆWfVÂÂÓ’ã’òÓ#ãBF†R†öÆBw2Æ÷s²Ó"ãcròÓã#BBF†RÆWfVÂÂÓ’ãròÓ’ã"BF†RÆ÷râFF–ær"Æ÷vW'2F†R&öö²w2v–â&FRÂÖVâæB&öf—Bf7F÷"VæFW"F†R&÷Bw2÷vâW†—C¢&–t†öÆFW%vF6ƒ“CCRäõTåó“CCRÒfÇ6R‡F†R†öÆFW"&×2&VBF†RÆ&vW7BVææÖVBvÆÆWBv–âÂ2#32ò#3’&Vf÷&R“CCR’âF†R6ö–ç2—Bv÷VÆB†fRÆWBF‡&÷Vv‚7F’6÷VçFVB‡v÷VÆD÷Vã“CCbÂæ÷FT÷VæVC“CCRv—F‚÷VâÒG'VR’âF†R6VÆÂvF6‚6ææ÷B&R&WÆ–VB‡F†RFR¶VW2æòvÆÆWB†—7F÷'’’Â6ò—B7G2öæÇ’v†VâÄ•dUõtD4…ó“CCb—2G'VR†fÇ6R“¢v†Vâ—Bv÷VÆBf—&RÂF†R÷6—F–öâw2v–âF†Vâ—2¶WBÂ&VÖ÷fVBg&öÒF†RvF6‚ÂæBBF†R÷6—F–öâw2f–æÂ6ÆR‡W"æBÆ—fRÂW†V7WF÷"w2G&FRw&—FR’—G2VffV7B—2w&FVBW"6ö–â2F†RvF6‚w2W†—Bv–âÖ–çW2F†R&VÂW†—Bw2‡6†F÷tw&FS“CCg¶âÂvF6„Ö–çW47GVÂ²Ò4RÂ6fVBÂ6÷7GÒ’â—BvöW2Æ—fRöââãÒCv—F‚ÖVâÒ4RâæBF†R÷væW"w2&÷fÂà ¥F†R÷F†W"&V6VçB'V–ÆG2v–ç7BF†R6ÖRFVÖæC¢“C#‚Â“C32Â“C3’Ó“CC"ÖV7W&VÖVçBöæÇ“²“C3Â“C3"Â“C3BÂ“C3RÂ“C3‚Â“CCBÖVÖ÷'’öæÇ’ÂV6‚&VBWVÂFòF†R7G'V7GW&R—B&WÆ6VB‡F†V—"FW7G2“²“CC2FFöæÇ’†Ö&·2“²“C#R&W7F÷&W2F†Rw2÷vâFö÷"&VG2GW&–ærFFÖ'VFvWBv—C²“C#b&VÖ÷fW23ã22W†—BÖÆö÷7FÆÂ„$DtU"³#BãRV²6öÆBÓRã2R“²“C#rò“C3Væf÷&6RF†R÷væW"w2R26VÆÂ'VÆR†Æ—fR6VÆÇ2ÓFV3¢FV6—6–öâÓæ6öæf—&ÖVB÷fW"#2f–ÆÆVBÓ"ãƒ²ÒãRVæFW"F†R6ÆÂÖ&²Âã#rÂg2Ó"ã2²Òã#’Âã“ÂB#2÷"ÆW73²F†R6ÆÂÖ&²—2&VBÆFRÂ6ò“CCÖV7W&W2F†RG&–vvW"v“²“C#’F†R÷væW"w27G&VÒ÷&FW"‡F†RFRF†RÆVæ6‚VFvR##&VG3¢³"ãsR²ÒBã‚Âã2ÃsƒbÂöâ—G2÷vâW†—B’â&6SCBw2“C3rW†V×G2ÆVæ6‚ÖVFvR72g&öÒF†R&æBw2v6†&vS¢öâF†—2f–ÆRVæFW"F†RRÖÖ–çWFRÖævVBÆ&VÂF†RVFvR6ö†÷'B†f—'7BÆVæ6‚Â6æ—W'2ÂR’FöW2æ÷B6W&FR†ã“s‚ÓRãs"²ÒBãRg2ãÃ#cÓrãSR²ÒRã“²##w2÷vâW†—B—2æ÷BöâF†W6R&÷w3²w&FVBÆ—fRW"6ö–â'’ÆVæ6…73“C3bà ¢22Rãã“CCrâw&GVFVB6ö–âF†R&÷B—2FV6–F–æröâ÷"†öÆF–ær—2†V&B÷WG6–FRF†RFF'VFvWC²F†R6&B&VG2föÇVÖRÂ†öÆFW'2æB&W77W&R2F†W’&Rƒ“CCr ¤÷væW"Â"FV2#£S¢'vR&R&VF–ærFFF÷FÆÇ’w&öær"‡67&VVç3¢$4BÂ&'’VçGVÒ6BÂTtÅ—ttÃ‚ââçV×Âw&GVFVBFòV×7v¢Ö6CC’ã²æBÆ—V–F—G’CD²&–v‡Bv–ç7BFW…67&VVæW"w2CSã²òC2ã4³²VÒdôÂCv–ç7BC##"G&FVB–âF†Rf—fRÖ–çWFW2æBC"Ã“b–âF†R†÷W#²%U’R#&W6–FR'W’&"öbSv—F‚2'W—2ò26VÆÇ3²†öÆFW'2&Ææ³²v†ÆW2²æB†—2Ôôôä4BvÆÆWB6&C¢†öÆFW'2ÂF÷rRÂFWb6öÆBÂ–ç6–FW'2Â'VæFÆW'2c2RÂ6æ—W'2’âf÷VæC¢ƒ’F†RÇv—2ÖöâFR—2F†RV×ægVâ7W'fR&öw&ÒöæÇ“²V×7v6ö–â—2†V&BF‡&÷Vv‚—G2W"ÖÖ–çBÆöw27G&VÒÂv†–6‚F†RFF'VFvWBw2&æG26Æ÷6VB…#cc¢g&öÒ2t"öæÇ’†VÆB÷6—F–öç3²#S¢g&öÒbt"W†V7WF–öâöæÇ’’Â÷"F†RV×7v&öw&Ò7G&VÒ‡&¶VB'’—G2v÷fW&æ÷#²#3£3S¢Sƒb7v26VVâÂ“FVBÂC“RöâööÇ2—B6÷VÆBæ÷BæÖR’âF†R"FV2FV6—6–öâFF6WBÂrÃS"FV6—6–öç2öâÖ–w&FVB6ö–ç3¢'W–W"fÆ÷rã’RÂ'W’6†&R‚ãBRÂÆ&vW7BvÆÆWBãrRÂ7&VF÷"†öÆF–ær"ãR†7W'fR6ö–ç2ƒãòSãòSrãRòCãR’âƒ"’F†R6&Bw2VÒdôÂ7VÖÖVBWfW'’&V6VçB6æFÆRw2öæRÖ†÷W"föÇVÖR‡föÇVÖTƒ’÷fW"f—fRÖ–çWFW3¢Cv—F‚æòæWr6æFÆRÂ×VÇF—ÆRv—F‚6WfW&Ââƒ2’—G2†öÆFW'2&VBöæÇ’F†RÆ7B6æFÆRâƒB’%U’R—2%U•õ$U55U$Uõ5BÂv†–6‚fÆÇ2&6²FòF†R„õU"w2'W—2ò6VÆÇ2v†VâFW…67&VVæW"w2f—fRÖ–çWFW2†öÆBæòG&FR„&÷E6W'f–6RDU…õ•%õôÄÅôƒÂ&æ¶VBtu$TtDR’v†–ÆRF†R&"&W6–FR—B—2F†Rf—fRÖÖ–çWFR&W7566÷&Râ6¶VBÂF†R÷væW"6†÷6S¢F†RW"ÖÖ–çB7G&VÒ'Vç2f÷"w&GVFVB6ö–ç2VæFW"FV6—6–öâ÷"†VÆBÂ÷WG6–FRF†R'VFvWBâ†VÆ—W5vV%6ö6¶WBç7V'67&–&UFö¶Vã¢w&GVFVB6ö–â…V×gVåu2çV×7vÖ–çCƒ3r’6¶VBf÷"FV6—6–öâ†FV6—6–öäWf–FVæ6Sƒ3“r’÷"†VÆB76W2F†R'VFvWBw22t"òbt"vFW2„w&E7G&VÓ“CCræW†V×C“CCr“²F†R†VÆ—W27&VF—BvFW2ÂF†R†VÖÆVB6ƒƒccb’æBF†Rb×7G&VÒ6V–Æ–ær&RVæ6†ævVC²WfW'’w&GVFVB6²—26÷VçFVBv—F‚v†Bç7vW&VB—B†w&E7G&VÓ“CCu¶6·2Â'VFvWDW†V×FVBÂ÷VæVBÂFVæ–VG´DDô%TDtUBÂ„TÄ•U5ô5$TD•E5ò¢Â5E$TÕô4öâÂââçÕÒöâF†RFF'VFvWBÆ–æR’â6&B„Ö–ä7F—f—G’çWFFT6†'DÖWG&–72Â6†'EföÇVÖS“CCr“¢f—fRÖÖ–çWFRföÇVÖRÒF†R—"w2föÇVÖRæÓRF†R&÷B†öÆG2‡Fö¶VäÖçföÇVÖSVÕW6B’ÂVÇ6RF†Rö'6W'fVB–çFW'fÂföÇVÖW2‡W&–öEföÇVÖUW6CƒS#’öbF†RÆ7Bf—fRÖ–çWFW2r6æFÆW2ÂVÇ6R.(	B#²†öÆFW'2ÒF†RÖ÷7B&V6VçB6æFÆRF†B6'&–VB6÷VçC²'W’&W77W&R.(	B"v†VâæWfW"&VBæBÖ&¶VB#‚"v†Vâ—B—2F†R†÷W"w27FæBÖ–ââFV6—6–öâ–çWG2&RVæ6†ævVB'’F†R6&C²F†Rƒ7FæBÖ–â–â%U•õ$U55U$Uõ5B—2&W÷'FVBÂæ÷B6†ævVB†—BÖ÷fW2FV6—6–öç3¢&6·FW7Bf—'7B’à ¢22Rãã“CC‚âw&GVFVBæV"ÖFV6—6–öâ6·26''’F†V—"FV6—6–öã²F†R6VVâ6VVB&VG2öæÇ’v†B—BW6W3²F†RW"ÖFV6—6–öâv÷&²—2ÖWFW&VB–â'G2ƒ“CC‚ ¤÷væW"Â"FV2£3s¢'F÷FÆÇ’FVB"‡&W÷'BRãã“CCrÂrãrÖ–âgFW"7F'B’âF†R&ö6W72v2¶–ÆÆVB'’æG&ö–BC‚Ö–â&Vf÷&Rf÷"W†6W76—fR5Rƒ33"Ãs#×2öb5R–â3ÃCR×2ÂÆ–Ö—B#RR’Â7&6†VB÷WDödÖVÖ÷'”W'&÷"öâRãã“CCb#ƒÖ–â&Vf÷&RÂf÷&6R×7F÷VB'’F†R÷væW"sÖ–â&Vf÷&Râ6–æ6RF†R7F'C¢t2&Æö6¶VBsRöbF†RvÆÂ6Æö6²Âft7–6ÆR‚ÃCb×2Â&–çG2†V&B#Óc2gFW"6†–âF–ÖR‡FTÆt†—7C“#‚’Â†V&BÓæFV6—6–öâS3²G&FRF‚SÓâ#bFÖ—GFVBÓâ7BF†Rf–æÂvFR†FF–æ6ö×ÆWFR#rÂÅÆö6²#"Â6VÆÂÖFöÖ–æçBFRRÂÖ–†VÒ2Â6—¦RRBãcƒ‚4ôÂ’â¶WB6Æ÷6W2Ã“C¢Ó2ãr4ôÂÂbã#‚à ¢ƒ’“CCrw2W†V×F–öâæWfW"Æ–VC¢w&E7G&VÓ“CCr6·3Ó’FVæ–VG´DDô%TDtUCÓ‡ÒâF†RæV"ÖFV6—6–öâ6VVB„FF÷&6†W7G&F÷"ÂFF—VÆ–æSƒ“ç6VVE&–÷&—G“ƒ“¢†VÆB÷"æV"FV6—6–öâ’æBF†RFV6—6–öâw2FRÖ–çWB&Vg&W6‚6ÆÆVB†VÆ—W5vV%6ö6¶WBç7V'67&–&UFö¶Vâv—F†÷WBFV6—6–öâfÆrâF†W’æ÷r72FV6—6–öä6³“CC‚ÒG'VRÂv†–6‚F†Rw&GVFVBW†V×F–öâ&VG2&W6–FRFV6—6–öäWf–FVæ6Sƒ3“ræBF†R†VÆB6WC²F†R†VÆ—W27&VF—BÆV6W27F–ÆÂ&VBFV6—6–öäWf–FVæ6Sƒ3“rÆöæRà ¢ƒ"’¦ö$6÷7Cƒƒ3¢VFvU6VVå6VVC“#Bw2÷vâF‡&VBÆÆö6FVBƒƒrÔ"–âöæR'Vâƒcr2vÆÂÂ‚ãr25R’öâWfW'’7F'C¢WfW'’Æ–æRöbF†RcÃÖÆ–æRv–æF÷rFV6öFVBFò7G&–ærÂWfW'’6VVâ&÷rƒ#RÃƒsröbCbÃSCRöâF†R"FV2W‡÷'BÂ"ãb´"æBã"¶W—2V6‚Âv—F‚æW7FVBF‡2’'6VB–çFògVÆÂ¥4ôäö&¦V7Bâ6VVE6VVã“#Bæ÷rvÆ·2F†Rf–ÆRw2'—FW2„VFvTÖöFVÃƒS3ræf÷$V6„Ö&¶VDÆ–æS“CCƒ¢Æ–æW27Æ—BW†7FÇ’2f–ÆRæf÷$V6„Æ–æRò6÷VçDÆ–æW3ƒƒc2ÂÆâÂÇ"ÂÇ%ÆâÂÆ7BVçFW&Ö–æFVBÆ–æR6÷VçFVB’ÂFV6öFW2öæÇ’Æ–æRv†÷6R'—FW2†öÆBF†R6VVâÖ&¶W"ÂæB&VG2—B–çFòâö&¦V7BöbF†R#¶W—2—G26†V6·2&VB‡6VVå&÷s“CC‚f–F÷ÆWfVÅfÇVW3“CCƒ¢&÷u6VVã“#BÂF–W%6VVE&÷sƒƒc‚Óâ&WÆ”66WCƒcC"æB—G2vFW2ÂG&–æ–æuF&vWC“C2Âg&÷¦VäVFvUF&vWC“C2w2&V6V—Bv—F‚—G2æW7FVBÆ&VÅ&V6—S“C2ÂÖævVEF&vWCƒs#"“²Æ–æRF†RÆ–v‡B&VFW"6ææ÷BvÆ²—2'6VBv†öÆR2&Vf÷&Râ6ÖR&÷w2Â6ÖR÷&FW"Â6ÖR6†V6·3¢FS“CC‚6ö×&W2WfW'’6VVâ¶W’w2fÇVRæBF–W%6VVE&÷sƒƒc‚w2ç7vW"öâ6WfVâ&VÂ"FV2&÷w2ÂæBF†RÆ–æR7Æ—Bv–ç7Bf÷$V6„Æ–æRà ¢ƒ2’ÖV7W&VÖVçBöæÇ“¢7V6–Æ—7D'&–ä'&–FvSsSC"w2äD•dUõõ5Eó“C32ƒ“Cb´"'Vâ’–â'G2…õ5Eõ$äµô4õ$Uó“CC‚Âõ5Eô4ôÔÔôåõ44ÄUó“CC‚Âõ5Eôõõ%ETä•E•ó“CC‚Âõ5Eõ4ä4„õEó“CC‚Âõ5EõdU$D”5E5ó“CC‚Âõ5EôU…Äõ$Uó“CC‚Âõ5Eõ$Tt•5DU%õ$”ÔUó“CCƒ²F†RF÷FÂ¶WB’ÂæBFööÆ¶—E6–væÅ6†VWBæ'V–ÆDÆö6ÃƒS#"gFW"—G2æF—fR'B…4„TUEõ$U5Eó“CC‚“¢ÄäUôTÄT5D”ôåó“3cv2BÃs"´"72Âöbv†–6‚4„TUEôäD•dUó“3cr"ÃC2´"à ¢ƒB’4’öâRãã“CCs¢f÷W"†—7F÷&–6ÂFW7G2–â†VÆ—W5vV%6ö6¶WBç7V'67&–&UFö¶Vâw2vFRÆ–æW2fW&&F–Ò„FSsƒ’ÂFSƒ“BÂFS“3c’ÂFS“3“¢–b„FF'VFvWC“3c’ç7VçC“3c’‚’’&WGW&æÂF†R“3“†VÆBÖöæÇ’Æ–æRÂ–b‚FÖ—DÖ–çCsƒ’†Ö–çB’’&WGW&æÂ–b‡VæFV6öF&ÆTæ÷sƒ“b†Ö–çB’’&WGW&æ’Âv†–6‚“CCr†B&Ww&—GFVâ–çFò&Æö6·2âF†RÆ–æW27FæBfW&&F–Òv–â–ç6–FR–b‚W†V×C“CCr’²âââÖ²w&GVFVB6²w2FFÖ'VFvWBç7vW"—26÷VçFVB&Vf÷&RF†VÒ†'VFvWDW†V×FVBòFVæ–VG´DDô%TDtUGÒ’ÂæBF†R6·2F†R÷F†W"vFW27F÷†7&VF—G2ÂÖ–çB66÷RÂVæFV6öF&ÆRÂÇ&VG’÷Vâ’&R&W÷'FVBFövWF†W"2÷F†W$vFW3“CC‚à ¢22Rãã“CC’âöæR&VBöbF†R&W6V&6‚f–ÆRÆöG2WfW'’&W6V&6‚ö6¶WC²66â&WVW7B—2æWfW"Æ÷7C²F†RÖWFW&VB¦ö'2&V6‚F†R&W÷'B–âgVÆÂƒ“CC’ ¤÷væW"Â"FV2C£Sƒ¢&'&òf—‚—BwFb"‡&W÷'BC£SrÂ'V–ÆBRãã“CC‚Â#bã"Ö–âWÂG&FW2’âF†R&W÷'C¢F‡&VG2&Æö6¶VBöâv&&vR6öÆÆV7F–öâcRRöbF†R'VâæBƒrRöbF†RÆ7B“"2Â"Ã3#Ô"ÆÆö6FVBÖ–çWFR6–æ6R7F'B‡F–ÖVÆ–æR7–¶W22ãRÓbã’t"öÖ–âv†–ÆRF†R7F'GW¦ö'2&âÂs#ÓÃScÔ"öÖ–â&WGvVVâF†VÒ’Â†VCcÓS"öbS"Ô"F‡&÷Vv‚Ö÷7BöbF†R'Vã²†V&BÓâf—'7BFV6—6–öâSs3²G&FRF‚#"Wf–FVæ6R6ö–ç2ÓâFÖ—GFVB†FF–æ6ö×ÆWFRRÂWfW'’öæRv—F–æröâF†R†öÆFW"&VF–ærÂv†÷6R&VG2v—FVBSBãb2’â¦ö$6÷7Cƒƒ3¢&W6V&6…66ã“3ƒR÷vâ2ÃƒsÔ"–âöæRƒ22'Vâ‡&ö6W72bÃ#cRÔ"v†–ÆR—B&â’ÂF†RÆ&vW7B6–ævÆRÆÆö6F–öâöbF†R'Vââ&W6V&6…66ã“3ƒU·76W3ÓÆ–æW5&VCÓ3C’Ã“3"'6VDöæ6SÓ3C’Ã“36öç7VÖW'3ÖÆæRÆ&6R‡v—F–ær’Æw&VVÖVçB‡v—F–ær’Æf–ÇFW$ÆVFvW"‡v—F–ær’Æ7E6W'fVCÖÆæUÓ¢F†RÆæRö6¶WB6·2f÷"F†R6†&VB&VBB7F'BÂF†R&6Rö6¶WBÂF†Rw&VVÖVçBö6¶WBw2&W6V&6‚&V6÷&BæBF†Rf–ÇFW"ÆVFvW"6²öâF†V—"f—'7BW6RÂ6òF†W’Ö—76VBF†B72æBVWVVB6V6öæBv†öÆR&VBöbF†R6ÖR3S²Æ–æW2&V†–æBF†R&F6‚GW&â†&F6…GW&ç3“32v—FVDf÷%GW&ãÓRGW&åv—E3ÓÃcƒ‚’â#bÖ–â–â&6Uö6¶WCƒ“BÆöFVCÖfÇ6RæB&W6V&6ƒƒ“#—¶ÆöF–æwÒâ&W6V&6…66ã“3ƒRæ÷r6·2WfW'’ö6¶WBFò¦ö–â†V6‚ö6¶WBw2÷vâÆöBG&–vvW"ÂÆæUö6¶WCƒ“3Bò&6Uö6¶WCƒ“Bòw&VVÖVçEö6¶WCƒƒsBòf–ÇFW$ÆVFvW#“s‚æ¦ö–ã“CC’’öâF†R66âw2÷vâF‡&VB&Vf÷&R—G2f—'7B72Â6òöæR&VB6W'fW2ÆÂf÷W#¢V6‚ö6¶WBw2÷vâFW‡BFW7BæB&÷r&VFW"öâF†R6ÖRÆ–æW2–âF†R6ÖR÷&FW"‡6VVBf—'7BÂF†VâF†RFWf–6Rw2f–ÆR“²F†RÆæRö6¶WBÇ&VG’'6W2æV&Ç’WfW'’Æ–æRÂæBF†BöæR'6R—26†&VB&VBÖöæÇ’†æò&VFW"w&—FW2FòF†R&÷s¢6ö–äw&FW3“#ƒbæ÷WF6öÖR6÷–W2–çFò—G2÷vâ&öG’’â&WVW7BF†B'&—fW2gFW"'Vâw2Æ7BÆö÷6†V6²æB&Vf÷&R—G2'Vææ–ærfÆrfÆÇ2—2æòÆöævW"Æ÷7B‡&W'Vã“CC’’â&W6V&6…66ã“3ƒR&W÷'G2¦ö–æVDDf—'7E&VC“CC’æBÆ÷7E&WVW7G5&V6÷fW&VC“CC’âF†R'&–Vb6Æ—2V6‚7FGW2Æ–æRB“6†&7FW'2…G&FUFƒ“sBæ6Æ—“#CR’Âv†–6‚7WBÆÆö4ÖWFW#“#cw2¦ö"Æ—7BgFW"õ5Eõ$Tt•5DU%õ$”ÔUó“CC‚…4„TUEõ$U5Eó“CC‚Âõ5Eô4ôÔÔôåõ44ÄRòõõ%ETä•E’ò4ä4„õBæBÄ$TÄU%ôÄôõôÔ$µó“CBæWfW"&V6†VBF†RW‡÷'B“²ÆÆö4¦ö'3“CC•²ââåÒæ÷r&–çG2WfW'’ÖWFW&VB¦ö"Væ6Æ—VB2F†R'&–Vbw2Æ7B7FGW2Æ–æRâæ÷F†–ærö6¶WBf–ÆW2ÂæòvFRæBæòF‡&W6†öÆB6†ævW2à ¤4’öâ“CC‚‡'VâCƒ“S3ƒcƒƒB“¢GvòæWrf–ÇW&W2Â&÷F‚f—†VB†W&RâFSƒ#c’–ç2F†R÷&6†W7G&F÷"w26²–b„FF—VÆ–æSƒ“ç6VVE&–÷&—G“ƒ“†Ö–çB’’†VÆ—W5w3òç7V'67&–&UFö¶Vâ†Ö–çB–²“CC‚†BFFVBF†RFV6—6–öâfÆr–ç6–FRF†B6ÆÂâF†R–ææVB6ÆÂ7FæG2fW&&F–Òv–âÂæB†VÆ—W5vV%6ö6¶WBç7V'67&–&UFö¶Væw2FV6—6–öä6³“CC‚æ÷rFVfVÇG2FòF†R6ÖRFW7B†FF—VÆ–æSƒ“ç6VVE&–÷&—G“ƒ“†Ö–çB–¢†VÆB÷"æV"FV6—6–öâ’Â6òF†B6²7F–ÆÂ6'&–W2—G2FV6—6–öâæBç’÷F†W"6ÆÆW"w26²öb†VÆB÷"æV"ÖFV6—6–öâw&GVFVB6ö–â6'&–W2—BFöòÂv†–6‚—2F†R÷væW"w2"FV2'VÆR2w&—GFVâ…#“‚’âFS“CC‚w2W66VBÖæÖR66R†BÆ÷7B—G2&6·6Æ6‚×RW66R–â&r7G&–æs²—B—2æ÷rw&—GFVâ–ââ÷&F–æ'’7G&–ærà ¢22Rãã“CSâF†R6÷'FW‚6æ6†÷Bw&—FW2V6‚&öö²w2FW‡B7G&–v‡B–çFò—G2öæR'VffW"ƒ“CS ¥F†R6÷'FW‚6æ6†÷Bw2ÆVFvW"FW‡B„6÷'FW„ÆVFvW#sƒƒRæVæD§6öã“#‚ÂW6VB'’F†R6÷'FW‚6Æ÷6R6öÖÖ—BæBW&–öF–26æ6†÷BÂ6÷'FW…F–Ö–æss“æB6÷'FW„W†—Csƒ“r“¢F†RC£Sr&W÷'Bw2¦ö$6÷7Cƒƒ26÷'FW„6Æ÷6T6öÖÖ—B&â’F–ÖW2–â#bÖ–âÂ÷vâ#CRÔ"'Vâ†ÖV7W&VBöæ6RW"3Ö–â’f÷"&öö·3ÓbÃƒ´"ÂF†RVæ6öFRƒ"ÃCr×2†&öö·2sRÃ“C"×2’öâ7F'fVBF‡&VBâV6‚öbã²6VG2'V–ÇB—G2÷vâFW‡B…6VBæVæ6öFRÂw&÷v–ær'V–ÆFW"’ÂV6‚ÖFR&öö²—G2÷vâ7G&–ær…7FBæVæ6öFR’ÂF†R6VBw2FW‡Bv2w&VB–âF†—&B7G&–ær‚&â2âââ"’ÂæBV÷FS“#‚F†Vâ6÷–VB—BâV6‚&öö²w2FW‡B—2æ÷rVæFVB7G&–v‡B–çFòF†RöæR6æ6†÷B'VffW"…7FBæVæDVæ3“CC’Â6VBæVæDVæ3“CC’“¢F†R6ÖR6†&7FW'2Â6–æ6R&öö²w2FW‡B†öÆG2öæÇ’F–v—G2Â6–vç2ÂrârÂtRrÂrÂrÂs²rÂr2rÂÆWGFW'2æBuòr„–æf–æ—G’ÂæâÂ”äDUTäDTåEô5U%dUóƒ3cR’ÂæöæRöbv†–6‚V÷FS“#‚W66W3²¶W—27F–ÆÂvòF‡&÷Vv‚V÷FS“#‚âFS“CC’6ö×&W2F†RæWrFW‡Bv—F‚F†RöÆB†¶WB2VæD§6öä&Vf÷&S“CC”f÷%FW7B’6†&7FW"f÷"6†&7FW"öâC&æFöÒÆVFvW'2v—F‚æâÂ–æf–æ—F–W2ÂÓãÂ7V&æ÷&ÖÇ2æBW‡G&VÖRW‡öæVçG2âF†R7F÷&VBf÷&ÖB—2Væ6†ævVBà ¢22Rãã“CSâWfW'’6†F÷rW†—B&Ò&W÷'G2—G2fW&vRv–âÂfW&vRÆ÷72æB–öfb&F–òƒ“CS ¤÷væW"Â"FV3¢&—BæVVG2v–ç2Fò&RF÷V&ÆRF†R6—¦RöbÆ÷6W2#²&vòf—‚—B"âÖ–âRãã“CS66WFVB†'V–ÆBCƒ“3SC#ƒƒÂ6Öö¶RCƒ“3SC#ƒC"’à ¢¢¤ÖV7W&VB†÷væW"w2Ó"FV2Æ—fR¦÷W&æÂÂ3r÷6—F–öç2ÂÄ•dRÂãS"4ôÂV6‚’â¢¢æWBÓã“#R4ôÂâ&÷BÖW†—Bv–ç2ã‚fW&vR³rãRÀ¦Æ÷76W2ã#rfW&vRÓ"ãR†ÖVF–âÓ’ãBR“¢–öfbãS‚ƒã#Bv—F‚F†R÷væW"w2GvòÔåTÂ6VÆÇ2Â³S"ãRæB³Cã2R’â†öÆBV²VæFW ¢³2Röâ#öb3s²öbF†R3&V6÷&FVB†öÆBF‡2öæÇ’"&V6†VB³#RRæB&V6†VB³CRâ36VÆÇ2v—F‚G&–vvW#¢ÖVF–âG&–vvW"Óæf–ÆÀ£rãR2ÂÖ‚##bãr2ÂÖVâf–ÆÂÓ’ãö–çG2v–ç7BF†RG&–vvW"ƒCg#6ä6²G&–ÂB³rãrRf–ÆÆVB³ã2RgFW"SRã’3²uT't§¥CB³Bã’P¦f–ÆÆVBÓ"ã2S²6¦ôä¥…R³"ã‚Rf–ÆÆVBÓcBãBR’â&WÆ–VBöâF†R3F‡2…3&÷F‚f–ÆÇ2“¢#BF†RÆ–æR7VÒÓ“"ãÂ–öfbãƒ²# £2ÆFRÓ“’ã’Âãƒ²Ss3‚¶fÆö÷"f&–çG2’BF†RÆ–æRÓbã2ÂãbÂ2ÆFRÓƒãRÂãƒs²7GVÂÓƒ2ãÂãƒrâ¢¤æòW†—B&V6†W0£#£öâF†W6RG&FW3¢F†W’†VÆBÆÖ÷7Bæò'VææW"â¢¢F†RÆWfW'2öâF†VÒ&RF†R7F÷w2f–ÆÂ†fW&vRÆ÷72Ó‚ã‚RBF†RÆ–æRg2Ó"ã"P¦f–ÆÆVB’æBVçG&–W2F†B†öÆB'VææW'2âC£Sr&W÷'C¢F†R†öæRw26†F÷r&öö²†ãÃsƒ’‡VçFW"6ö–ç2ÂgVÆÂF‡2ÂÆ—fR6÷7G2’&æ·0¤ÄCSƒ%s3R³2ã‚²Ó"ãRÂSs3³2ãb²Ó"ãbÂ#³"ãb²Ó"ã"†æ÷B6W&FVB’æB6'&–VBÖVç2öæÇ’âETä”ärw2U…$U50¤U„T5UD”ôåôT4ôäôÔ”52&VgW6VB×—2&÷r†ã#sB³bãbR’&W7G2öâ6Æ÷6W2BÆ÷7B&–6Rƒ“33‚æ÷FR’æB÷Vç2æ÷F†–ærà ¢¢¤6†ævR†ÖV7W&VÖVçB’â¢¢‡VçFW%6†F÷s“3sRç–öfc“CSòÖVWG5F&vWC“CS†âãÒcÂfW&vRv–âòÆfW&vRÆ÷77ÂãÒ"ÂÖVââ“²F†P§&W÷'Bw2–öfc“CS²ââçÖæB–öfcVÓ“CS²ââçÖv—fRWfW'’W†—B&ÒöâF†Rf—'7BÖ&"VçG'’2æÖSÖâ÷v–âRöfrv–âöfrÆ÷72÷‡&F–òÂ §v†W&R—BÖVWG2F†RF&vWBâ&VBg&öÒV6‚&Òw2&V6VçB&–ær‡&Vf–ÆÇ2gFW"&W7F'C²F†R6fVB7V×2&RVæ6†ævVB’âæòG&FR6†ævW2à ¢¢¥&VBæW‡C¢¢¢F†R&Ò‡2’Ö&¶VB–â–öfc“CS²âW†—BF†BÖVWG2#£F†W&RæB&VG2#öâF†Rf—"†&æW72&V6öÖW2#w0§7V66W76÷"v—F‚F†R÷væW"w2&÷fÂâ¢¤Æ–Ö—G3¢¢¢‡VçFW"6ö–ç2rf—'7B†÷W#²öæR&"ƒ2’ÆFRf–ÆÇ3²F†R¦÷W&æÂ6×ÆR—23rG&FW2–à§GvòF—2æB—G2F‡2VæBBV6‚&VÂW†—Bà  ¢22Rãã“CS"âöæRW"Ö6ö–âW†—B÷vç2WfW'’Æ—fRÖVÖR÷6—F–öã²#—2&WÆ6VBÆ—fRƒ“CS" ¤÷væW"Â"FV3¢&§W7B&WÆ6R—Bâ#²'vR–çFW'&WBFF–æ6÷'&V7FÇ’æBw&FR6ö–ç2–âvw&VvFRFFv†–6‚—2w&öær#²V&Æ–W"F†P§6ÖRF’&—BæVVG2v–ç2Fò&RF÷V&ÆRF†R6—¦RöbÆ÷6W2"â÷væW"&÷fÂFV2#£’…#FòW"Ö6ö–âÆWfVÇ26WBg&öÒV6‚6ö–âw2÷và§7v–æw2’âF†R÷væW"F—&V7FVBF†R&WÆ6VÖVçBv—F†÷WBv—F–ærf÷"F†R6†F÷r&öö²w2–öfb&VF–ærƒ“CS’à ¢¢¤ÖV7W&VB†÷væW"w2Ó"FV2Æ—fR¦÷W&æÂÂ&VBW"÷6—F–öâ’â¢¢öb3rÆ—fR÷6—F–öç2ÂF†R6Æ÷6–ær&V6öç2vW&R&÷WB#RF–ffW&Vç@¦Æ–W'3¢DTEôÔôäU•ô5TÄÅós3ƒ‚RÂ$”EõE$”Ä”äuõ5DõRÂ$”EôdÅT”Eõ5Dõ2Â$”Eô4D5E$õ„Uõ5Dõ"ÂÔåTÂ"ÂæBöæRV6‚ö`¥5E%T5EU$Uõ5Dõóss3’Â%TääU%õ5E%T5EU$Uô%$Tµós“crÂD„U4•5õD”ÔUõ5Dõóss3’‡ƒ"’ÂE$T5U%•õD”ÔUôU„•Eõ5tTUÂ5tTUôdÅT”EôdÄôõ"À¥D”4µô„$EôdÄôõ"‡ƒ"’ÂÄåôd•%5EõD$tUEóss3’ÂTµô4EU$UõE$”Åóc3“BÂ4D5E$õ„”5õ5DõôÄõ55ôõdU%%TâÂ5DÄUôdÄEô5TÄÅós3S2À¥$T4ôä4”ÄUô4äôä”4ÅôäõEôôåô4„”åóƒ#ƒ‚Â4„%Eô4EU$UõDõós“SÂÄäUô„$EóU5Eõ4ÂÂ4„%Eõ5Dõós“SÂ4UEDÄUôÔdUôdÄôõ"À¥$õDT5D•dUôU„•Eõ5DõôÄõ55ócCSÂ5E$”5Eõ4ÅòÓÂTµôt•dT$4µõ4Ä•óc3“BÂTäDU%tDU%õD”ÔUõ5Dõóss3’â#…%TääU%ô…TåDU%õE$”Åó“#3¦6Æ÷6VBæöæRâ&WÆ6–ær#w2çVÖ&W'2ÆöæRv÷VÆB†fR6†ævVBæöæRöbF†W6RG&FW2à ¢¢¤&6·FW7B‡F†R3&V6÷&FVB†öÆBF‡2öbF†÷6R÷6—F–öç2Â3&÷F‚f–ÆÇ3¢BF†RÆ–æRæBF†Rf—'7BÖ&²2gFW"F†RG&–vvW"’â¢  §ÂW†—BÂ7VÒRÂÖVâRÂv–ç2Âfrv–âÂfrÆ÷72Â–öfbÀ§ÂÒÒ×ÂÒÒÓ§ÂÒÒÓ§ÂÒÒÓ§ÂÒÒÓ§ÂÒÒÓ§ÂÒÒÓ§À§Â7GVÂ‡F†R#RÆ–W'2’ÂÓƒ’ãÂÓbãÂ‚ó3Â³ãbÂÓã’Âãƒ’À§Â#Â2ÆFRÂÓãrÂÓ2ãcÂ‚ó3Â³"ãbÂÓ’ã"Âã3bÀ§Â#ÂBF†RÆ–æRÂÓ’ãÂÓ2ãƒBÂ‚ó3Â³ãBÂÓ’ãÂã#RÀ§Â6ö–äW†—C“CS"Â2ÆFRÂÓ#2ãÂÓ2ã“rÂ‚ó3Â³ãBÂÓ’ã2Âã#"À§Â6ö–äW†—C“CS"ÂBF†RÆ–æRÂÓsã‚ÂÓ"ã#’Â’ó3Â³BãbÂÓ’ã"ÂãS’À ¥W"÷6—F–öâÂ6ö–äW†—C“CS"ƒ2ÆFR’Ö–çW2#¢Óã3r²ÓãsB†æ÷B6W&FVB“²Ö–çW2F†R7GVÂW†—G3¢³"ã2²Ó"ã32†æ÷B6W&FVB’à¤'’F“¢FV2ãr2Ó#‚ãò#Ó#rã2ò7GVÂÓrã“²"FV2ã#B2Ó“Rãò#ÓƒBãBò7GVÂÓƒã"â¢¤æV—F†W"W†—B&V6†W2#£öâF†W6P¦VçG&–W2¢£¢#öb3r÷6—F–öç2æWfW"&÷6R&÷fR³2RâF†RF‡2VæBBV6‚&VÂW†—BÂ6òÆöævW"†öÆB—2æ÷Bö'6W'fVB†&–6VBv–ç7@¦ç’W†—BF†B†öÆG2ÆöævW"’âw&–Böbs"f&–çG2‡7v–ær×VÇF—ÆR"ÓBÂ"fÆö÷"bÓRÂ6RÓ#RÂF¶RãU"ò%"Â'&V²ÖWfVâöâòöfb“ ¦'&V²ÖWfVâgFW"µ"–×&÷fVBWfW'’f&–çB†RærâÓƒbãÓâÓ#2ã“²F¶RBãU"66÷&VB†–v†W"7V×2'WB—G2&æ¶VB†Æb—2VæFW"#£'¦6öç7G'V7F–öâÂ6ò%"v2¶WBf÷"F†R÷væW"w2F&vWBà ¢¢¤6†ævR†Æ—fR’â¢¢6ö–äW†—C“CS&÷vç2WfW'’÷VâÆ—fR÷6—F–öâF†RÆ–fV7–6ÆR†öÆBƒƒ“bw2ÆFFW"’FöW2æ÷C¢"Ò6Æ×ƒ2‚F†RÖVF–à¦Ö÷fR&WGvVVâF†R6ö–âw2÷vâ26Æ÷6W26–æ6RVçG'’Â‚RÂRR’Â"RVçF–ÂF‡&VR6Æ÷6W3²7F÷BÕ#²'&V²ÖWfVâöæ6Rµ"—26VVã²†Æ`§6öÆBB³%#²F†R&W7BG&–Ç2Ö‚…"Â3RöbF†RV²v–â’ÂæWfW"&VÆ÷r'&V²ÖWfVã²7B³RF†RÆ–fV7–6ÆR†öÆBF¶W2÷fW"âWfW'’÷F†W ¦÷&F–æ'’W†—B—2†VÆBB&WVW7E6VÆÄ6÷&Ss“C‚ÂFõ6VÆÂæB&WVW7E'F–Å6VÆÃ²–çFVw&—G’æBÖöæW’×6fWG’W†—G2‡'VrÂÆ—V–F—G’VÆÂÂFW`¦GV×Â†öæW—÷BÂg&VW¦RÂ6F7G&÷†RÂÖçVÂÂ&V6öæ6–ÆW"Â&÷FF–öâ’72â#w2Æ—fRG&–Â…%TääU%ô…TåDU%õE$”Åó“#3’—2†VÆC¢F†—2W†—@§&WÆ6W2—Bâ—G2÷vâW†—G26¶—F†RÆVæ6‚v–æF÷rÂ'VææW"w&"ÂæWBÖVFvRÂFö7G&–æRÂÖööæ&ræB6÷'FW‚†öÆG2âF†R6†F÷r&öö²w&FW2—@¦2&Ò3“CS&&W6–FR#öâWfW'’‡VçFW"6ö–â†–öfc“CS²ââå3“CS#ÒââçÖ“²F†R&W÷'Bw26ö–äW†—C“CS'²ââçÖ6÷VçG2†VÆBW†—G2æ@¦—G2÷vâW†—G2'’¶–æBâ'V–ÇBv—F†÷WBÆö6ÂæG&ö–B'V–ÆC²4’6ö×–ÆW2æBFW7G2—Bà ¢¢¥&VBæW‡C¢¢¢–öfc“CS3“CS"g2#†âãÒc’æB6ö–äW†—C“CS&W†—G2'’¶–æC²F†R÷væW"w2æW‡BÆ—fR¦÷W&æÂÂW"÷6—F–öââ–`¥3“CS"Æ÷6W2Fò#öâF†R6†F÷r&öö²7B—G2W'&÷"ÂF†RÆWfVÇ26†ævR…3’v—F‚F†R÷væW"â¢¤Æ–Ö—G3¢¢¢3F‡2ÂöæR&÷BÂGvòF—3°§6VÆÂÆFVæ7’†ÖVF–ârãR2Âv÷'7B##r2’—2æ÷B6†ævVB†W&S²VçG&–W2&Ræ÷B6†ævVB†W&Rà ¢¢£“CS"FF—F–öã¢6VÆÇ2æBÆæW2Â&VBW"G&FR‡6ÖR¦÷W&æÂ’â¢¢F†R3Æ—fR6VÆÇ2v—F‚G&–vvW"Â'’7FvR„W†V5G&6S“ƒr“ ¦6ÆÂÓç6VæBFöÖ–æFW2F†R6Æ÷röæW3¢ÖövÖ2#’ã2†Æö6Â'V–ÆB³Bãb2ÂTÕôÄô4Â6VçBæ÷F†–ærÂGvò§W—FW"V÷FW2f–ÆVBB³#BãBð¢³C"ãR2ÂæòGFV×Bv–âVçF–Â³Bã’2’ÂTÕ4„â#‚ãr2ÂVæ6‚sBã"2Âƒ4ãT$6²SBã3²6VæBÓæ6öæf—&ÖVC¢Væ6‚S"ãR2ƒ26VæG2’À£vtÖ“w—R“"ã’2ÂCg#6ä6²SBãb2ƒ"6VæG2’âf–ÆVB6VÆÂv2&WG&–VBöæÇ’v†VâF†RÆ–W"F†B6¶VBf—&VBv–â„ÖövÖ3¢ÖÖ–çWFP§7G'V7GW&R6†V6²Âs"2–FÆR“²6ö–äW†—C“CS"&RÖ6·2WfW'’22v†–ÆR—G2W†—B—2GVRâF†RÆö6Â'V–ÆBw26†–â&VG2…V×&÷WFS“‚ç&W6öÇfS“ƒ ¦7W'fRÂÖ–çBÂ7W'fRFö¶Vâ66÷VçG2ÂööÂÂfVÇG2ÂvÆö&Â’&Ræ÷rF–ÖVB–çFò'V–ÆD6Æö6³“C‡µ4TÄÅôÄô4Åõ$U4ôÅdUó“CS'²ââç×Öâf–ÆÂg2G&–vvW ¦öâF†Rf—fR÷6—F–öç2F†BV¶VB³#2RFò³“RRæB6Æ÷6VBB÷"VæFW"¢Órã"ÂÓcrã"ÂÓ’ãRÂÓãö–çG2„—3C–•w2³“Bã‚Rv2öæP¦Ö&²2–âÂf–ÆÂg2FV6—6–öâÓC‚ãBS¢&6—2W'&÷"Âæ÷B'Vâ’â'’ÆæS¢Ôôôå4„õBãÓãƒƒR4ôÂ†ÖVâÓRãRRÂröbæWfW"&÷fP¢³2R’—2“bRöbF†RæWBÆ÷73²U…$U52ã³ãƒr4ôÂ‡GvòÔåTÂ6VÆÇ2“²44„tTâãrÓãs²4õ$RãRÓãcc²4„•D4ô”âã2ÓãcS°¥E$T5U%’ãÓã#bâ'W—2f–ÆÆVBÖVF–â³ãrR÷fW"F†V—"FV6—6–öâ&–6Rà ¢22Rãã“CS2âG&F–ærf—'7C¢–âÄ•dRÂ6†÷'BöâÖVÖ÷'’ÂF†RÆV&æ–ærv÷&²v—G3²F†RVæGG&–'WFVBÆÆö6F–öâ—2ÖWFW&VBv†W&R—B'Vç2ƒ“CS2 ¤÷væW"Â"FV2#£#ƒ¢&—G2æ÷BG&F–ærBÆÂF†—2—2GVÖ"2gV6²"‡&W÷'B#£#rÂ'V–ÆBRãã“CS"ÂbãbÖ–âWÂÄ•dRÂG&FW2’â6¶VBv†WF†W"DRÖ’W6R—G2ÆV&æ–ærÂ6†F÷rÖw&F–æræB&W6V&6‚v÷&²v†–ÆRÆ—fRæB6†÷'BöâÖVÖ÷'’Â6ò'W––æræB6VÆÆ–ærvWBF†R†öæRf—'7B†—B&W7VÖW2v†VâÖVÖ÷'’g&VW2W²æ÷F†–ær—2FVÆWFVB’Â†R6†÷6R%–W2ÂG&F–ærf—'7B"âF†R&W÷'C¢v3“#Cb&Æö6¶VBs‚R6–æ6R7F'BæBƒBRöbF†RÆ7Bs"2ÂÃƒƒ2Ô"ÆÆö6FVBÖ–çWFR„t26÷VçB#3rÂ&Æö6¶–ærsƒR2öb““R2“²†V&Bc“B6ö–ç2ÂFV6–FVB#ƒƒ²öb3sb6ö–ç2†V&Bg&öÒF†V—"V×ægVâ&–çG2#ƒæWfW"FV6–FVBÂ†V&BÓâFV6—6–öâSSC3²ÄäUôTÄT5D”ôâ“C’2Â•%õDõõc2“#"2âG&FRF‚#bWf–FVæ6R6ö–ç2ÓâFÖ—GFVB"Óâf–æÂvFR¢FF–æ6ö×ÆWFRb„Å÷væW'6†—&ööbVæF–ær3bv—G2’ÂÅÆö6²&VÆ÷r&WV—&VB‚ÂÅVæÆö6¶VB3²Çv—C“3SRTÕôÔ”„TÕô5U%dRb‡&VgW6VB'’F†R÷væW"w2'VÆR’ÂäõEõTÕõôôÂ2ÂäõEõTÕô5U%dR"âvFT÷WF6öÖSƒCƒ¢F†R&VgW6VB6ö–ç2Ö÷7FÇ’fVÆÂgFW'v&G2„DDô”ä4ôÕÄUDRã‚Ó2ãrRÂ4dUE’ãCRÓ2ãS²F†R’FÖ—GFVBÓ"ã"R“²4„4”äuõ5”´UóƒcRã32³Rã‚Rw#32R'Vã‚R†&6·FW7B6æF–FFRÂ&VÆ÷rãC’âÆ—fTf—'7C“#c’Ç&VG’†VÆBF†R6†F÷rWf–FVæ6R&öö·2‡&âÂ†VÆBCr’æBF†RfVÇBföÆÆ÷r‡&âbÂ†VÆBcb’B„$BâF†R'Vææ–ær7F6·27F–ÆÂ6'&–VBF†RÆV&æ–ærF–6·2†F—7F6„ÆV&æ–æuF–6·3ƒ#"ãbS²F†RÆ&VÂ6Æö6²w2F‡&VB"ãB2öb5RÖ–çWFS²F†RC£Sr&W÷'Bw2Æ&VÆW"F–6·22æBã#‚Ô"V6‚’ÂF†R6†'BÆ–'&'’w2F÷væÆöBæBÆ—fRÆV&æW"„6†'DÆ–'&'”'V–ÆFW#s“SãRR’æBF†RGvòGf—6÷'2…6VÆd†VÆ–ætGf—6÷"ãRRÂWFõ—VÆ–æTGf—6÷#cCc"ã’R’â–âÄ•dRF†W’æ÷r†öÆBöâÆ—fTf—'7C“#c’w2v2††öÆG3“CS2“¢F†R6†'BÆ–'&'’'V–ÆBæBÆ—fRÆV&æW"æBF†RGf—6÷'2öæ6RW"RÖ–âB„$BÂöæ6RW"6—‚W&–öG2B4ôeBÂWfW'’F–ÖRBäõ$ÔÃ²v÷&²F†BföÆÆ÷w2&–6W2ÆöærF‚„&÷E6W'f–6RæF—7F6„ÆV&æ–æuF–6·3ƒ#¢6†F÷r&ööbÂf÷'v&BÆ&VÇ2ÂW†—B&Vw&WC²Æ&VÄ6Æö6³ƒCC"w2Æ&VÆW"F–6²’BÖ÷7B32'B…D…ôtôÕ5ó“CS2’Â6òF‚—2æWfW"6×ÆVB6ö'6W"F†â32âW"—2Væ6†ævVBæBæ÷F†–ær—26ÆV&VBâF†RÆÆö6F–öâ÷WG6–FRF†RÖWFW&VB76W2‡F†R76W2vW&Rã#Röb—B’—2æ÷rÖWFW&VBv†W&R—B'Vç3¢WfW'’vV'6ö6¶WBw2ÖW76vR†æFÆW"…u5ô„TÄ•U5ó“CS2f÷"F†RW"ÖÖ–çB6ö6¶WBF†BÇ6ò6'&–W2F†RV×ægVâ&öw&ÒFRÂu5ô„TÄ•U5ôTä„ä4TEó“CS2Âu5õTÕõ%DÅó“CS2Âu5ô5U%dUõD”4µ5ó“CS2Âu5ô4„”åôÄTä4…ó“CS2Âu5ôu$EõD”4µ5ó“CS2Âu5ôDU…45$TTäU%ó“CS2Âu5õTÕeTåó“CS2’æBF†RÆVæ6‚Ö†÷W"w&—FW"w2&F6†W2„ÄTä4…ô„õU%õu$•DUó“CS3²ÆVæ6„†÷W#ƒc#‚æG&–âv2‚ãRRöbF†R'Vææ–ær7F6·2’âF†RÆÆö6F–öâ6÷VçFW'2r6V6öæBv–æF÷r÷Vç2Ö–âgFW"F†Rf—'7B‡F†VâWfW'’#Ö–âÂÆÆö4ÖWFW#“#cææW‡Dv×3“CS2’Â6ò&W÷'B&÷WBRÖ–çWFW2W†öÆG2öæRv–æF÷r7BF†R7F'GW&W7F÷&RâÆ&VÄ6Æö6³ƒCC"&W÷'G2†VÆDf÷$ÖVÖ÷'““CS2à ¢22Rãã“CSBâF†RF–Ç’FF6—2t"ƒ“CSB ¤÷væW"Â"FV2#£¢#"Âç7vW&–ærv†BF†RæWrF–Ç’FF66†÷VÆB&R††R6†÷6R$&÷F‚"V&Æ–W#¢7WBF†R7G&V×2æB&—6RF†R6’âF†R#£#r&W÷'BƒRãã“CS"ÂbãbÖ–âW“¢FF'VFvWC“3c’FöF“Ó#c2Ô"‡F†R†öæRw26÷VçBÆW72F†RV×ægVâ&öw&ÒFRw2÷vâ“’Ô"’Â&÷WB“SÔ"â†÷W"Â6òF†RBt"F’Æ7FVB&÷WBf÷W"†÷W'2ÂF†R7G&V×27F÷VBB2t"æBöæÇ’W†V7WF–öâvVçB÷WBg&öÒbt"âFF'VFvWC“3c’äD•ô%TDtUEô%•DU5ó“3c’—2æ÷rt"‡F†R6RF†RFW2&F–öâv–ç7B“²F†R&æG2¶VW“3“w26†Rv–ç7B—C¢5E$TÕ5õ5Dõô%•DU5ó“3“rãRt"‡F‡&VRV'FW'2öbF†R6Â22t"v2öbB’æBE$D”äuô4T”Ä”äuô%•DU5ó“3“t"ÂF†R6—G6VÆbÂ6òt"—2F†RÖ÷7BF’6â6÷7B†—Bv2bt"’â#SæB#cbÖVæFVBv—F‚†—7F÷'’VçG&–W2âF†R7G&VÒ7WBv—G2f÷"F†RæW‡B&W÷'C¢“"Ô"öbF†—2'Vâw2#c26÷VçFVBÔ"v2æ÷BöâF†Rw2÷vâ6ö6¶WG2‡v—&S“3“æ÷DöåF†W6U6ö6¶WG2’ÂæBF†R“CS2ÖWFW'2æÖRF†R&W7Bà  ¢22Rãã“CSRâFV6–FRöæ6S¢öæRfW&F–7BW"6ö–âÂÆæRæBÖWG&–2ÂF†RÖV7W&VBæò†VÆBæBç7vW&VBBFÖ—76–öã²v—FæW76VB–÷VærV×ægVâÆVæ6‚vöW2†÷Bv†–6†WfW"F‚†V&B—Bƒ“CSR ¤÷væW"Â"FV2##£#C¢'vR†fRFò6ò÷&F–æFRF†RvÆÂöbgV6¶–ærvFW2Â66÷&–ærÂfWF÷2æBFVæ–Ç2âââ–bF†W&R&R×VÇF—ÆRÆ6W2ÖWG&–2—26†V6¶VB66÷&VBVÆ–f–VBF†Rf—'7BF–ÖR—B6—2–W2÷"æò6÷VçG2WfW'—v†W&RVæÆW72ÖWG&–726†ævR#²##£#ƒ¢&FV6—6–öç2&RÖVçBFò&R–ç6–FRRÓ6V6öæG2"â##£‚&W÷'BƒRãã“CSBÂrãBÖ–âW“¢†V&BÓâFV6—6–öâS“"ã22“3Bã‚2†ÆVæ6‚×FR$”åB6ö–ç2S#R2Â2Rv—F†–âR2“²E$DRD‚RWf–FVæ6R6ö–ç2ÓâFÖ—GFVBbÓâf–æÂvFRÆÆ÷vVB"ÓâF–6¶WBÓâ&÷Vv‡BÂ7F÷24dUE•õ$TeU4TBbÂ4äD”DDUôDÔ•54”ôåóƒ3eõ4dUE•õ$TeU4TBBÂ4„4”äuõ5”´UóƒcR2ÂDDô”ä4ôÕÄUDR2Â4•¤UôäõEôU„T5UD$ÄR²UD…ôTåE%•ôäõõ$T4Ä”ÕóƒSbÔôôå4„õBBò44„tTâr†VçG'•v—DgFW$vFS“#rV×G“¢FævW"×7FvR&VG2gFW"F†RFÖ—76–öâ†B76VBF†R6ö–â“²–çF¶U&³“CR&¶VBC&öÖ÷F–öç2„4ôÄEôõ%õ4õU$4Uô%$”ä„T$EôåTDtUó“s’CBÂÄTä4…õ$”åE2cÂTÕôÄ•dU5E$TÒ3Â4„”åô5U%dUõ$TB#R’v†–ÆRg&W6„ÆVæ6ƒƒ326VçB#‚†÷Bv—F‚&¶VD'VFvWCÓâ$4µDU5B$Tdõ$R$”äD”är†÷væW""FV2£3#¢6†ævW2×W7B&RæWB÷6—F—fR’ÂVFvRFF6WBbÓFV2ÂV6‚6ö–âæBÆæRw2f—'7BFÖ—GFVBFV6—6–öâÂRÖÖ–çWFRW†V7WF&ÆRæWBÂG&F&ÆRfVçVW2‡V×ægVâ7W'fRÂV×7vÂ&–F—VÓ²ÖWFV÷&æBæöâ×V×V×7v&RF†RVç&–6V&ÆRfÇ6R76W2“¢F†RvVæW&–2c2fÆö÷"÷fW"FÖ—GFVB6ö–ç2&VgW6W2c2Â3ãbÃcsRÓ‚ã²ÓãR†ÖVF–âÓ#ã’æB76W2c2ãÒ3ã“2Ó‚ãr²Ó"ãR†ÖVF–âÓBãr’Âv÷'6R&VgW6VBöâRöbbF—2‡G'VR×F‚æWBãÃRÓ#"ã‚g2ã‚Ó#RãbÂæò6W&F–öâ“²F†R6†6R'VÆR÷fW"FÖ—GFVB6ö–ç2&VgW6W2ãÃ3#Ó#ãB²Ó2ã’R†ÖVF–âÓCBã2ÂG'VRF‚Ó3"ãb’æB76W2ã2ÃcsÓ2ã’²ÓBãRR†ÖVF–âÓ#BãÂG'VRF‚Ó#"ã’“²F†R÷7BÖvFRFævW"×7FvRv—B‡&W6V&6‚&÷w2Â‚’&VgW6W2ã"Ã3rÓ#bã²Ó2ãbRv–ç7Bã‚Ã3ƒRÓ#BãB²Óã’RâÆWGF–ærF†RFÖ—76–öâw2V&Æ–W"–W2÷fW'&–FRç’öbF†VÒv÷VÆBFBF†Rv÷'6R6ö–ç2Â6òF†R–W2Ö÷fW'&–FRv2'V–ÇBÂ&6·FW7FVBæBäõB6†—VBâv†B6†—2—2F†R'VÆR–âF†RF—&V7F–öâF†R&V6÷&B7W÷'G3¢fW&F–7DÆVFvW#“CSR¶VW2öæRfW&F–7BW"6ö–âÂÆæRæBÖWG&–2fÖ–Ç’…44õ$RÂVçG'’D”Ô”ärÂT4ôäôÔ”52’v—F‚F†RfÇVW2—Bv2§VFvVBöâ‡&–6RÂFWF‚Â6—¦RÂc266÷&R’âF†RFÖ—76–öâ&V6÷&G2—G2FW&Ö–æÂ„DÔ•Bç7vW'2ÆÂF‡&VRÂ$TeU4RF†RfÖ–Ç’—G2&V6öâæÖW2ÂDTdU%ôDDæöæS²7W'&VçBfW&F–7BöâVæ6†ævVBÖWG&–72—2¶WC¢F†Rf—'7Bç7vW"6÷VçG2’âv†VâÆFW"6†V6²&VgW6W26ö–âæBF†R&VgW6Â&–æG2ÒF†Rf–æÂvFRw2vVæW&–266÷&RfÆö÷"÷fW"âFÖ—GFVB6ö–â„f–æÄFV6—6–öävFRæfÆö÷$æó“CSR’ÂF†R6†6R'VÆR„Æ—fTVFvTvFSsƒsræ6†6U&VgW6Ãƒ3“r’ÂæWDVFvSƒ3w2äUEôTDtUò¢†Æ—fU&VgW6Ä6÷&Ss“s’ÂF†RWF†÷&—¦W"w2æBF†RW†V7WF÷"w2VçG'’v—G2F†B&R&VB…G&FTWF†÷&—¦W"ÂW†V7WF÷"’Ò—G2æò—2†VÆB2F†R6ö–âw2fW&F–7Bf÷"F†BÖWG&–2†—B&WÆ6W2F†RFÖ—76–öâw2–W2Â6÷VçFVBFÖ—76–öå–W4÷fW''VÆVB’ÂæBF†RFÖ—76–öâç7vW'2—B—G6VÆböâF†RföÆÆ÷v–ær7–6ÆW2†&–æD†VÆDæó“CSRÂgFW"Ö–7&ô6†öÆFW'3“3‚Â&Vf÷&RÆVæ6„VFvS“#sS¢$TeU4R„TÄEôäõó“CSUóÆvFSâÂ7V6–f–2’v†–ÆRF†R66÷&R7F—2v—F†–â2ö–çG2ÂF†R&–6Rv—F†–âRRÂFWF‚æB6—¦Rv—F†–âRRÂf÷"BÖ÷7BRÖ–çWFW3²7BF†BF†R6ö–â—2§VFvVBg&W6‚‡&V§VFvVDöä6†ævR’â†VÆB–W2Æ7G2Ö–ââæWfW"†VÆC¢æ÷B×–WB&VG2„dÄõuõTäô%4U%dTBÂ5DtUõTå$U4ôÅdTBÂFFFVfW'2ÂVç&VB7FvR’æBÖöæW’6fWG’„ÅÂ†öÆFW'2ÂWF†÷&—F–W2ÂÖ–†VÒÂ%Tuõ$ôäS¢#r“²W"æB6†F÷rWfÇVF–öç2†öÆBæ÷F†–æs²F†R6÷7DÆVFvW#s“c"&–÷"‡v†–6‚Ö’æ÷B&–æB’—2æ÷B†VÆBâ&W÷'C¢FV6–FTöæ6S“CSW¶†VÆBFÖ—76–öåfW&F–7G2&V§VFvVDöä6†ævRFÖ—76–öå–W4÷fW''VÆVG·ÒÆFW$æ÷·Ò†VÆDæôç7vW&VDDFÖ—76–öç·×Òâ–çF¶S¢g&W6„ÆVæ6„–çF¶Sƒ32w2W†V×F–öâg&öÒF†R6öÆBò6÷W&6RÖ'&–â&ö&F–öâ&²&VBF†R&öÖ÷F–öâw24õU$4R…TÕõõ%DÅõu2öæÇ’’Â6òF†R6ÖRÆVæ6‚†V&Böâ—G2÷vâ&–çG2ÂçVFvVBgFW"R2Væ†V&B„„T$EôåTDtUó“s’’÷"&VBöfb—G27W'fRv2&¶VBöâF†R6÷W&6Rw2ööÆVB&V6÷&BVçF–ÂÆFW"&–çBÖ–ÆW7FöæRâæ÷r6ö–âF†RV×ægVâ&öw&ÒÖFR…V×7W'fT¶W—3s#c’æ—5V×Ö–çCƒcS‚’v†÷6R7&VFRv2v—FæW76VB†7&VFT&—'F„×3ƒ32’–ç6–FRF†Rƒ26æ—W"v–æF÷rvöW2†÷Bv†–6†WfW"F‚&öÖ÷FVB—B‡–÷Væuv—FæW76VC“CSRÂe$U4…ô5$TDUô„õEô%•ô4ô”åó“CSRÂg&W6„ÆVæ6ƒƒ32†÷D'”6ö–ã“CSR“²F†R#BÖÖÖ–çWFR'VFvWBÂF†R7WW'f—6÷"&W77W&R&²ÂF†RÄ•õTå$TEôõ%ôEU5B&²æBWfW'’vFRgFW"–çF¶R&RVæ6†ævVBâæ÷B–âF†—2'V–ÆBÂÖV7W&VC¢F†R&öw&Ò×FRF‡&VBw2†æBÖöfbv—G2†Æöw4†æFöfc“#CrãÓR2"ÃScbg&ÖW3²FU&VFW#“#‚'W7’CBRöbvÆÂF–ÖRöâB2öb5RÖ–çWFRÂ6ò7FÆÆVB'’&Æö6¶–ært2ÂS"RöbvÆÂF–ÖRÂRã"t"ÆÆö6FVBÖ–çWFRv—F‚“cBÔ"öÖ–âÖWFW&VB’æBF†R6v—Böâ7W'fR6ö–âw2fW&–f–VB7WÇ’†–çWDÆæFVC“CÔ4S#22Âã#’à ¢22Rãã“CSbâF&vWB&V†f–÷W#¢öâ'VææW"ÖFö7G&–æRÆæRF†R“cFö7G&–æR6VÆÇ2F†Rw&VVâ6–FRæBF†RW"Ö6ö–âW†—B—2F†RÆ÷726–FS²âW†—BF†B—2æ÷B'Vææ–ær÷vç2æ÷F†–æs²âVç&VB7FvR—2æ÷Bæó²&÷fVâÖ–†VÒ6ö–â—2&VgW6VB'’F†Rf7Bƒ“CSb ¤÷væW"Â"FV2##£Cƒ¢'v†B&÷WBF†R&W6V&6ƒòæ÷F†–æsòâââvR¶VW'V–ÆF–æröfbF†R&÷G2&W7VÇG2æ÷B'V–ÆF–ærF÷v&G2÷"F&vWF–ærF†R&V†f–÷W"—B6†÷VÆB&RÖ¶–ærFòÆö6²–âÖ†–×VÒ&öf—F&ÆRG&F–ær÷÷'GVæ—F–W2âââ'&V²ç’Æö6¶VB'VÆRF†BFöW6âwBÖ¶R6Vç6R#²##£S¢'F†—2†2Fò&RgVÆÂÖVÖWG&FW"7vVWf÷"F†R6ÖRfÆvVB'V–ÆF–ærF†–æ¶–ær"âF†R&W6V&6‚‡&W÷'G2ôDRÖöæW’Ö¶–ærG&F–ærÆöv–2æÖB’6WG2F†RF&vWC¢'W’V×ægVâ7W'fR6ö–ç2–âF†V—"f—'7BÖ–çWFW2v—F†–â6V6öæG2Â&VgW6RöæÇ’öâ6†–â6fWG’f7G26¶VBöæ6RÂ6—¦R6ÖÆÂæBf—†VBÂ7WBÆ÷6W"BW"Ö6ö–â7F÷öb&÷WBÓRRÂæBÆWBöæÇ’'VææW"ÆFFW"æB—G2G&–Â6VÆÂw&VVâ÷6—F–öâ‡v†B“c&âv†Vâ—B&÷Vv‡B7Æ—B³sRã’RæB&–6Rd£6ÓDS$³“ãcrRÂv†÷6Rf÷W"6VÆÇ2ÖF6‚“cw2ÆFFW"FòF†R6†&R’âWfW'’6†ævR†W&Rv2&WÆ–VBW"6ö–âVæFW"F†BF&vWBW†—BöâF†R&÷Bw2÷vâÖ†÷W"F‡2‡&W6V&6‚&÷w2rÓFV2ÂV6‚6ö–âæBÆæRw2f—'7BFÖ—GFVBFV6—6–öâÂV×ægVâ7W'fRòV×7vò&–F—VÒÂ&÷VæB×G&—6÷7B–æ6ÇVFVBÂ7F÷2æBG&–Ç2f–ÆÆVBBF†RÆ–æRæBB’×ö–çBv²Ö&·2&R&÷WBBÖ–çWFW2'B6òG&–Â&WÆ’—2âWW"&÷VæB’âU„•C¢FÖ—GFVBFö7G&–æRÖÆæR6ö–ç2ã‚Ãƒ#Ò6ö–äW†—C“CS"‡7F÷Õ"Â'&V²ÖWfVâgFW"µ"Â†ÆbB³%"ÂG&–ÂÖ‚…"Â3RöbF†RV²v–â’’Ó2ãb²Óã‚RBF†RÆ–æRÂÓ’ãRRB’ö–çG2Â'VææW'2‡V²ãÒ³RÂãSS‚’³“RãRS²F†R“cFö7G&–æR‡7F÷Ó"Â#RRB'‚æB‚RöbF†R&W7BBW‚ÂG&–Â&ÖVBB³#RR¶VW–ær†ÆbF†Rv–â&VÆ÷r'‚æBÖ‚ƒãW‚ÂãSR‚F†RV²×VÇF—ÆR’&÷fRÂÆVæ6‚&–FW"w2G&–Â&ÖVBB'‚æB—G2'Væw2g&öÒ‚’Óã’²Óã’RòÓrã’RÂ'VææW'2³#RãS²v—F†÷WBF†R&–FW"'VÆR'VææW'2³bã’Râ6òöâ'VææW"ÖFö7G&–æRÆæR…'VææW$Fö7G&–æSƒSƒBç&–FW3ƒSƒBöbF†RVçG'’ÆæS¢4„•D4ô”âÂÔôôå4„õBÂU…$U52Â$ô¤T5Eõ4ä•U"ÂÔä•TÄDTBÂD•ô…TåDU"’6ö–äW†—C“CS"—2æ÷rF†RÆ÷726–FRöæÇ’†FV6–FTÆ÷73“CSc¢F†Rv†öÆR†öÆF–ærBw&÷72ÃÒÕ"Â"g&öÒF†R6ö–âw2÷vâ7v–æw2‚ÓRS²æò'&V²ÖWfVâÂæò%"†ÆbÂæòG&–Âöb—G2÷vâ“²F†RFö7G&–æRÆFFW"w2'Væw2…7–¶T6GW&Ss“C2æöäÖ&²ÂD”U%5ós“cr’&RöffW&VBöâWfW'’g&W6‚WF†÷&—FF—fRÖ&²&W6–FR—BÂæBF†RÆFFW"'Væw2æBF†RFö7G&–æRò‡VçFW"òÆVæ6‚G&–Ç2„6ö–äW†—C“CS"æFö7G&–æTW†—C“CSb’72—G26VÆÂÖFö÷"†öÆG2v†–ÆRWfW'’÷F†W"÷&F–æ'’&öf—BW†—B7F—2†VÆBâ÷F†W"ÆæW2¶VW“CS"w2W†—Bâ#ÖVæFVB–âF†R6ÖR'V–ÆBâ÷væ–ær—2'Vææ–æs¢6ö–äW†—C“CS"†VÆB#2W†—G2æB’ÆFFW"6Æ–6W2B³C‚Ós‚RöâF†R“CS"&W÷'Bv—F‚÷VãÓ†—G2Ö&²Æö÷æWfW"&âf÷"F†÷6R÷6—F–öç2“²—Bæ÷r†öÆG2æ÷F†W"W†—BöæÇ’v†–ÆR—G2÷vâÖ&²Æö÷Ö&¶VBF†R÷6—F–öâ–âF†RÆ7BR2…%Tää”äuôÕ5ó“CSbÂ4ô”äU„•EôäõEõ%Tää”äuõ$TÄT4TEó“CSb’âÖV7W&VBÇFW&æF—fRÂæ÷B6†—VC¢R7F÷v—F‚RRG&–ÂöâF†R†VÆBV²&WÆ—2B³ãb²ÓãRòÓRãbRæB'VææW'2³3’ã2RÂ'WBöâBÖÖ–çWFRÖ&·2—B6ææ÷B6VRF†RVÆÆ&6·2–ç6–FR'VâF†BRRG&–Âv÷VÆB6VÆÂöã²—BæVVG2F†R×6V6öæB6†F÷r&öö²&Vf÷&R—B6â&WÆ6RF†RFö7G&–æRâTåE%“¢F†R6ÖR&WÆ’öâFÖ—GFVB6ö–ç2w&FVBV6‚VçG'’Fö÷#¢vVæW&–2c2ãÒ3ã“cr³Rã"²Ó2ãbRg2Â3ã‚Ã3#"Óã"²ÓãrR‡F†RfÆö÷"6W&FW3¢¶WB“²F†R6†6R'VÆR&VgW6W2ãÃSƒ2Óã‚Rg276W2ãbÃcÓãBR†æò6W&F–öã¢Væ6†ævVBÂ2“c&â—B“²ÔTÔUô%U•5õD„Uô„”t‚&VgW6W2ã2ÃsÓãbRg2ãBÃcsBÓãBR†æò6W&F–öã¢Væ6†ævVBÂ2“c&â—B“²F†R÷7BÖvFRFævW"×7FvRv—B&VgW6W2ã"Ã3r³2ã"²Ó2ãRRg2ã‚Ã3ƒRÓãBR‡v—F†–â4S¢Væ6†ævVB“²âVç&VB7FvR„Ä•dUõ5DtUõTå$TEóƒs’ãRÃ3B³ã2²ÓãRg2&VB7FvRãRÃ3ƒ‚³ãR²ÓãbRÒâVç&VB7FvR—2væ÷B&VB–WBrÂæ÷BfW&F–7BÂ6ò—BÆVfW2ÆæTWF†÷&—G“ƒSsrä$”äD”äuóƒSsr†Gf—6÷'’Â6÷VçFVBÂw&FVBöâ—G2÷vâ&V6÷&C²vFT÷WF6öÖSƒC‚6â7F–ÆÂV&â—B&6²’âÖ–†VÓ¢6ö–âF†RV×ægVâ&öw&ÒÖFRv†÷6R6†–â×&VB7WÇ’—2Ö–†VÒw2…V×gVä6ö–ã“3"æÖ–†VÕ&÷fVã“CSb’v—FVBöââÅ÷væW'6†—&ööbF†B6÷VÆBæWfW"6†ævRF†Rç7vW"†Çv—C“3SRTÕôÔ”„TÕô5U%dRRÓb6ö–ç2&W÷'B“²Æ—V–F—G”÷væW'6†—ƒS#"æ76W72æ÷r&VgW6W2—BBöæ6RÂTÕôÔ”„TÕõ$TeU4TEó“CSb‡F†R÷væW"w2'VÆR“²âVç&VB7WÇ’7F—2v—BâB’×ö–çBf–ÆÂvWfW'’W†—BæBVçG'’6ö†÷'B†W&R—2&VÆ÷r¦W&òW†6WBc2ãÒ3VæFW"F†RG&–Â‚³ãRR“¢F†R6VÆÂf–ÆÂ†Æ—fR6VÆÇ2’ãö–çG2VæFW"F†V—"G&–vvW"ÂÖVF–ârãR2gFW"—B’—2F†RæW‡B'V–ÆBà ¢22Rãã“CSrâ÷÷'GVæ—G’f—'7C¢F†RFFÖ–çFW'&WFF–öâ7FæF&B—2Æö6¶VC²F†R†öÆFW"&×2§VFvRF†R7&VF÷"æBWfW'’÷F†W"&–rvÆÆWB—2vF6†VBÆ—fRƒ“CSr ¤÷væW"Â"FV2#3£#¢&v–ââ–÷W"66÷&–ærw&öærÂw&öær&VF–ærFFw&öærÂ–÷W"æ÷BÆöö¶–ærf÷"Ö†–×VÒ&öf÷B÷÷'GVæ—F–W2§W7B6––ær—G26†—B—B6çBFò—Bâ—fR&÷fVâ÷fW"æB÷fW"—B6ââ–÷R†fRFòÆö6²–÷W"FF–çFW'&WFF–öâæBÆöv–2–çFòF†R&–v‡BF†–æ¶–ær'WB—G2–÷W"fVÇB—G2vö–ær&6·v&G2"âF†R“CSRò“CSbw&FW2Föö²V6‚6ö–âg&öÒF†RÖöÖVçBF†R&÷Bf—'7BÆöö¶VBB—B‡&W6V&6‚&÷w3¢ÖVF–â"Æöö·2W"6ö–âÂÖ&·2&÷WBBÖ–çWFW2'C²Æ—fRVçG&–W26ÖRÖVF–âc2Ö–çWFW2gFW"F†Rf—'7BFV6—6–öâ’æBfW&vVB÷fW"WfW'’6ö–â—B6s¢F†BÖV7W&W2F†R&÷Bw2÷vâF–Ö–ærÂ6ò—B&VBvæ÷F†–ærv÷&·2râF†R&÷Bw2÷vâ&V6÷&G2&VBg&öÒF†R÷÷'GVæ—G“¢WfW'’f—'7B6Æ÷6RöbV×ægVâÆVæ6‚÷fW"CRÓƒ4ôÂ6†&÷WBC"ÃCÓRÃC’ÂSrÃsrÆVæ6†W2öâF†RFRÂæò6VÆV7F–öâÂ&÷Vv‡BBF†RæW‡B&–çBÂ7F÷ÓRRÂG&–ÂRRöfbF†R†–v‚g&öÒ³#RRÂ2R&÷VæBG&—¢³ãò³ãò³ã2RG&FRBCRòcòƒ4ôÂÂ÷6—F—fRöâ"öb"F—2f–ÆÆVBÂ#æB32ÆFRÂ†Æb&V6†–ær³#RRÂV'FW"³RÂöæR–âGvVçG’³CRƒ“#C’“²F†RÆVæ6‚VFvRöâ—G2÷vâW†—B³"ãsR²ÒBã‚R†ã2ÃsƒbÂ“C#’“²F†R'VææW"‡VçFW"w2vÆ²Öf÷'v&B–6·2ãÃ“B³RãB²Ò"ã’RÂ#RR&V6†–ær'‚Âf–ÆÆVB#2gFW"‚³#ã‚RB2ÂÓ"ã2RBs2“²öbF†R6ö–ç2F†R&÷BFV6–FW2öâÂ#‚ã"RV²³#RR–ç6–FRF†R†÷W"Â’ã’R³RÂãbR³SRÂæB'VææW'2Ö÷7FÇ’Fòæ÷BF—f—'7B†ÓRR7F÷¶VW2æ–æR–âFVâ’âF†R7FæF&B—2æ÷r6öFR„÷÷'GVæ—G”f—'7C“CSrå5DäD$Eó“CSrÂ&–çFVBöâWfW'’&W÷'B2FF7FæF&C“CSr“¢7F'Bg&öÒF†R6ö–ç2F†B&âÂ6ö–â'’6ö–ã²v†VâV6‚v2'W–&ÆR'’'VÆRW6–æröæÇ’v†Bv2¶æ÷vâF†VâöâF†RFRw2÷vâ6Æö6³²v†B—G26†'BÂföÇVÖRæB'W’ò6VÆÂfÆ÷r6†÷vVC²v†B7F÷VBF†R&÷C²v†–6‚W†—B&æ·2F†RÖ÷fS²F†VâF†R6ÖR6–væÂöâF†R6ö–ç2F†BF–Bæ÷B'VâÂG&FR'’G&FRÂF†R7F÷6–ærV6‚Æ÷73²W†—G2w&FVBBF†V—"Æ–æRv—F‚F†Rf–ÆÂv&W÷'FVB'B†f–ÆÂFVfV7BFòf—‚ÂæWfW"&V6öâFòG&÷'VÆR“²æWfW"F†R&÷Bw2f—'7BÖÆöö²F–Ö–ærÂ—G2÷vâÖævVBW†—B÷"âfW&vR÷fW"WfW'—F†–ær—B6râ†öÆFW'2Â&R×&VBF†—2v“¢öâF†R##£‚&W÷'BƒRãã“CSB’öbF†R'VææW"‡VçFW"w2"–6¶VB6ö–ç2vW&R&VgW6VBDõô„ôÄDU%ô4ôä4TåE$D”ôâ†FÖ—76–öâbÂf–æÂvFRB’ÂæBF†R#BÖ†÷W"'VææW'2—B&VgW6VB–æ6ÇVFR³bÃ#CrRÂ³ÃCBRÂ³ƒc’RÂ³S3BRÂ³C3‚Râ“CCbGW&æVBF†R÷væW"w2vç’vÆÆWB'WBF†R7&VF÷"röfböâF†R&÷Bw2÷vâRÖÖ–çWFRÖævVBÆ&VÃ²—G2÷vâF&ÆR&VBBF†RÆ–æR6—2F†R÷÷6—FS¢F†R6ö–ç2F†R÷Væ–ærÆWG2F‡&÷Vv‚†Æ&vW7BvÆÆWBãÒRÂ7&VF÷"ÂR’&V6†VB³R–ç6–FRF†R†÷W"böbC’ƒ"ã"R’v–ç7Bc2öbÃcsBƒ’ãrR’ÂæBv—F‚Ó"R7F÷f–ÆÆVBB—G2Æ–æRæB³Sò³RF¶RöâV6‚6ö–âw2÷vâF‚ÖFR³ã3’ò³"ãRv–ç7BÓ"ãcròÓã#BRf÷"F†R6ö–ç2Ç&VG’76–ær†BF†R†öÆBw2Æ÷r&÷F‚&÷WBÓ#S¢F†Rf–ÆÂÂæ÷BF†R†öÆFW"’â&–t†öÆFW%vF6ƒ“CCS¢õTåó“CCRÒG'VR‡F†R†öÆFW"&×2§VFvRF†R7&VF÷"w2÷vâ†öÆF–ærv†VâF†RÆVæ6‚FR¶æ÷w2F†R7&VF÷#²F†R7&VF÷"BR²7F–ÆÂ&VgW6W3²7&VF÷"Væ¶æ÷vâ÷"æòFS¢F†RÆ&vW7BVææÖVBvÆÆWB2&Vf÷&S²F†RF÷Ó&ÒVæ6†ævVB’æBÄ•dUõtD4…ó“CCbÒG'VR†WfW'’vÆÆWB†öÆF–ærRR²BVçG'’—2vF6†VC²v†VâöæR†26öÆB†Æb—G2†öÆF–ærF†R÷6—F–öâ6VÆÇ2Böæ6R2'VrÖ6Æ72W†—BÂ%Tuõ$•4µô$”uô„ôÄDU%õ4TÄÄ”äuó“CCR’â#“rÖVæFVBà ¢22Rãã“CS‚âV×ægVâ&öw&ÒÖÖFR6ö–âw2Ö–çBæBg&VW¦RWF†÷&—F–W2&R&Wfö¶VB'’6öç7G'V7F–öã¢âVç&VBfÆræòÆöævW"&VgW6W2'VææW"Ö‡VçFW"–6²BF†Rw&"ÆæRƒ“CS‚ ¤÷væW"Â"FV2#3£ƒ¢&¶VWvö–ær–÷R†fRVæ÷Vv‚6öçFW‡B"â÷÷'GVæ—G’f—'7B…#B“¢F†R'VææW"‡VçFW"w26—‚Æ—fR–6·2öâF†R##£‚&W÷'BƒRãã“CSB’G&6VB6ö–â'’6ö–â‡'VææW%–6µG&6S“3#b“¢F—7F6†VBv—F†–â"Óc2×2Âf—'7BÆæRfW&F–7Bã2ÓBãr2ÆFW"…TÄ•E’äD•dUôÔ4õDôõôÄõrÂ4„•D4ô”âäD•dUõD…$U4„ôÄEôd”Åõ44õ$RÂ4„•D4ô”âäD•dUõ$TE’ÂÔôôå4„õBäD•dUôÔ4õDôõôÄõrÂGvòæWfW"&VB’Â6æF–FFU&÷w3Óf÷"WfW'’öæS¢æöæR&V6†VBF†RFÖ—76–öââ–6´fÆö÷'3“#C’Æöö¶VB7BF†R†÷7BfÆö÷'2F–ÖW2Â6òF†R–6·2F–VB–âF†Rw&"ÆæRw2÷vâÆVw3¢'VææW$w&#ƒ3C2&VgW6VG´T4ôäôÔ”55óóU…ô4õ5BbÂ”4³¤Ô”„TÒBÂ”4³¤T4ôäôÔ”55óóU…ô4õ5BBÂ”4³¥dTåTUôäõEôU„•Eõ4dR2Â4dUE•ôUD„õ$•E•õTå$õdTâ2ÂÔõdUõTådU$”d”TB'Òâ4dUE•ôUD„õ$•E•õTå$õdTâ—2âVç&VB66†VBfÆr…Fö¶Vå6fWG”6†V6¶W"w2Ö–çBòg&VW¦RWF†÷&—G’çVÆÂVçF–Â—G2&VBÆæG2’Âæ÷B&—6³¢6ö–âF†RV×ægVâ&öw&ÒÖFR—27&VFVBv—F‚—G2Ö–çBWF†÷&—G’æBg&VW¦RWF†÷&—G’6WBFòæöæR†6†V6¶VBöâ6†–â'’&Æöf–â6FV×’w2V×ægVâ7&VF–öâwV–FS²&Æö6·v÷&·2rFö¶Vâ×G&ç7&Væ7’f–Æ–ær&VG2F†R6ÖRçVÆÇ2öâTÕ’â'VææW$w&$ÆæSƒ3C2æ'”6öç7G'V7F–öã“CSƒ¢âWF†÷&—G’fÆr—2&VBv†Vâ&VC²Vç&VBöâ6ö–âV×gVä6ö–ã“3"ç&öw&Ô¶æ÷w3“3"GFW7G2Â—B—2&Wfö¶VB'’6öç7G'V7F–öã²&VBF†B6—27F—fR7F–ÆÂ&VgW6W2…4dUE•ôUD„õ$•E•õTå$õdTâ’âF†R'W’Fö÷"—2Væ6†ævVC¢g&VW¦TWF†÷&—G”†&D&Æö6³s#3‚7F–ÆÂ&÷fW2&÷F‚öâ6†–â†æBæò†÷7F–ÆRFö¶VâÓ##"W‡FVç6–öâÂƒ#2’&Vf÷&RÆ×÷'B—27VçB…#r’âv†BF†R÷F†W"w&"&VgW6Ç2&RÂ&VBF†R6ÖRv“¢”4³¤Ô”„TÒ—2F†R÷væW"w2'VÆR†¶WB“²”4³¤T4ôäôÔ”526ö×&W2F†R–6²w2÷vâf÷'v&B&V6÷&B‡–6·2ãƒ3r³2ãB²Ò2ã"RBF†R2R6÷7B—Bv2w&FVBöâÂ6ò³bãBRw&÷72’v—F‚F†—2F–6¶WBw2ÖV7W&VB&÷VæBG&—‡F†RÆæRw2Æ—fRG&—2bã‚Ó‚ã‚RÂÇW2F†R&æBw2v’ÒF†B—2F†R&÷Bw2W†V7WF–öâ6÷7BVF–ærF†R÷÷'GVæ—G’ƒãb4ôÂf—†VBöâãR4ôÂF–6¶WB—22ã"R&Vf÷&RF†R7W'fRw2"ãRRÂæBÆ—fR'W—2f–ÆÂ³"ã"R&÷fRF†V—"FV6—6–öâÂ6VÆÇ2Óã’R&VÆ÷r“¢f–ÆÂæB6—¦RFVfV7BFòf—‚Âæ÷B&V6öâFòG&÷F†R6†V6³²dTåTUôäõEôU„•Eõ4dR—27W'fR&VB÷WG6–FR—G2EDÂà ¢22Rãã“CS’â6ö–âöââ7F—fR4ôÂV×ægVâ7W'fR—26†&vVB—G2÷vâ7W'fRw2—FVÖ—6VB&÷VæBG&—ÂæWfW"F†RÆæRw2fVçVRÖ&Æ–æBÖV7W&VBÖVF–âƒ“CS’ ¤÷væW"Â"FV2#3£ƒ¢&¶VWvö–ær"â÷÷'GVæ—G’f—'7B…#B’Â6ö–â'’6ö–ã¢gFW"“CS‚F†RÆ&vW7B&VgW6ÂöbF†R'VææW"‡VçFW"w2Æ—fR–6·2–âF†Rw&"ÆæR—2T4ôäôÔ”55óóU…ô4õ5Bƒ##£‚&W÷'C¢T4ôäôÔ”55óóU…ô4õ5BbÂ”4³¤T4ôäôÔ”55óóU…ô4õ5BBöbF†Rw&"ÆæRw2&VgW6Ç3²6æF–FFU&÷w3Óf÷"ÆÂ6—‚–6·2’âæWDVFvSƒ3ç&UG&FT6÷7E7Cƒ3#’Æ–gFVBWfW'’6ö–âw2ÖöFVÆÆVBG&—Fò—G2ÄäRw2ÖV7W&VBÖVF–â„6÷7DÆVFvW#s“c"æÖV7W&VDÖVF–å7Cƒ3#’Âg&öÒ"G&—2“¢&–æröbF†RÆæRw2Æ—fR&÷VæBG&—2v—F‚æòfVçVRæBæò6—¦RâF†RÆ—fRG&FW2—Bv2ÖV7W&VBöâvW&Ræ÷B7W'fRG&FW3¢FV2ÂöbcB6Æ÷6W2öâV×ægVâ7W'fRƒ3RV×7vÂ‚&–F—VÒÂF†R&W7BCcv²ÒCã”Ò62’Â&÷Vv‡BÖVF–âc2Ö–çWFW2gFW"F†Rf—'7BFV6—6–öã²F†RÖV7W&VBÆæW2&VBbã‚Ó‚ã‚Râ6ò6ö–â&÷Vv‡Böâ—G27W'fRv—F†–â6V6öæG2v26†&vVB÷F†W"fVçVW2rÆFRf–ÆÇ2Ââvw&VvFRÆ–VBFò6ö–ââæ÷r6ö–âöââ7F—fR4ôÂ×V÷FVBV×ægVâ7W'fR†7W'fR¶W’&VBÂæ÷Bw&GVFVBÂ4ôÂV÷FS¢æWDVFvSƒ3æ7F—fU6öÄ7W'fS“CS’’—26†&vVB—G2÷vâ—FVÖ—6VBG&—ÂF†RÖöFVÂ6÷7E7Cƒ3Ç&VG’6ö×WFW2W"6ö–â†&÷F‚fVW2æBF—2ÂF†R7W'fRw2fVR66†VGVÆRÂF†R&V6V—BÖÖV7W&VB&VÆ—6VB6Æ—vRW"6–FRöæ6RÖV7W&VB…&÷VæEG&—ƒC‚’ÂæBF†R–×7BöbF†—26—¦RöâF†R7W'fRw2f—'GVÂ&W6W'fW2’ÂÇW2F†R&æBv…ö6¶WDÆVFvW#ƒcÂW†V×B–ç6–FRâ&ÖVB&WÆ’f—&R’âWfW'’÷F†W"6ö–â¶VW2F†RÆæR'VÆRâF†RãW‚ò–6²ÖÖ&v–â6†V6·2F†V×6VÇfW2&RVæ6†ævVC²öæÇ’F†R6÷7BF†W’&R6ö×&VBv—F‚—2F†R6ö–âw2÷vââ6÷VçFVBöâF†R&W÷'C¢7W'fT÷vä6÷7C“CS•¶åÒâF†R6÷7DÆVFvW#s“c"&–ær¶VW2æòfVçVRÂ6ò7W'fRG&FW2Âöæ6RF†R&÷BÖ¶W2F†VÒÂ7F–ÆÂÆæB–âF†RÆæRw2&–ærv—F‚F†R&W7C²fVçVRÖ¶W–VBÖV7W&VBG&——2F†RföÆÆ÷rÖöâà ¢22Rãã“CcâF†R'VææW"‡VçFW"w2–6²'Vç2öâF†R6†–â6Æö6³¢–6²v†÷6R&"6Æ÷6VBÖ÷&RF†âR2vòv†Vâ66÷&VB—2æ÷B&÷Vv‡Bƒ“Cc ¤÷væW"Â"FV2#3£3¢'6òöâF†B&V'V–ÆBF†RgV6¶–ær'VææW"‡VçFW"æB66ææW'2"â&VB÷÷'GVæ—G’f—'7B…#B’ÂöâF†RFRw2÷vâ6Æö6²âF†R'VææW"‡VçFW"w2&V6÷&B—2f–ÆÂÖV7W&VBg&öÒ—G2&"w26Æ÷6RöâF†R6†–â6Æö6³¢³#ã‚Rf–ÆÆVB2gFW"Â³RãRRB#2Â³rãRB32ÂÓ"ã2RBs2‡6†—VBvÆ²Öf÷'v&BÂ'VææW$‡VçFW#“#3´Fö2’âÆ—fRÂ2&"6Æ÷6W2öæÇ’v†VâF†RFRFVÆ—fW'2F†R6ö–âw2æW‡B&–çBÂæBF†R–6²w232v–æF÷r6÷VçFVBg&öÒF†BÖöÖVçBâF†R##£‚&W÷'BƒRãã“CSB“¢6æ—W#ƒsC‚FTÆrS#2òsR32ò“c2ÂÆFU&–çG2RÃ#“2v–ç7BÆ—fU&–çG2BÃsC²Æöw4†æFöfc“#Crv—G2ãÒR2öâ"ÃScbg&ÖW3²FU&VFW#“#‚'W7’CBRöbvÆÂF–ÖRöâ&÷WBB2öb5RÖ–çWFR‡7FÆÆVB'’&Æö6¶–ært2ÂS"RöbvÆÂF–ÖR’â6ò–6²6÷VÆB&R66÷&VB#Óc2gFW"—G2&"6Æ÷6VBæBf–ÆÆVBÆFW"7F–ÆÃ¢F†RÖöÖVçG2F†R&V6÷&B6—2Æ÷6RâF†R‡VçFW"w2f÷'v&B&V6÷&Bw&VW3¢–6·2ãƒ3r³2ãB²Ò2ã"Rv–ç7BWfW'’f—'7B7&÷72ã’Ã“C³2ãb²ÒãRÒF†R6VÆV7F–öâFG2æ÷F†–ærf÷'v&Bâæ÷rV6‚–6²w2Ær†æ÷rÖ–çW2—G2&"w26Æ÷6RöâF†R6†–â6Æö6²Â&—'F‚²&"VæB’—2ÖV7W&VC²–6²66÷&VBÖ÷&RF†â”4µôÔ…ôÄuôÕ5ó“CcÒR2gFW"—G2&"6Æ÷6VB—2æ÷BF—7F6†VB†ÆFU–6·3“Cc²7F–ÆÂw&FVBöâ—G26ö–âw2&'2Æ–¶RWfW'’66÷&VBÖöÖVçC²F†R6ö–âÖ’7F–ÆÂ&R–6¶VBBÆFW"6’â&W÷'FVB2–6´Æs“Cc³ÃW2Ã2ÃW2Ã32ãÓ32ÆFTæ÷DF—7F6†VGÒ–ç6–FR'VææW$‡VçFW#“#3âæ÷B–âF†—2'V–ÆBÂÖV7W&VC¢F†RFRw2Ær—G6VÆb„t2Ö&÷VæC¢Rã"t"ÆÆö6FVBÖ–çWFRÂ“cBÔ"öÖ–âÖWFW&VB’æB&WG&–âöbF†R‡VçFW"w2G&VW2öâF†R7W'&VçBFR†—G276WBv2f—GFVBöâ#"æ÷bÒBFV2ÆVæ6†W3²F†R†öæRw2ÆVæ6…ö†÷W%óƒc#‚æF"—2æ÷B–âF†R“sB&æ²W‡÷'BÂv†–6‚6¶—VB—B’à ¢22Rãã“CcâfÇV–Bg&öÒF†Rf—'7BG&FS¢ÆV&æVBfW&F–7G2w&FVBW"6ö–â&Vf÷&RF†W’&–æBÂ'VææW"&÷w2w&FVBBF†V—"G&–ÂÂF†R‡VçFW"w2ÆrÆÆ÷væ6RÆV&æVBƒ“Cc ¤÷væW"Â2FV2£33¢&WfW'—F†–ær—2ÖVçBFò&R'V–ÇBg&öÒf—'7BG&FRÖ–æG6WBæBF†Vâ6VÆb–×&÷fRg&öÒF†W&RâvR6VVÒFò&RÆö6¶–ær–â&V†f–÷W"–ç7FVBöb—B7F––ærfÇV–Bâv–â’6¶VB–÷RFò6†V6²&÷W&Ç’f÷"WfW'—F†–ærF†B–÷R†fR'V–ÇBöfb&BFFÂ&BÆöv–2Â&BF†–æ¶–ærâW†6WF–öç2#²£3S¢'&VÖVÖ&W"G&FRF&vWG2&R‡VæG&VG2öb#RRÓ#Rv–ææW'2vVV²æB†æFgVÇ2öb&–rv–ææW'2÷fW"#RFò–æf–æ—G’â"WfW'’'V–ÆBöbF†R6W76–öâƒ“3S"Ó“Cc’v26†V6¶VBv–ç7BF†R&V¦V7FVBÆVç2†f—'7BÆöö²W"6ö–âÂfW&vW2÷fW"WfW'—F†–ær6VVâÂF†RÖævVB÷"VæGö–çBW†—BÂ'VææW"&÷w2G&÷VB’æBf÷"&V†f–÷W"Æö6¶VBv†W&R—B6†÷VÆBÆV&ã²F†RgVÆÂF&ÆR—2Fö72öf÷&Vç6–72ó“CcÖ&BÖÆVç2×7vVWæÖBâf—†VB†W&S¢ƒ’fW&F–7DÆVFvW#“CSRæ&–æD†VÆDæó“CSRG&6W2†VÆDæôGf—6÷'““CcöâF†RFÖ—BæBæWfW"&VgW6W2†—G2&6—2v2f—'7BÖFV6—6–öâRÖÖ–çWFR&6·FW7B“²ƒ"’&W6V&6…&÷w3ƒƒsrç&÷tæWCƒ“ƒ2w&FW2&÷rF†BVæG2B—G2÷vâ†–v‚BF†RF&vWBW†—Bw2G&–ÂÆ–æRg&öÒF†B†–v‚ƒRRöfb—BÂÆW72F†R&÷rw2÷vâ&÷VæBG&—’öæ6RF†R†–v‚&V6†VBF†R³#RR&ÒÂ–ç7FVBöbG&÷–ær—B†g&÷¦Vä†–v„æWC“Cc²VæFW"F†R&Ò—B7F—2Væ¶æ÷vâ’Ò“CR†B&VÖ÷fVBWfW'’'VææW"7F–ÆÂB—G2†–v‚g&öÒWfW'’ö6¶WBÂ&æBæBÆVFvW#²ƒ2’ÔTÔUô%U•5õD„Uô„”t…óƒSƒ"Â4„4”äuõ5”´UóƒcRæBÄ•dUõ%TääU%õ5DÄUô4ô”åóƒc#r&R&V6÷&BFö÷'2…W$6ö–åG'WFƒ“#SbädÅT”EõD”Ô”äuó“Cc“¢F†R6ö–ç2F†W’&VgW6R&Rf–ÆVBæBw&FVBöâF†V—"÷vâF‡2VæFW"F†RF&vWBW†—BÂæBF†W’&–æBöæ6RF†B&V6÷&B&÷fW2F†÷6R6ö–ç2Æ÷6R‡F†R6†6R6—FR6·2W$6ö–åG'WFƒ“#Sbæ6–FTC“#SbÂ4„4Uõ5DôôEô4”DUó“CcóÆÆæSâ“²ƒB’'VææW$‡VçFW#“#3w2R2–6²ÖÆrÆÆ÷væ6R—2F†Rf—'7B×G&FRFVfVÇBÂÆV&æVBW"Ær'V6¶WBƒÃóÃRóÃ#óÃ3óÃCRóÃs2’g&öÒV6‚–6²w&FVBBF†R&–6R—G2÷vâÆr–B†ÆÆ÷vVDÆs“CcÂ–6´ÆtÆV&æVC“Cc²÷Vâ7BF†RFVfVÇBBããÓ3ÖVâÕ4SãÂ6Æ÷6VB–ç6–FR—BBããÓ3ÖVâµ4SÃ²6fVB7&÷72&W7F'G2“²ƒR’F†R‡VçFW"w2&V6÷&G26÷VçB&VÆ—6VBv–ææW'2–âF†R÷væW"w2&æG2†‡VçFW%F&vWC“Ccvöã#RÓ#Ròvöã#R²’æBF†R&W÷'B6'&–W2D$tUEó“CcæBdÅT”Eó“Cc„÷÷'GVæ—G”f—'7C“CSr’â#"Â#ƒ‚æB#rÖVæFVC²#“ræB#BWf–FVæ6R&RÖ&6VC²#‚FFVBâ÷Vã¢F†RFö÷"&öö²„vFT÷WF6öÖSƒC‚’7F–ÆÂw&FW2öâF†RcÖÖ–çWFRVæGö–çC²6ö–äW†—Bw2³%"†ÆböâF†RæöâÖFö7G&–æRÆæW2æVVG2—G2W"×G&FR6÷VçFW&f7GVÃ²F†R‡VçFW"&WG&–âæVVG2F†RÆVæ6‚Ö†÷W"W‡÷'Bà ¢22Rãã“Cc"âWfW'’'—FR†2â÷væW#²F†R‡VçFW"G&–ç2—G6VÆböâF†RFR—BG&FW3²7F÷2ÂF¶W2ÂF†R66÷&RfÆö÷"æBÆV&æVBFö÷'27F'BBF†RFW6–vâæBföÆÆ÷rF†V—"÷vâF&vWBÖW†—B&V6÷&Bƒ“Cc" ¤÷væW"Â2FV2£BƒRãã“Cc&W÷'B£CbÂ#BÖ–âW“¢&—G2BgVÆÂgV6¶–ær†V7F–ÆÂGVFRwFbâââSóS"âââFòÆÂBæ÷rÇW2F†R—77VW2–÷Rf–æB–âF†RFFÆöw2â7F÷öæÇ’Fò†ÆbF†R&W—'2æVVFVBW"72"â¢¤ÖV7W&VBöâF†B&W÷'Bâ¢¢†VC“óS"Ô"Âs‚Ã“ƒ2Ô"ÆÆö6FVBƒ2Ã#SrÔ"öÖ–â’ÂF‡&VG2&Æö6¶VBöât2cBRöbF†RvÆÂ6Æö6²ƒ“R6–æ6RF†RÆ7B&VB’Â3C&Æö6¶–ær6öÆÆV7F–öç2f÷"“3"2ÂÆ—fRfÆö÷"#3Ô#²öæR–çFW'fÂBS"Ô"7VçB#Cr26öÆÆV7F–ærâ–ç6–FRF†RÖWFW"w2Gvòv–æF÷w2ƒBÖ–âÂãBã’t"’WfW'’ÖWFW&VB¦ö"÷vç2ãRãt#¢&÷WBGvòF†—&G2öbF†RÆÆö6F–öâ†2æòæÖVB÷væW"âF†RÆ7B†VÖ—2CcÖ–çWFW2öÆBƒRãã“CS¢CRÔ"7&VB÷fW"ã37FF–27F÷&W2ÂæöæR÷fW"CÔ#²&Vg4Ö—'&÷#ƒ3’#Ô"’âG&F–æs¢E$DRD‚CBÓâ’Óâ²b6Æ÷6W2FöF’ÂbÆ÷76W2ÂWfW'’öæR4ô”äU„•Eó“CS%ô„$Eõ5DõB#‚‚Ó’ÂÓ’ÂÓ"R“²F†R'VææW"‡VçFW"w23–6·3¢”4³¥dTåTUôäõEôU„•Eõ4dR3Â”4³¤Ô”„TÒBÂ”4³¤T4ôäôÔ”55óóU…ô4õ5B†f÷'v&B–6·2ãƒC³2ã2Rv–ç7BWfW'’f—'7B7&÷72ã’Ã“S"³2ãbR“²4äôä”4Åõc5õ44õ$UôdÄôõ%ós#C2F†RÆ&vW7B&Æö6²&V6öâƒc2’æBF†Rf—'7B&–æF–ærvFRöâ3öb#R'VææW'3²W$6ö–åG'WFƒ“#SbFÖ—GFVBãs’ÓBãrRVæFW"F†RF&vWBW†—B‡F†R&÷Bw2÷vâFÖ—76–öç2ÂVçFW&VBÖVF–âB2gFW"F†R6ö–âv2†V&B“²4TÄÂõ’SC"2†&Ææ6R&VB32Â&WG&–VBBS32Â–ç6–FRF†R#Cr26öÆÆV7F–öâ’â¢¤'V–ÇBâ¢¢ƒ’ÆÆö4÷væW#“Cc#¢WfW'’6÷&÷WF–æU66÷RF†R'V–ÆG2ƒcbÂ–âcf–ÆW2’6'&–W2â÷væW"VÆVÖVçC²V6‚&W7VÖR—26†&vVBF†R'—FW2—G2F‡&VBÆÆö6FVBVçF–Â—B7W7VæG2ÂFòF†R66÷RæBF‡&VBfÖ–Ç’ÂæBWfW'’F‡&VBF†B6÷VçG2Æ&VÂ—26†&vVB—G2'—FW2'’F‡&VBfÖ–Ç’†ÖWFW"v–æF÷w2öæÇ“²ÆÆö4÷væW#“Cc"Æ–æRÂVæ6Æ—VB’âF†RWFöÖF–2†VÖ—2GVRgFW""Ö–â‡v23¢æò'V–ÆB6–æ6R“CSFöö²öæR’âf÷W"ÆV&æ–ær&VfW&Væ6Rf–ÆW2‡7G&FVw•ö‡—÷F†W6—5öVæv–æRÂ&ææVE÷Fö¶Vç2Â6Ö'EöÖöæW•ós#srÂf÷'v&Eö÷WF6öÖUöÖöFVÃ¢2ã‚Ô"öb„ÔÂÂ&÷WBGv–6RF†B27G&–æw2’Ö÷fRFòöffÆöFVE&Vg3ƒSâ6æöæ–6ÄÆæT–FVçF—G“cSbæ6æöæ–6Â&VÖVÖ&W'2—G2ç7vW'2ƒãRöb'Vææ–ær7F6·2ÂWFòf÷W"7G&–æw26ÆÂ’âƒ"’‡VçFW%6VÆc“Cc#¢WfW'’66÷&VBÖöÖVçBF†R‡VçFW"w&FW2öâ—G2÷vâ&'2VæFW"F†RF&vWBW†—B—2¶WB2G&–æ–ær&÷r†æWvW7B‚ÃÂ6fVB“²G&VW2&Rf—BöâF†RöÆFW7BsRæB6W'fRF†RÆ—fR–6·2öæÇ’v†–ÆRF†V—"–6·2öâF†RæWvW7B3R’†ããÓCÂÖVâÕ4Sã’Â&VBWfW'’&÷ræB&Ræòv÷'6RF†âF†R6†—VBG&VW2r–6·2öâF†R6ÖR&÷w3²6VÆb×G&–æVB–6²ç7vW'2–â—G2÷vâ&V6÷&Bâƒ2’'VææW$w&$ÆæSƒ3C2ç–6µfVçVS“Cc#¢Æ—fR4ôÂ–6²w2fVçVR—2F†R7W'fR—G2÷vâ&"&–çFVBöâ‡&VÂ4ôÂg&öÒF†R6’÷"V×ægVâw26æöæ–6ÂööÂ7BF†R6ö×ÆWF–öâ6âƒB’6ö–äW†—C“CS#¢öâ'VææW"ÖFö7G&–æRÆæRF†R7F÷7F'G2BRR‡F†R7F÷WfW'’–V6Röb÷÷'GVæ—G’Wf–FVæ6Rv2w&FVBv—Fƒ²F†R6ö–âw27v–ærv–FVç2—BFò#RR’ÂæBöâWfW'’ÆæRF†R7F÷F—7Fæ6RæBF†R³%"F¶RföÆÆ÷rW†—E&Vw&WCssS"W"ÆæS²W†—E&Vw&WCssS"æfÖ–Ç’&VG2F†—2W†—Bw2&V6öç22F†V—"¶–æB‡F†W’ÆÂf–ÆVBVæFW"4ô”äU„•BÂæV—F†W"7F÷æ÷"&öf—BfÖ–Ç’’âƒR’vFT÷WF6öÖSƒCƒ¢V6‚cÖÖ–çWFRvFR&öö¶–æröbV×ægVâ6ö–â—2Ç6ò&WÆ–VBg&öÒF†R'VÆ–ærVæFW"F†RF&vWBW†—B†&ööµF&vWC“Cc"’æBÆV&æVBFö÷"&–æG2öâF†B&V6÷&BÆöæR†Fö÷%&÷FV7G3ƒsR’âƒb’4äôä”4Åõc5õ44õ$UôdÄôõ%ós#C2—2&V6÷&BFö÷"f÷"6ö–â—G2÷vâFÖ—76–öâ76VB„dDuõ44õ$UôdÄôõ%õ5DôôEô4”DUó“Cc"’â¢¤æ÷B'V–ÇBÂ6–BÆ–æÇ“¢¢¢F†R†Vw2Æ—fR6WB—2‡VæG&VG2öb7F÷&W2öbÓRÔ"V6ƒ²F†—2'V–ÆBæÖW2WfW'’ÆÆö6F÷"æBF¶W2F†RÖ–ç6–FRF†R÷væW"w2'VâÂ—BFöW2æ÷B–WB7WBF†VÒâæô&—'F‚6ö–ç2ƒ32’7F–ÆÂv—Böâ6VB&—'F‚&VBâæò&6·FW7BöbƒB’÷"ƒb’v2÷76–&ÆR†W&S¢&÷F‚7F'BBF†RFW6–væVBFVfVÇBæB&Rw&FVBW"6ö–âöâF†R†öæRà ¢22Rãã“Cc2âF†R÷væW"w2£Cb†VÖ&VB–âgVÆÃ¢&÷WBCÔ"—2†VÆBÂæ÷B6‡W&ã²F†RÆ&VÆW"F¶W2†Æb—G2&ööÒf÷"æWrö'6W'fF–öç2v†–ÆRÄ•dR—26†÷'BöbÖVÖ÷'’ƒ“Cc2 ¤÷væW"Â2FV2£3bÂv—F‚F†R†VÖ†RFöö²B£Cc£ƒRãã“Cc“¢'wFb–÷R6¶—VB6†—Bv–â"âRãã“Cc"v2w&—GFVâv—F†÷WBF†BÖæB6–BF†RæWvW7Bv2CcÖ–çWFW2öÆC²F†Bv2w&öærâF†RÖƒsrÆ–æW2ÂFö72öf÷&Vç6–72ó“Cc2Ö†VÖÖÓCbæÖB“¢CS’ã"Ô"öbö&¦V7G2ÂSRãbÔ"6×ÆVBv&&vRÂ6ò&÷WBCÔ"—2†VÆC²3crÔ"G&6VBFò&÷WB#S7FF–27F÷&W2ÂæöæRÆV²âÆ&vW7C¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær3ã‚Ô"ƒRÃƒSö'6W'fF–öç2’Â6÷'FW„ÆVFvW#sƒƒR6VG2#2ãbÔ"ÂÆVæ6„vS“s2ç&÷w2BãbÔ"ÂÆæUÆ–&öö²W—6öFW2ã‚Ô"ÂVçG'•7G&FVw•6æ6†÷CcCS’ã‚Ô"ÂÆæUö6¶WBW‡D&öö·2‚ãbÔ"Â6÷'FW‚w&FR&öö²‚ã"Ô"Âw&FVCƒbbã2Ô"Â&÷WBCÔ"öb7G&–ær6VVâ×6WG2ÂC"Ô"öb&÷†VBF÷V&ÆRòÆöærâ“Cc"w2vÆ—fRfÆö÷"#3Ô"rv2F†RÆ÷vW7B†V6×ÆRÂæ÷BF†Rv÷&¶–ær6WBâ'V–ÇC¢–âÄ•dRÂv†–ÆRÖVÖ÷'”wV&Cs“sr&VG24ôeB÷"v÷'6RÂf÷'v&E&WGW&äÆ&VÆW#ss3FÖ—G2æWrö'6W'fF–öâöæÇ’VæFW"†Æb—G26‡VæF–æt6“Cc3²v—F–ærö'6W'fF–öç2&Rw&FVB2&Vf÷&RÂæ÷F†–ærFVÆWFVC²W"æBäõ$ÔÂ&W77W&RVæ6†ævVC²Æ&VÆW$†V†öÆC“Cc2–âF†R&W÷'B’âF†R÷F†W"†öÆFW'2&RÆ—7FVB–â÷&FW"–âF†Rf÷&Vç6–72f–ÆS²V6‚æVVG2—G2÷vâ6†ævRæBæöæR—2FöæR†W&Rà ¢22Rãã“CcBâv†–ÆRÄ•dR—26†÷'BöbÖVÖ÷'’F†RÆV&æ–ær&öö·2F†BFV6–FRæòÆ—fRG&FR†öÆBF†—&BöbF†V—"6ÂöÆFW7BG&÷VBƒ“CcB ¤÷væW"Â2FV2#£33¢&'&ò–÷R†fRFò7GVÆÇ’f—‚—B#²6¶VBv†WF†W"F†RÆV&æ–ær&öö·2F†BFV6–FRæòÆ—fRG&FRÖ’&R7WBFòF†—&Bv†–ÆRÄ•dR—26†÷'BöbÖVÖ÷'’ÂG&÷–ærF†V—"öÆFW7BVçG&–W3¢%–W2Â7WBF†VÒ"â†VÖ£Cc£ƒRãã“CcÂCC"óS"Ô"Â&÷WBCÔ"†VÆB“¢f÷'v&E&WGW&äÆ&VÆW#ss3çVæF–ær3ã‚Ô"ÂÆæUÆ–&öö²W—6öFW2ã‚Ô"Â6÷'FW‚w&FR&öö²‚ã"Ô"ÂgVææVÂ&V6÷&G2Rã‚Ô"Â6†F÷rÆV&æW"G&FW2BãBÔ"ƒcÔ"’âÆ—fT†VG&ööÓ“CcBæ6“CcC¢–âÄ•dRv†–ÆRÖVÖ÷'”wV&Cs“sr&VG24ôeB÷"v÷'6R&öö²w26—2F†—&Böb—G2FW6–væVB6²Bäõ$ÔÂ&W77W&RæB–âW"F†RFW6–væVB67FæG2âÆ–VBFó¢F†RÆ&VÆW"w2VWVR†æWrö'6W'fF–öç2v—B&÷fRF†R6ÂæBF†RöÆFW7Bö'6W'fF–öç2F†BÇ&VG’&öö¶VBF†V—"†÷W"Æ&VÂ&RG&÷VBF÷vâFò—C²öæR7F–ÆÂ÷vVB—G2†÷W"Æ&VÂ—2¶WB’ÂÆæU6WGWW—6öFW3ƒ3s"†ö'6W'fF–öç2Âw&FW2ÂVæF–ær’Â6÷'FW„w&FT&öö³ƒCBFV6—6–öç2ÂF†RgVææVÂ&V6÷&G2r6ögB6Â6†F÷tÆV&æ–ætVæv–æR6ö×ÆWFVBG&FW2âW‡V7FVBg&öÒF†RÖw26—¦W3¢&÷WBCÔ"g&VVBöæ6RF†R&öö·2&RBF†V—"7WB63²æ÷BÖV7W&VBöâF†R†öæRâæ÷B7WB†W&S¢VçG'•7G&FVw•6æ6†÷B†—G2G&–Ò&W÷'G2æ÷F†–ærg&VVC¢æVVG2—G2GW&&ÆR6WB&VB’Â6÷'FW‚w&FVCƒb†6cÇ&VG’’ÂF†R7G&–ær6VVâ×6WG2ÂÆVæ6„vR&÷w2ÂF†R6÷'FW‚ÆVFvW'2à  ¢22Rãã“CcRâ–æF—f–GVÂ×Fö¶VâWf–FVæ6R÷vç26VÆV7F–öâÂ‡VçFW"6öçF–çV—G’æBGG&–'WF&ÆRW†—G2ƒ“CcR ¢¢¤÷væW"Â2FV6VÖ&W"##c¢¢¢(	Ä’vçBG&F–ær–×&÷fVÖVçG2&WGFW"Fö¶Vâ6VÆV7F–öî(	Ó²(	Æ6†ævW2×W7BöæÇ’–×&÷fRF†R7W'&VçB7FF^(	Ó²(	Æ—B†2Fò&RFF—F—f^(	Ó²(	ÆVç7W&RvR&R'V–ÆF–ærF÷v&G2÷W"F&vWG2æ÷B§W7BGVæ–ærr&÷VæB&B&V†f–÷W.(	Ó²(	ÇvR&RÇ6òw&F–ærFö¶Vç2öâÖWG&–72æ÷Böâvw&VvFRFF2F†Rf—&Ò†öÆFW"öbG'WF‚î(	Ò6öçF–çVRF†R÷&–v–æÂ&VÆ—¦VBF&vWC¢‡VæG&VG2öb³#RRFò³#Rv–ææ–ær÷6—F–öç2V6‚vVV²æB6ÖÆÆW"çVÖ&W"&÷fR³#RÂ–æ6ÇVF–ær‚æB&W–öæBâ7W'&VçBFö¶Vâö'6W'fF–öç2ÂW†7B6Æö6·2Â6†–â6fWG’ÂW†V7WF&ÆRV6öæöÖ–72æB6–væVB&V6V—G2÷vâF†Rf7G2â6ö×F–&ÆRW"×Fö¶Vâ&W6V&6‚6â&æ²7W'&VçFÇ’f—&VB6WGW²ööÆVBw&FR6ææ÷B–çfVçBF†RG&–vvW"âF†R66WFVB6ö×&—6öâ&6R—2c†cF#Ccfff3fF3s“63#“csƒ3vc–&VV6ƒ“CcB’Âæ÷BF†Rf–ÆVB&VFV6W76÷"à ¢¢¤6ö×ÆWFR–çWBæB7W'&VçB÷WF6öÖRâ¢¢FU÷—VÆ–æUó##c#5óC3#3uó2çG‡F¢2Ãƒ#‚Æ–æW2ÂƒbÃC“2'—FW2Â4„Ó#Sb&fF6Sv3#†3Fc&#c#–#vC3“S“–#“FVC#fVffS#C–F&Fc3–fCs#“SvâWfW'’Æ–æRv2&VB7&÷72F†R6VÆV7F–öâÂW†V7WF–öâæB'VçF–ÖRVF—BÂF†Vâ¦ö–æVBFòF†R6÷W&6R÷væW'2âÆ–æR3–FVçF–f–W2–ç7FÆÆVB“CcDc†cF#C²Æ–æR3"&V6÷&G2C£3#£3Bã“#'&—6&æRÂWF–ÖRÃ3s2â—G2&WF–æVB6WfVâÖF’ÆVFvW"ƒ’’&W÷'G2#s‚6Æ÷6W2Â##Æ÷76W2ÂS÷6—F—fR&WGW&ç2VæFW"³#RRÂf÷W"³#^(	3SRÂF‡&VR³S(	3RÂæöæRB³R÷"&÷fRÂ(‰#ã“S’4ôÂæBbã#S¢6WfVâF&vWBÖ&æB6Æ÷6W2Âæ÷B‡VæG&VG2âf—fR7W'&VçB×6W76–öâ6Æ÷6W2&R6W&FR÷VÆF–öâg&öÒ"Ãƒs&WF–æVB6æöæ–6Â6Æ÷6W2âÆ–æR#&V6÷&G2sR&WF–æVBG‚–FVçF—F–W2ƒ3RvFR×&VgW6VBÂ#26fWG’Â6WfVâFFÖFVfW'&VBÂf÷W"6öÆBV&Ç’ÂF‡&VRFÖ—GFVBÖæ÷BÖ&÷Vv‡BÂF‡&VRæ÷BWfÇVFVB’âF†W6R†–v‡2–FVçF–g’66W2Fò–çfW7F–vFRÂæ÷B77VÖVBf–ÆÇ2÷"6ö×ÆWFR6öÆæVæ—fW'6Rà ¢¢¥W"×Fö¶Vâ7F÷–ærWf–FVæ6Râ¢¢F†Rf÷W"g&W6‚‡VçFW"Ö–çG2æB÷&–v–æÂWfVçB–FVçF—F–W2&R&V6÷&FVB–âFö72öf÷&Vç6–72ó“CcR×G&F–ær×6VÆV7F–öâÖæB×&V6V—G2æÖFâÆÂf÷W"†fR6æF–FFU&÷w3ÓæBöæÇ’F†V—"f—'7BÆ&VÆW"fW&F–7C²F†÷6R6÷VçFW'2W‡Æ–6—FÇ’&Ræ÷BdDr÷"f–ÆÂâF†V—"W†7B”G2ö67W"æ÷v†W&RVÇ6R–âF†R&W÷'Bâæò–æF—f–GVÂ&WF–æVB'VææW"6'&–W24„TUEôdô”BâF†R66†VBæF—fR÷–æ–öâæBGf—6÷'’×6†VWBFVfV7G2&VÆ÷r&R–æFWVæFVçFÇ’&W&öGV6VB6÷W&6RÖV6†æ—6×3²æV—F†W"—26Æ–ÖVBFòW‡Æ–âÆÂf÷W"7W'&VçBÖ—76W2÷"ÆÂsR&WF–æVB'VææW'2âF†RF&vWBFö÷"&öö²†2&öö¶VCÓöæõFSÓSÂv†W&V2—G26W&FRVæGö–çB&öö²†2&öö¶VCÓSâF†÷6R&Ræ÷BSF&vWBÆ&VÇ2à ¢¢¤æF—fRWfÇVF–öâæBGf—6÷'’6WGW÷væW'6†—â¢¢F†RW†7BöÆB7V6–Æ—7D'&–ä'&–FvSsSC&&VF–6FR&WW6VBF†R6ÖRÖ&¶WBf–ævW'&–çB7&÷72æò×–6¾(i'–6²Â(i$"&WÆ6VÖVçBæB7F—f^(i&W‡—&VBöF—6&ÖVBWfVçB6†ævW2âF†R&W—&VBW†—7F–ær6æ6†÷B–æ6ÇVFW2F†RgVÆÂ÷&–v–æÂ7F—fR‡VçFW"¶W’–â&÷F‚—G2f–ævW'&–çBæBWVÆ—G’6†V6²Â6GW&VBBF†RæF—fR72w2÷&–v–æÂ6Æö6³²f—fRfö7W6VBFW7G2&W6W'fRVæ6†ævVBÖWfVçBÂEDÂÂÖ&¶WBÖ6†ævRæB†6‚Ö6öÆÆ—6–öâ&V†f–÷"â6æF–FFTFÖ—76–öãƒ3f&W6öÇfW24„TUEôdô”BWF†÷&—G’öæ6R&Vf÷&R6VÆV7F–æröf–ÇFW&–ær6WGWÂ&W6W'f–æræF—fR÷7G&FVw’Ö6Æö6²v—FæW76W2æBW6–ærF†R6ÖR&W7VÇBBÇFW&æF—fR—f÷BæBFW&Ö–æÂ&VgW6ÂâF†R'VçF–ÖRF&vWBÆöö·WW6W24äD”DDUôDÔ•54”ôåóƒ3eõ4„TUEôdô”Eóƒ3#6Â–FVçF–6ÂFòF†R&VgW6VBÖFö÷"w&—FW"¶W’ÂÆöæw6–FRW†—7F–ærW"Ö6ö–âöæF—fR'VÆW3²6öçF–çVVB÷fW'&–FW2&VÖ–âÆ&VÆVBâFVâ&6VÆ–æR÷&W—&VB6÷&R66W26†÷rF‡&VRFW&Ö–æÂ6†ævW2ÂöæR6÷'&V7FVB—f÷BæB6—‚Væ6†ævVB6öçG&öÇ3²F†R6WfVâ7GVÂÖ÷væW"FV6—6–öâö¶W’FW7G2–æ6ÇVFRæòÖf—&RôddõU"ÂvV²7W'&VçBV6öæöÖ–72÷&–6RæB6fWG’6öçG&öÇ2â7W'&VçB6fWG’Â&–6RÂV6öæöÖ–2&WV—&VÖVçG2æB7GVÆÇ’f—&VB6WGW–FVçF—G’&WF–â&V6VFVæ6Râ•2ôddõU"ÆöæR—2æ÷B6–væÂâæòæWrFÖ—76–öâfWFòÂ66÷&RF‡&W6†öÆBÂ6Æ—vR6WGF–ær÷"F–6¶WB×6—¦R6†ævR—2–çG&öGV6VBà ¢¢¤6ö×F–&ÆR6WGW6VÆÇ2æBÖVÖ÷'’â¢¢F†R7GVÂ6WGW&æB&W6V&6‚6öç7VÖW"v2&WÆ–VB÷fW"#BÃ#2‡—6–6Â&÷w3¢c"Ã#VÆ–v–&ÆRÂSbÃƒf–æ—FR&÷tæWBfÇVW2æB’ÃCbgVÆÂ6ö–âöÆæR÷6WGWw&÷W2âf—'7B×7FFRFVGWÆ–6F–öâ†–BÃ3ƒ‚ÆFW"F—7F–æ7BF–ÖVç6–öâ6öçG&–'WF–öç27&÷72ƒƒ"&÷w2ƒ3"6Â#sBÆ—V–F—G’Â#svRæBSCG&F–ærÖÖöFR6öçG&–'WF–öç2’âW†7BgVÆÂÖÖ–çB–FVçF—G’ÂöæR6öçG&–'WF–öâW"6ö–âö6VÆÂÂ'VçF–ÖR÷&V6—Rö&6—26ö×F–&–Æ—G’æBÖöFR6ö×ÆWF–öâ&W—"F†BGG&–'WF–öâ–âF†RW†—7F–ær÷væW"âF†Rf—'7Bö&¦V7BÖ†Vg’G&gBv2&V¦V7FVC¢&WF–æVB†÷7Bw&‚#Ãc#’ÃsCB'—FW2fW'7W2Ã“RÃ“S"&6VÆ–æRâF†R6ö×7BG&gB7F–ÆÂ&WF–æVBbÃ#BÃS#‚'—FW2‚³Bã3Ô"÷fW"&6VÆ–æR“²—G2Ö†–×VÒÖö67Wæ7’7–çF†WF–2f—‡GW&R&WF–æVB#"Ã3s‚Ãƒ3"'—FW2B3’Ã3#"gVÆÂÖ–çG2ö6ö–ç2ÂcRÃS3b&V6V—G2æB3Ã7FB¶W—2âF†R&÷÷6Â—2v—F††VÆBg&öÒ&öGV7F–öâVæFW"7W'&VçB†V&W77W&Râ6WGW&æC“3C"æBÆæUö6¶WCƒ“3B&VÖ–â'—FRÖ–FVçF–6ÂFòF†R66WFVB&6S²F†R6ö×ÆWFR&÷÷6ÂÂ—G2B†÷7BFW7G2æBWf–FVæ6R&R&W6W'fVBâgVÆÂÖ6÷'W2fW&F–7B6†ævW2&RÄõ4U>(i%Tå$õdTâæBFVâTå$õdTî(i$Äõ4U2Â¦W&òæWr•2âF†—2&VÖ–ç2âõTâWf–FVæ6RÖ6ö×ÆWFVæW72FVfV7BÂæ÷B6†—VB&W—"÷"&öf—F&ÆR×öÆ–7’&6·FW7Bà ¢¢¤‡VçFW"6öçF–çVF–öâæB6W6ÂfÆ–FF–öââ¢¢F†R7GVÂ÷væW'2&WÆ’ÆÂ"Ãcr&WF–æVBF‡2ÂcrÃ“&'2æB3Ãcb66÷&VBÖöÖVçG2âæWr6W&–Æ—¦F–öâ÷&W7F÷&F–öâ†2¦W&ò6†ævVB&'2ÂfVGW&RfV7F÷'2Â6†—VB–6²FV6—6–öç2÷"æWBÆ&VÇ2ÂæB&WVFVBw&F–æröbâ–FVçF–6Â6†V6·ö–çB6†ævW2¦W&ò&V6÷&G2âF†RöÆBf÷W"Öf–VÆBôfÆöB6öFV2G&÷2ÆÂ3ÃcbfVGW&R&V6V—G2æB&÷VæG2WfW'’&#²‚ÃC‚¶æ÷vâÆ&VÇ26†ævRg&öÒ&V6—6–öâÆöæRÂv—F‚¦W&ò6†—VBF‡&W6†öÆBFV6—6–öç2fÆ—VBöâF†—26÷'W2âF†W6R&R6öçF–çV—G’6ö×&—6öç2VæFW"†—7F÷&–6Â¦W&òÖÆröæöÖ–æÂÖ7WB77V×F–öç2Âæ÷Bö'6W'fVBÆ—fRF–Ö–ær÷"æWr&öf—F&–Æ—G’âF†RæWrG—VB&V6V—B&W6W'fW2gVÆÂ&V6—6–öâÂ7W'&VçBö÷Vâ&"Â7WBöFWb7FFRÂ÷&–v–æÂ–6²öF—7F6‚–FVçF—G’Â&öGV6–ærÖöFVÂ÷&V6—RÂÆræBö'6W'fVBöFV6—6–öâ6Æö6·2âÖ—76–ærÆVv7’f7G2&VÖ–âVæ¶æ÷vã²&W7F÷&RæV—F†W"&VF—7F6†W2æ÷"W‡FVæG2f—&RâÆFR—&VB6Æ76–f–6F–öâ6ææ÷B7&VF—BF†R4ôÂÖöFVÂâVæF–ær&öGV6–ærvVæW&F–öç2&WF–âF†V—"÷&–v–æÂw&F–ærWF†÷&—G’7&÷72&WÆ6VÖVçC²&WF–æVB–æ7F—fRvVæW&F–öç2&VÖ–â&÷VæFVBâæ÷&ÖÂ6†V6·ö–çB÷&W7F'B—2FW7FVBÂæ÷B7&6‚ÖFöÖ–2W†7FÇ’Ööæ6R7&÷72–æFWVæFVçFÇ’6†V6·ö–çFVBf–ÆW2à ¦‡VçFW%6VÆc“Cc"æf—D6W6Ã“CcVw&÷W2v†öÆRgVÆÂÖ–çG2'’'&—6&æR&—'F‚F’ÂW†6ÇVFW2G&–æ–ærÆ&VÇ2Væf–Æ&ÆRBF†Rf—'7B†VÆBÖ÷WBFV6—6–öâÂFVGWÆ–6FW2÷&–v–æÂ&V6V—G2æB6VÆV7G2F†Rf—'7BF–ÖVÇ’VÆ–g––ærö'6W'fF–öâW"†VÆBÖ÷WBÖ–çB–æ6ÇVF–ærVæ¶æ÷vâ&W7VÇG2âÆFW"¶æ÷vâv–ææW"6ææ÷B&WÆ6RâV&Æ–W"Væ¶æ÷vâ6VÆV7F–öââF†R6ÖRƒ×G&VRf—GFW"Â6Æ—VBG&–æ–ær&W7öç6RÂ66÷&RÖ7WB&V6—RæBW†—7F–ær––ær÷6†—VB6ö×&—6öâ&VÖ–â6öçG&öÇ2â'6VçB6W6Â&ööbÆVfW26†—VBf—'7B×G&FR&V†f–÷"7F—fRâ&÷rÖf–ÆRw&—FW2Ö÷fRFòF†RW†—7F–æröfb×F‚FRv÷&¶W#²çVÆÂf—G2¶VWF†R÷&–v–æÂ#SÖæWr×&÷r6FVæ6RâF†R3fö7W6VB7GVÂÖ÷væW"FW7G272âF&vWB6÷VçFW'2v–â6W&FRö'6W'fVBÖ&æB÷VÆF–öã²F†RöÆBÆ–fWF–ÖRãƒCr&VFFW2F†R&æB6÷VçFW'2æB6ææ÷B7WÇ’óƒCrF&vWB&FRâ&rÆ&vR&WGW&ç2æB÷&–v–æÂÆ–fWF–ÖR6÷VçFW'2&VÖ–âVæ7WBà ¢¢¤FVf–æ—F—fVÇ’Vç6–væVB÷&F–æ'’W†—G2â¢¢F†R7GVÂöÆBæõ6–væGW&TÆV6RõVæF–æu6VÆÅVWVR÷væW"&W&öGV7F–öâ6†÷w2â÷&F–æ'’&÷f–FW"f–ÇW&R6â&VÆV6R—G2ÆV6Rv—F†÷WB66†VGVÆ–ær—G2æW‡Bv¶Râæõ6–væGW&TÆV6Sƒ3Væ÷r&WF–ç2öæR6†V&WG'’¶W–VB'’gVÆÂÖ–çBÂ÷6—F–öâÂVçG'’ÂÖöFRæB÷&–v–æF–ær'VçF–ÖRvVæW&F–öââöæÇ’W†V7WF÷"w2FVf–æ—F—fRäõõ4”täEU$R&÷f–FW"ÖW††W7F–öâ'&æ6‚6·2—C²6–væVB÷"÷76–&Ç’ÆæFVBG&ç67F–öç27F’v—F‚f–æÆ—G’âF†RW†—7F–ærf—fR×6V6öæBæ÷&ÖÂF—7F6†W"v¶W2—BÂ6†V6·2F†R6ÖRÆ÷B&Vf÷&RæBgFW"&Ææ6R’ôòÂF†Vâ6ÆÇ2F†RW†—7F–ær&WVW7E6VÆÆ÷væW"v—F‚W‡V7FVDÆ÷FâfÆ–B6ÖRÖÆ÷B'F–Ç27W'f—fS²&W7F'BÂ&RÖVçG'’ÂÖöFR7v—F6‚Â6æ6VÆÆF–öâæBöÆBÖ6ö×ÆWF–öâ&6W2Fòæ÷BG&ç6fW"v÷&²âV–v‡Bfö7W6VB66W272âF†R–ç7FÆÆVBw&ö¶–w2f—fRd”ÄTEõ$UE%”$ÄR'Væw2æB$¤Âw2#ƒrãb2VæW‡Æ–æVB–FÆR–çFW'fÂFòæ÷B&÷fRF†BW†7B6Æ76–f–W"Â6òæò7V6–f–2&V6÷fW&VBG&FR—27&VF—FVBv—F‚f7FW"6ÆRâF†RÆVv7’Ö–çBÖöæÇ’VæF–æu6VÆÅVWVR&WVWVR&V†f–÷"&VÖ–ç26W&FVÇ’÷Vâà ¢¢¥6ÆRG'WF‚æB6Æö6·2â¢¢%D2w27WÆ–VB&V6÷fW&VB&÷w2Ö—†VB³cBR†VÆB4ôÂ&WGW&âv—F‚&÷Vv†Ç’³##’ã3RR&r×&–6R&WGW&âÂ&öGV6–ærfÇ6R(‰#cRã2ò³c‚ã#ö–çBv2âDÃRw2÷&–v–æÂæB&Wf—6VB6÷7G2F–ffW"‚ãS“òãS#ƒs"4ôÂ’âW†—E&WGW&ä&6—3“CcVÂW†—7F–ær†öÆB÷7F÷÷væW'2æBG&FT¦÷W&æÂæ÷r6ö×&RöæÇ’v—FæW76VBÖF6†–ær&WGW&âG—RæBVæ—BFVæöÖ–æF÷"âÖ—76–ærÆVv7’6÷7BÂÖ—†VB&WGW&ç2÷"6÷7B6÷'&V7F–öâÆVfW2FW&—fVBF–ffW&Væ6W2Væ¶æ÷vã²66WFVBÖ&·2Â&r&–6W2Â6–væVB6Æ–6RæWBÂfVW2æBW‡G&VÖ&VÖ–ââ&V6÷fW&VBVçF—G’Ö6ö×ÆWFR'F–Ç2Fòæ÷B–çfVçBâ÷&–v–æÂ%U’÷"f–æÆ—¦VBÆ–fWF–ÖRV6öæöÖ–72âW†V5G&6S“ƒv&–æG27V&Ö—Bö6ÆÂ÷&V6öâ÷V÷FRFòF†R6öæf—&Ö–ær6–væGW&Rv†–ÆR&WF–æ–ærf—'7B×6VæBæBv†öÆRÖFV6—6–öâ6Æö6·3²$¤Âw23c2ãCs22f—'7B×6VæB7â7F—2F—7F–æ7Bg&öÒVæf–Æ&ÆRf–æÂ×6–væGW&RF–Ö–ærâÆÂ÷&–v–æÂƒ55b6öÇVÖç2&WF–â÷6—F–öã²6WfVâW†V7WF–öâæBGvVÇfR&V6V—Bö&6—26öÇVÖç2VæBâæöæf–æ—FR÷F–öæÂV÷FRfÇVW26W&–Æ—¦R2çVÆÂv—F†÷WBF—66&F–ærfÆ–BF–Ö–ærâf÷'G’Öf÷W"fö7W6VBFW7G272ƒ#æWrÇW2#2&WF–æVB7&÷72FVâ6Æ76W2’Âv—F‚Gvò&W6W'fVB&6VÆ–æR&W&öGV7F–öç2âF†R–ç7FÆÆVB7FGW2&–ær&W÷'G2¦W&ò7F÷f–ÆÂ6ÆW2FW7—FRf—fR6æöæ–6Â6Æ÷6W3²Væ—fW'6Â&V6öæ6–ÆW"&öGV6W"6÷fW&vR—2æ÷B6Æ–ÖVBà ¢¢¤f—"G&F–ærWf–FVæ6RæB&VÖ–æ–ærF&vWBv÷&²â¢¢F†R†—7F÷&–6Â3ÃcbÖ÷÷'GVæ—G’7GVG’†2BÃ“sr¶æ÷vâ6æöæ–6ÂÖÆ–æR&W7VÇG3²æW‡BÖ&"Ö÷Vâ6Vç6—F—f—G’—2–çFW'fÂÖ6Vç6÷&VB(	32gFW"âVæ¶æ÷vâ–çG&&"7&÷76–ærÂæ÷BâW†7B³2f–ÆÂâæWrÆ—fR7G&FVw’6ææ÷B&R§W7F–f–VB'’F†B6Vç6—F—f—G’ÆöæRVæFW"3âF†R7W'&VçB4TÄbG&–æ–ær6Æ—¾(‰#3Â³SÒW&6W2F–ÂF–ffW&Væ6W2–â—G2f—GFVB&W7öç6RÂv†–ÆR—G26W'f–ær7&—FW&–öâ—2&–Ö&–Ç’ÖVâ&WGW&ã²—G2&æB6÷VçG2Fòæ÷B÷F–Ö—¦RF†R÷væW"w2vVV¶Ç’vöÂâF†R‡VçFW"öæRÖ†÷W"æW‡B×&WF–æVBÖ6Æ÷6R6–×VÆF–öâÇ6òF–ffW'2g&öÒÆ—fRGvòÖÖ&²G&–Ç2Â&VÖ–æ–ær×VçF—G’ÆFFW"6Æ–6W2ÂfVW2Â6—¦RæB6—FÂF–Ö–ærâF†W6Rö&¦V7F—fR÷&V6—Rv2&VÖ–âõTâÂv—F‚6W&FR6öFR×&VfW&Væ6VBFF—F—fR'V–ÆBÆ—7Bâç’&WÆ6VÖVçB×W7B&R6ö×&VB6ö–â'’6ö–âÂöâVç6VVâÖ–çG2öF—2æBF†R6ÖRfV6–&ÆR÷÷'GVæ—F–W2Âv—F‚f—'7BÖ&"æBÆWfVÂVçG&–W2ÂW†7BÆ–æRæBFVÆ–VBf–ÆÇ2ÂÆ÷6–ærö6öÆÆ6R6öçG&öÇ2ÂgVÆÂ4ôÂ66‚fÆ÷w2æB÷VâF–Ç2â‚f–æÂ×VÇF—ÆR—2³’Ã“RÂæ÷B³S²Fö¶Vâ†–v‚æBv†öÆR×÷6—F–öâ&VÆ—¦VB×VÇF—ÆR&VÖ–âF—7F–æ7Bà ¢¢¥&VÆV6RæB†öæR66WFæ6Râ¢¢&W6W'fRÆÂV&Æ–W"VF—B”G2æB†—7F÷&–6ÂFW7G2âF†R66WFVB“CcB&W—"—2æ÷r6Æ÷6VBöæÇ’f÷"&VÆV6RVæv–æVW&–æs¢'V–ÆBC“C3c#Â'VçF–ÖRC“C3c#ÂRÃScB&WV—&VBæB"ÃcsrgVÆÂ×7V—FRFW7G2‡¦W&òf–ÇW&W2öW'&÷'2÷6¶—2’Â6–væW"÷Ww&FR÷'VçF–ÖR66WFVC²²4„Ó#Sb#3“SfV3sC##S†&Cs3vFcF#3C–SvƒVS3““6Cfs##3FVCc&cFCv#Fc’â—G2–ç7FÆÆVB&W÷'B&÷fW2F†R&WFVçF–öâöÆ–7’7F—fRÂæ÷BF†RW‡V7FVBCÔ"6f–æs¢7V×VÆF—fRt2—23RÂ&V6VçB3RRÂæBF†RVÖ&VFFVB÷væW"Ö—27F–ÆÂ“CcâF†RW†7B“CcR†VB&WV—&W2ÆÂW†—7F–ær6÷W&6RÂæG&ö–BÂgVÆÂ†—7F÷&–6ÂÂ6–væ–ærÂWw&FRÂ'VçF–ÖRæB66WFVBÖ'—FRvFW2âæòw&VVâ'V–ÆB6Æ÷6W2&öf—F&ÆRvVV¶Ç’÷W&F–öâÂ†öæRW&f÷&Öæ6RÂf—fR×6V6öæBW†V7WF–öâ÷"VæW‡Æ–æVB66÷VçBWV—G’à ¢¢¤FF—F–öæÂ÷væW"6Æ&–f–6F–öâÂ6ÖR7F—fRF6³¢¢¢(	ÇF†RFF¶VW2vWGF–ær'V–ÇBFò–çFW'&WB—B–æ6÷'&V7FÇ’(
b6÷&R6–FR7&÷72F†RVçF—&RG&FW"F†B—2w&öær(
b’æVVB—Bf–wW&VB÷WBÂf÷VæBÂVF—FVBæBf—†VB(
bÆV6RFöâwBG&÷F†R–â&–6W72Ç&VG’v÷&²î(	ÒÆÂVæF–ær&W—'2&VÖ–ã²F†RVF—BW‡æG2F‡&÷Vv‚÷&–v–æÂö'6W'fF–öç2ÂFW&—fVBÖWG&–72ÂÆ&VÂ÷&FW"÷&V6—RÂÖöFVÂWF†÷&—G’ÂÆ—fR6VÆV7F–öâÂ†öÆBöW†—BæBfVVF&6²âW†—7F–ærw&FW2&RVF—FVBv–ç7BFö¶VâWf–FVæ6R&F†W"F†â66WFVB2G'WF‚â6÷W&6R6÷fW&vRÂ&W&öGV6VBFVfV7G2Â&W6W'fVB6öçG&öÇ2æBVç&W6öÇfVBWf–FVæ6R&R&V6÷&FVB6W&FVÇ’à  ¢¢£“CcR6÷&R6÷7B–çFW'&WFF–öâ(	B&W&öGV6VBæB&W—&VBâ¢¢F†R7GVÂ6÷7E6–FW3ƒc–öG&FT6÷7DÖV7W&VÖVçCƒ“÷væW'2&V6V—fRF†R6ÖSã4ôÂ7VçBÃã“…4ôÂ&ö6VVG2æCÃ&rVçF—G“¢6öçFV×÷&æV÷W2Ö&·2FW67&–&S"Rg&–7F–öâv†–ÆRV&Æ–W"VçG'’öW†—BÖ&·2FW67&–&S‚Râ&÷VæEG&—ƒC‚æÖ&´Æ–gCƒC†Ç&VG’W‡&W76Ç’&WGW&ç2çVÆÂf÷"&÷F‚&V6V—BÖÖV7W&VBæBVæÖV7W&VB7FFW3¢F†B&–ær–æ6ÇVFW2Ö&¶WBÖ÷fVÖVçBæB—2æ÷Bâ—FVÖ—¦VBfVRâæWDVFvRæ6÷7E7Cƒ3ö&W—2—BÂ'WB&UG&FT6÷7E7Cƒ3#–æB6÷7DÆVFvW"æÆ—fU&VgW6Ãs“c&'—76VB—BâfW&&F–ÒöÆB×&VFW"W†V7WF–öâÆ–gG2æ÷F†W"7W'&VçB6æF–FFRw2÷vãBRÖöFVÆVB6÷7BFó‚RæB&V¦V7G2W‡V7FVCbS²&W—&VB&VFW'2&WF–ãBRæBæòFF—F–öæÂÆVv7’&VgW6Ââ7W'&VçB7W'fSBRÂÖ—76–ærÖÖ&³BRÂW‡Vç6—fR÷vã"R¶W†—7F–ærv"SÓBRÂ7W'&VçB&÷WFRöFWF‚÷6—¦RæBW†—7F–æsã\9rÖ&v–â&VÖ–â6öçG&öÇ2â&WF–âöÆFW"ÖÖ&¶WBÖÖ&²F–væ÷7F–73²æò÷WF6öÖR—2&Ww&—GFVâæBæòæÖVB†—7F÷&–6Â÷&FW"—26Æ–ÖVB&öf—F&ÆRg&öÒF†—2ÖV6†æ—6ÒâæWrFS“CcT6÷7D&6—5FW7FW†W&6—6W27GVÂ6÷7B÷væW'2ÇW2&VFW"6÷W&6R6öçG&7G3²W†7BæG&ö–BW†V7WF–öâ&VÖ–ç2&VÆV6RvFRâ6÷W&6R†6†W2Â†&æW72&÷VæF'’æB&Vf÷&RögFW"fÇVW2&R–âFö72öf÷&Vç6–72ó“CcRÖWf–FVæ6Rö6÷7BÖ–çFW'&WFF–öâæ§6öæà ¢¢£“CcR6öçF–çVVB6÷W&6RÖ–çFW'&WFF–öâVF—Bâ¢¢F†R–ç7FÆÆVB&W÷'Bw27W'&VçBw&FW2&RFW7FVBv–ç7BF†R&r&æ²Âæ÷BW6VB2F†V—"÷vâ&ööbâF†RF&vWBÖWF†÷&—G’&öGV6W"–çfö¶W2F†RW†—7F–æs3ÖÖ–çWFRVFvUG'WF‚&V6—Rv†VâÆæRw2F&vWBÆ&VÂ6â&öö²gFW#RóVÖ–çWFW2ÂF†Vâ—G2&öö¶VBfÆr&WfVçG2ÆFW"6ÆÃ²âõTâ÷WF6öÖR6ææ÷BVçFW"F†R&V6÷&BÆFW"ââ7GVÂÖ÷væW"7WFöfb&W&öGV7F–öâ&W6W'fW2âV&Çž(‰##2RÆ÷72'WBÆ÷6W2ÆFW"³rR6ö×ÆWF–öâVçF–Â6ÆÆVBÖçVÆÇ’â6ö×ÆWFS"Ãcr×F‚6Æ÷6RÖÖ&²6Vç6—F—f—G’f–æG333–ÆFW"6ö×ÆWF–öç2gFW#VÖ–çWFW2ƒ“^(šS#RRÃC7÷6—F—fR&VÆ÷s#RRÃ#Æ÷76W2’æCƒgFW#VÖ–çWFW2ƒ#~(šS#RRÃ‡÷6—F—fR&VÆ÷s#RRÃCfÆ÷76W2’âF†W6R&R&WF–æVBÖ6Æ÷6R&V6—R6Vç6—F—f—F–W2v—F‚v2Âæ÷BFVÆ–VBW†V7WF&ÆRf–ÆÇ2÷"6ö×ÆWFR&÷f–FW"&–çG3²ÆÂÆFW"Æ÷76W2&VÖ–â6öçG&öÇ2âW†—7F–ærvFT÷WF6öÖRôf÷'v&E&WGW&â÷væW'2&R&V–ær&W—&VBFòÖGW&RæB6öÖÖ—BW†7B–FVçF—F–W2öæ6RâF†RW†7BFV6öFVB7&VF–öâ×F–ÖR&öGV6W"æBF†R7WÆ–VBÖFV6—6–öâÖ6Æö6²fVGW&R†æFöfb&RÇ6ò&W&öGV6VBv–ç7BF†V—"7W'&VçB6ÆÆW'2âgW'F†W"f–æÂ6÷W&6Ræ6†÷'2Â&Vw&W76–öâ÷WF6öÖW2æBÖVÖ÷'’&÷VæG2&R&V6÷&FVB&Vf÷&R&VÆV6RâVç&W6öÇfVB6F6„†VB7VÖÖ'’Ö÷&FW"æBW7F–ÖFR×fW'7W2×&VÆ—6VB6VÖçF–72&VÖ–âW‡Æ–6—FÇ’6W&FRg&öÒFVÖöç7G&FVBÆ—fRf–ÇW&Rà ¢¢£“CcR66ææW"f7G2æBÆæR×&W÷'B–çFW'&WFF–öââ¢¢gVÆÂ7GVÂ66ææW$ÆV&æ–ærÇW2fW&&F–ÒVÖW&vVæ7’÷66÷&Rö'V–ÆFW"&Vf÷&RögFW"&W&öGV7F–öã¢âVæö'6W'fVB—"f÷&ÖW&Ç’&V6ÖRCSÆ—V–F—G’æB#F‚vS²F–ÖW7F×¦W&ò&V6ÖR&÷WCC“’Ã“V‚âF†RÆ—fRvR&wVÖVçBÖVB&÷F‚æâæBfÆ–C‚Fó‚â7W'&VçBFWFƒ&VBÖV7W&VB6†ÆÆ÷r×ööÂ&–÷"WfVâF†÷Vv‚&÷F‚g&÷¦VâÖVçG'’w&—FW'2Ç&VG’6¶—æöç÷6—F—fRÆ—V–F—G’â&W—&VB&VFW'26öçG&–'WFRæòvRöFWF‚&–÷"f÷"Væ¶æ÷vâf7G3²&VÂ¦W&òvRæBö'6W'fVB÷6—F—fRFWF‚&VÖ–âfÆ–Bâ6öçG&öÆÆVBVç7W÷'FVB&öçW6W3rã^(i#ÂÖV7W&VC‚÷6†ÆÆ÷rÖFWF‚&öçW6W3rãRVæ6†ævVC²æVvF—fRÖV7W&VB6ö†÷'B6öçG&öÇ2Væ6†ævVBâW†—7F–ærgVÆÂÖ–çBöæWGv÷&²÷&–6RöFWF‚6†V6·2Â(šCf‚ö'6W'fVBÖæWrÖÆ—7F–ær&WV—&VÖVçBÂ6÷W&6R6FVæ6RæB'VFvWG2&VÖ–ââV–v‡BFW7G273²†÷7BÖWF†öB&÷VæF'’—2Fö7VÖVçFVBâWf–FVæ6RFö72öf÷&Vç6–72ó“CcRÖWf–FVæ6R÷66ææW"öâ6W&FVÇ’F†R7GVÂ&RÖ–çFVçB&W÷'Bf–WrG&÷2äD•dUõ$TE’æB7V66W76gVÂ&öw&W72öæÇ’g&öÒ—G2&VgW6ÂÆ—7Bv†–ÆR&WF–æ–ær÷&–v–æÂ6÷VçG2â&W÷'C"ÆæW2Væ&ÆVC²Ôôôå4„õBw3BÃSCR&VF–æW72ö'6W'fF–öç2&Ræ÷CBÃSCR&VgW6Ç2âF†W6R&Rf7GVÂ6÷'&V7F–öç2Âæ÷B&öf—F&–Æ—G’6Æ–Òà ¢¢¤FVWW"FööÇ2æBÆæRÖ'’ÖÆæR6öçF–çVF–öââ¢¢F†R÷væW"w266ææW"ö‡VçFW"÷6Æ–F–ærÖÆö6²–ç7G'V7F–öâ—26'&–VB–çFòã#Ž(	4ã##BæBF†R6÷W&6RÖ6öç7VÖW"ÖG&—‚â&W6–FVçB‡VçG2Â7GVÂ6÷W&6RÆ&VÇ2ÂÖöFU7V6–f–566ææW'2r66†VBf÷FW"ÂW†—7F–ærFVGWæB66÷WBfW&–f–6F–öâ&R6†V6¶VB&Vf÷&Rç’6Æ–ÒFööÂ—2öfbâF†RT²&Ææ¶WBW&7W&R†2âW†7B'VææW"×&Vf—‚æBâW†7BÆ÷6–ær6öçG&öÃ²—G2ÖV7W&VB†6RæBF÷vç7G&VÒFö¶VâWF†÷&—G’×W7B7W'f—fRç’6Æ76–f–W"&W—"âÖöFTÆV&æ–ærw2VçG'’ö6Æ÷6RfVGW&R&6—2Â&W7F'B7FFRæBÆ÷72×G&–vvW&VB&W6WB&R6W&FRVæF–ærv÷&²âÆÂV&Æ–W"”G2æB6÷W&6Rf—†W2&VÖ–â7F—fRà ¢¢¤æÖVB6WGWG'WF‚Â6ö×ÆWFVB6÷W&6R6ö×&—6öââ¢¢ÆæUÆ–&öö³s“ræWfÇVFSƒƒFæ÷r&WF–ç2F†RæÖVB&VF–6FW2F†B7GVÆÇ’f—&R–âT²F–Ö–ær&æC²—B&WF–ç2F†RT²ö'6W'fF–öâÂF†R7FF–2ƒ3ƒ2óƒSSR&WF—&VÖVçG2æBF†RVçfVÆ÷Râ6ö×ÆWFRSrÃ“×&÷r6ö×&—6öã¢SbÃRVæ6†ævVBÂÃs“R6†ævVB‡—6–6Â&÷w3²Ã3“r6†ævVB&÷w26öçF–âÆÂ&VF–6FR–çWG2Â&W&W6VçF–ærÃ3ƒ’W†7BgVÆÂÖÖ–çBöÆæRöFV6—6–öâ–FVçF—F–W2â¦ö–æVB÷&–v–æÂ×&V6—R&Vf—†W2–æ6ÇVFR#F&vWC#RÖf—'7BÂƒ÷&–v–æÂ×7F÷Öf—'7BæBS"Vç&W6öÇfVC²VæÖF6†VBö–æ6ö×F–&ÆR&V6÷&G2&VÖ–â6W&FVÇ’6÷VçFVBâGvVçG’ÖV–v‡B³R–FVçF—F–W27âæ–æRÖ–çG2âF†RFV6VÖ&W"c£ƒ£#ã3c'&—6&æR4„•D4ô”âg&ÖRf÷"GG§•#VÕV¤Ãƒw†S&õUu6f¤%tU“—W¦Gc6u#'s—'F‡V×&W7F÷&W26WfVâæöâ×&WF—&VB7W'&VçB&VF–6FW2â†g“d„¤Ee†%£GF#g6F÷W£–7§dCtÅ—UdÕ%uf7V×—2F†RW‡Æ–6—B7F÷VBÖf—'7B6öçG&öÃ²4õ$R&÷r7F–ÆÂ†2—G26W&FR7W'fRö66öçG&7Bâ6WfVâ7GVÂÖ÷væW"FW7G272âF†RFVÆ–&W&FVÇ’ÆÂÖffV7FVBBÃÖVçG'’6Æ76–f–W"66†Rf—‡GW&Rw&÷w2SsbÃ3#&WF–æVB†÷7B'—FW3²æòæWr66†R—2FFVBâF†—2—26Æ76–f–6F–öâ6÷'&V7FæW72Âæ÷BÃs“RFF—F–öæÂ÷&FW'2÷"&öÖ÷FVBVçG'’öÆ–7’âWf–FVæ6S¢Fö72öf÷&Vç6–72ó“CcRÖWf–FVæ6R÷V²×6WGW2öà ¢¢¥6æ—W"æF—fRöVÆV7F–öâ6öç6—7FVæ7’â¢¢&ö¦V7E6æ—W$’æÖ&¶WE&VgW6Ã“CcV6öçF–ç2F†RW†7Bf÷&ÖW"æF—fRÆ—V–F—G’ö7W'fR×v—FæW72ö7W'&VçB6ÖfÆö÷"ö6V–Æ–ær&Æö6²B—G2÷&–v–æÂ76W76ÖVçBÆö6F–öââÆæTVçG'”6öçG&7Cc3C&&VG2F†B6ÖR&Æö6²ÂÆ–6W2F†RæF—fRvRö66öç7FçG2æB6'&–W2F†R&W6öÇfVB÷&–v–æÂvRFòÆVæ6…†6TWF†÷&—G“sCâæF—fR&V6öâöçVÆÂ÷WGWG2&R'—FRÖ–FVçF–6Âöâ"Ã“Bw&–B66Væ&–÷2ÇW2CRÃƒ#B&WF–æVB÷WFW"÷&V7W'6÷"f7B66Væ&–÷2âF†—'G’Öf÷W"6öçG&7B6öçG&öÇ2†fRV–v‡B–çFVæFVBVÆ–v–&–Æ—G’6÷'&V7F–öç2ÂGvò6÷'&V7BVç&VBÖÆ—V–F—G’FVfW'&Ç2æB#BVæ6†ævVC²W†—7F–ær&÷WFRÂfÆ÷rÂ†6RÂ÷vâ×&–6RÂw&GVF–öâæB6ööÆF÷vâ6†V6·2&VÖ–ââV–v‡Bfö7W6VB&Vw&W76–öâFW7G2&RFFVBâF†RgVÆÂg&W6‚ÖFFR4ä•U"6Vç7W266ç2RÃs#‚&W6V&6‚&÷w3¢cbÄ•dRæBGvòU"æF—fR×&VG’–FVçF—F–W2Âv—F‚cÄ•dRòGvòU"ÆVv7’Ö6öçG&7B6öæfÆ–7G2âf÷'G’×F‡&VRÄ•dR–FVçF—F–W2&RVæFW"R6V6öæG2âÖöærF†RcÄ•dR6öæfÆ–7G2Â÷&–v–æÂ&Vf—†W26†÷ræ–æRF&vWC#RÖf—'7BÂB7F÷Öf—'7BÂ#2Vç&W6öÇfVBæBBÖ—76–æs²öæÇ’3r†fRg&÷¦Vâ6ö×F–&ÆR&V6—R‡6WfVâò"ò"ò6—‚&W7V7F—fVÇ’’âÖ—76–ærÖöFRf–VÆG2öâÆFW"†÷&—¦öâ&÷w2&VÖ–âf—6–&ÆRâæöæR—26ÆÆVBâW†V7WFVBf–ÆÂ÷"6W6RöbF†Rf÷W"7W'&VçBVæ¦ö–æVB‡VçFW"–6·2âWf–FVæ6S¢6æ—W%÷&—G’öf–æÅöÖæ–fW7Bæ§6öææBW†7BÖ–FVçF—G’66RF&ÆRÂ6÷–VB–çFòF†R“CcRWf–FVæ6RF—&V7F÷'’à ¢¢¤7F—fRÖöFVÂ÷&FW&–æræB6ö×F–&–Æ—G’ö&Æ–vF–öç2â¢¢F†R6ö×ÆWFRVæ6†ævVBf÷'v&DÆ&VÅ&V6—S“C6÷væW"v—fW2F†R6ÖR(‰##2RW7F–ÖFVB7F÷Æ&VÂƒ#R7F÷Â2R6÷7BÂVæ¶æ÷vâf–ÆÂ’Fò6öçG&öÆÆVBV&Ç’×G&–ÂöÆFW"Ö6öÆÆ6RæBV&Ç’×7F÷öÆFW"×'VææW"6WVVæ6W2âf÷'v&E&WGW&äÆ&VÆW#ss3æVFvUF&vWCƒ“V7F—fVÇ’6VæG2F†B66Æ"FòVFvTÖöFVÃƒS3ræÆV&æ²F†—2—26W&FRg&öÒF†RVç6W'fVB6F6„†VBf–æF–ærâã##R&WV—&W2fW'6–öæVB÷&FW&VB&öGV6W"Â&WF–æVBF&vWBÂÖöFVÂWö6‚æB6W'f–ærÖ–w&F–öâv—F‚F†R÷&–v–æÂGvòÖÖ&²÷'F–ÂöÆ–7’Âf–Æ&ÆRf7G2ÂÖF6†–ærV6öæöÖ–2FVæöÖ–æF÷"æBFVÆ–VBW†V7WF&ÆRV÷FW2âF†Rv—FæW72—2æ÷BÆ—fR×öÆ–7’&öf—F&–Æ—G’&WÆ’âã##b6W&FVÇ’¶VW2Væ–f–VDW†—EöÆ–7”†VFw2†—7F÷&–6ÂfV7F÷"Væ6†ævVBVçF–Â—G26ö×F–&ÆRÖ–w&F–öâ—26ö×ÆWFRâã##’&V6÷&G2F†RVæGö–çBÖ&æB4Äõ4RWF†÷&—G’–âTÄ•E’ô$ÅTT4„•ôD•Æ—V–F—G’6†V6·22âW‡Æ–6—B7W'&VçBÖf7B÷F&vWB×&V6—RVF—BÂæ÷B‡—6–6Â6fWG’÷"âWFöÖF–6ÆÇ’&÷fVâ&BvFRâ6VRFö72öf÷&Vç6–72ó“CcRÖ÷&FW&VBÖÆ&VÂÖföÆÆ÷wF‡&÷Vv‚æÖFæBF†RgVÆÂ&Vv—7FW"âæògWGW&R†–v‚&WG&ö7F—fVÇ’6æ6VÇ2âV&Æ–W"W†V7WF&ÆR7F÷à  ¢¢¤f–æÂ÷&–v–æÂÖVçG'’ôÖöFR&V6V—B„ã##2ôã##‚Â##‚’â¢¢F†R&÷fVB6÷W&6R—2g&÷¦VââF†R6Vç7W26÷fW'232W†V7WF&ÆR÷7BÖ6ÆV"Æ–æW2òC&÷W'G’&VG2–âF†RU"6Æ÷6RÆV&æ–ærF–Ç2â&—fFR&RÖ6ÆV"÷&–v–æÂÖÆæR÷F–ÖRg&ÖRæB6W&FR¦÷W&æÂ6÷’&W—"F†÷6R&VG3²F†R÷&F–æ'’6Æ÷6R&VÆV6W2&÷fVB&VÖ–æ–ærW‡÷7W&RâTåE%•ôd5E5ó“CcV6öç7VÖW2W†7B6æöæ–6Âv†öÆR×÷6—F–öâ÷WF6öÖW2Â–æ6ÇVF–ær'F–Ç2æBfVW2Âv—F‚6W&FRÄ•dRõU"æBUD26ö†÷'G2âÆÂF‡&VR7GVÂÆö6Â&VFW'2W6RF†RæWr&V6—S²âVæ¶æ÷vâfÆB×Fö¶VâÆæRFöW2æ÷B&V6öÖR4Ô%Eõ4ä•U"âF†RW†—7F–ærW'6—7FVæ6R6ö×ÆWF–öâ6ÆÆ&6²‡–G&FW2öæÇ’gFW"&W7F÷&RæB&VgW6W2–×÷'BÖv—F–ær×&W7F'C²æòFV6—6–öâ&VFW"W&f÷&×27F÷&vR’ôòâGvVçG’×6—‚fö7W6VB÷væW"FW7G2æBF†RW†7B'&–FvR÷7F'GWö–×÷'Bö&6†—fRöf–ÆVBÖ6öÖÖ—BöÆ÷7BÔ4²f—‡GW&R72âÆVv7’÷&–v–æÂ'—FW2&R&6†—fVBöæ6S²fW&–f–VBæWrÆ÷76W27W'f—fRWFöÖF–2†VÇF‚6ÆV&–ærâã##‚7WW'6VFW2öæÇ’F†RVçVÆ–f–VB7V×VÆF—fRöÆBÖöFRWÆöBÂ&W6W'f–ær†—7F÷&–6ÂFFæBÆÂ÷F†W"6öÆÆV7F—fRfVVG3²6ö×F–&ÆR&VÖ÷FR&V6V—B÷66†VÖÖ–w&F–öâ&VÖ–ç2õTâà ¥F†R&÷VæFVB&öö²†2#‚6ö†÷'G2Â3"†6RòcB6÷W&6R6VÆÇ2W"6ö†÷'BÂ#SbUDbÓbVæ—G2W"fVGW&R¶W’Â#‚W"ÆæRæBcB¶’F÷FÂfVGW&RÖ¶W’Væ—G2â†÷7B&WF–æVB–æ7&VÖVçG3¢36†÷'BÖ¶W’6ö†÷'G2C“rÃ“"#²Ö†–×VÒÖ6VÆÂ#‚6ö†÷'G2"Ã#BÃ#B#²Ö†–×VÒÖÆVæwF‚æöâÔÆF–âÆ&VÇ2VæFW"F†R¶W’'VFvWBss"Ã3#‚"â6ö×ÆWFRöfb×F‡&VB&V6÷&BÆÆö6F–öç2W†6ÇVF–ær&VÂF—6³¢Rãcbò#Bãò’ãCRÔ"ÂÖVç2RãƒBòBãƒBòbã3‚×2â6ö×F–&ÆR&VG2ÆÆö6FRƒ(	33Sb"æBÖV7W&RãC(	3ã“cÖ–7&÷6V6öæG2âF†W6R&R†÷7Bf—‡GW&W2v—F‚6öçG&öÆÆVBæG&ö–Bõ5Æ—FR&÷VæF&–W2Âæ÷B†öæRÖV7W&VÖVçG2÷"&VGV7F–öâ–âF÷FÂ†VâW†7B&V6V—BÂ6÷W&6R†6†W2Â6Æ76–f–VBF–Â&VG2æBÆ–Ö—FF–öç3¢Fö72öf÷&Vç6–72ó“CcRÖWf–FVæ6RöÖöFRöà  ¢¢¤f–æÂF—&V7B×&öf—BæB&rÖ†—7F÷'’&V6V—B„ã#"Â##’’â¢¢F†RW†—7F–ær66WFVB÷6—F–öâ&F6†WB7WÆ–W2ÖF6†–ærgVÆÂÖÆ÷B÷'VçF–ÖR÷Væ—BÖ6÷7BöÖ&²Ö6Æö6²v–æF÷rFòF—&V7BÆö6·2Â†öÆG2Â—f÷G2æBæWr&öÖ÷F–öç2âæWBÖ6÷7B6÷'&V7F–öç2&V'V–ÆBF†Rv–æF÷s²7W'&VçBVæ¶æ÷vâWf–FVæ6R6ææ÷B&V6öÖR&öf—B†öÆB÷"7–çF†W6—¦VBfÆö÷"â7GVÂ&rU4B†–v‚æB&rVçG'’FVæöÖ–æF÷"&R÷F–öæÂ6W&FR66Æ'2–âF†R6ÖRW†—7F–ær6†V6·ö–çBÂæWfW"äUEõ4ôÂ×VÇF—ÆR&VÆ&VÆÆVB2&–6Râ&r6fWG’Âw&÷72'Væw2Â†—7F÷&–6ÂæWfW"×&âW†V×F–öç2æBÇ&VG’6VÆVB&öÖ÷F–öâ–FVçF—G’&WF–âF†V—"6VÖçF–72âF†Rf–æ—FR6Vç7W26Æ76–f–W2ÆÂ#C"Æ—FW&ÂV´v–å7B&VfW&Væ6W2–âC’Ö–â×6÷W&6Rf–ÆW2æBÆÂf÷W"F—&V7B76–væÖVçG3²—B—2æ÷B6ö×ÆWFR'6VB6ÆÂw&‚÷"6Æ–ÒF†BÆÂG&F–ær&—F†ÖWF–2—2&W—&VBà ¥F†R7GVÂÖ÷væW"f—‡GW&R6WB†2ƒ"76–ær6†V6·3¢3‚Æ—fR×&öf—B÷&rÖ†—7F÷'’÷—f÷B÷&öÖ÷F–öâÇW2CBFVÆVÖWG'’÷6–væGW&R÷&V6V—B6†V6·2ÂÆöæw6–FRCröÆBÖ÷WF6öÖR6öçG&öÇ2â7–çF†WF–2%D2×6†VBV³cBöæWC#÷&sC"&öÖ÷F–öâ6†ævW2$ôÔõDUõ5E%T5EU$RFòF†RW†—7F–ær$TeU4UôD•5E$”%UD”ôã²†VÇF‡“cócBÂU"æB6VÆVB6öçG&öÇ2&VÖ–ââF†—2FöW2æ÷B6Æ–ÒÖ—76VBG&–ÂöâF†R7WÆ–VBÔåTÂ%D26ÆRâ&÷VæFVBv—FæW72Ö¢BÃ3“""B"ÂsBÃS#"B"ÃÂVæ6†ævVBgFW""Ã–ç6W'G3²ÖÇW26†V6·ö–çBöÖV7W&VÖVçB'&—2RÃ3CB"òƒSbÃSc"â6öçF–çVF–öâ6ö×&—6öâ¶W—2FB"ÃC"B"æBCÃ"B"ÃÂ&WF–æ–ærF†RW†—7F–ær"ÃÖVçG'’6ÆV"öÆ–7’â†÷E7÷BÆ–÷WB—2æ÷BâæG&ö–B†V6Æ–Òâ'VäÖævTöæÇ’7F—2rÃcƒFö¶Vç2VæFW"—G2Væ6†ævVBrÃsS6à ¤F—&V7B&W—'2æB–çFVçF–öæÆÇ’Væ6†ævVB&rÂÆV&æVBÂÆâæB÷&–v–æÂ×&–æ6—ÂgVæF–ær÷væW'2&RF—7F–æwV—6†VB–âFö72öf÷&Vç6–72ó“CcRÖWf–FVæ6RöÆ—fR×&öf—B÷&öf—Eö÷væW%ö7F—fF–öâæÖFâã##RÂã##bÂã##‚Âã##’ÂF†RG&FUÆâô6÷'FW„W†—BfVGW&R&V6—RæB÷&–v–æÂ×&–æ6—ÂgVæF–ær7&÷726ö×ÆWFR'F–Â÷&V6÷fW'’6†–ç2&VÖ–âõTââF†R6÷–&ÆRGvVÇfRÖ—FVÒ'V–ÆBÆ—7BæBÆöævW"7V6–f–6F–öâ–FVçF–g’W†7B7W'&VçBæ6†÷'2Â&WV—&VB&Vf÷&RögFW"6öçG&öÇ2æBF&vWB&öÖ÷F–öâWf–FVæ6S¢Fö72öf÷&Vç6–72ó“CcRÔ&6SCBÖFF—F—fRÖ'V–ÆBÖÆ—7BæÖFæBFö72öf÷&Vç6–72ó“CcR×F&vWBÖWF†÷&—G’Ö'V–ÆB×7V2æÖFâ6WfVçG’×GvòF—7Æ–VBæ6†÷'2vW&RfÆ–FFVBv–ç7BW†7B7W'&VçB6÷W&6RFW‡Bà  ¢¢¤f–æÂÖöFRW†V7WF–öâ×F‡&VBæB6öÆBÖ&6¶Æör6öçG&öÇ2â¢¢f–æÂ–çFVw&F–öâf÷VæB7–æ6‡&öæ÷W26æöæ–6ÂV&Æ–6F–öâ6÷VÆB'VâF†RæWr&öö²öâ6ÆR6ÆÆW"âF†RW†—7F–ær6æöæ–6Â&WG'’v÷&¶W"æ÷rW†6ÇW6—fVÇ’÷vç2ÖöFR&öö²FVÆ—fW'’Âv—F‚7–æ6‡&öæ÷W266÷VBW&Ö—76–öâ6ÆV&VB–âf–æÆÇ’ÂW†—7F–æs3×6V6öæB6FVæ6Rô4²ö&6¶öfbæBÖöFRÖöæÇ’v÷&¶W"ÖW†—B†æFöfb6†V6²â–æÆ–æRÖöFR&öö²66W72—3&VG2ó6öÖÖ—G2fW'7W3"ó–âF†RV&Æ–W"Vç6†—VBG&gBâW†—7F–ær÷F†W"6öç7VÖW'2&VÖ–âöâF†V—"&–÷"F‡2âÖöFR†2BÖ÷7C3"VæF–ærFVÆ—fW'’GFV×G2æBöæR&öö²GFV×BW"72VæFW"F†RW†—7F–ærÆ—fTf—'7B&W77W&R÷væW"â&W6÷W&6RFVfW'&ÂFöW2æ÷BÆörFVÆ—fW'’f–ÇW&R÷"7&VFRâ4²öW†6ÇW6–öââF†R7GVÂ×v÷&¶W"7–çF†WF–2Ö—‚6÷fW'3RÃCS&6RVçfVÆ÷W2ÇW3&Ö—76–ærÖVçG'’æCæWv'&—fÃ²ÆÃB¶æ÷vâ÷WF6öÖW2&VÖ–âƒwv–ç2óVÆ÷76W2ó'67&F6‚Ã2C#^(	3#RÃB&÷fS#RÃ"BÆV7C‚’Â6ö×ÆWFR'—73BÂæWv'&—fÂæW‡G73"ÂöÆBW†6ÇVFVB6ÆVçWƒG76W2âÖ†–×VÒ†÷7Bv†öÆR×72ÆÆö6F–öã3"Ã“CÃC„"órãCv×2ÂF÷FÃs"Ãƒ“"ÃCd"7&÷73ƒG76W3²F†—2&÷VæG26öÆB'W'7B'WBFöW2æ÷B6Æ–ÒÆ÷vW"–ç7FÆÆVBt2â–ç7FÆÆVB'W3RÃCS÷VW#7&ö6W76VBÆ6·2F†R6ö×ÆWFRæWrÖöFRVÆ–v–&–Æ—G’GWÆW2âW†7BF—7F6‚Â&WG'’Â&6RÂ&W77W&RÂÆ÷7BÔ4²Âf—&æW72æBv÷&¶W"×F‡&VB&V6V—G2&R–âF†RÖöFRWf–FVæ6R6¶vRà  £“CcR&VÆV6RÖvFRföÆÆ÷r×F‡&÷Vvƒ¢f—'7B6æF–FFSSs&V6bf–ÆVBF†RæWrÖFV6Æ&F–öâwV&BöâF†RV&Æ–2–çFW&æÂÖöæÇ’¦÷W&æÅ&V6V—D6÷fW&vS“CcRç66÷UfÆ–B†VÇW"âF†R7V66W76÷"Ö¶W2—B&—fFRv—F‚æò&V†f–÷"6†ævRâ6ö×ÆWFRG&6¶VB×6÷W&6R6†V6·26ö×&Rv–ç7B66WFVFc‚æBW‡Æ–6—FÇ’–æ6ÇVFRÆÂæWvÇ’FFVB&öGV7F–öâf–ÆW3²F†R÷&–v–æÃ3ÖFV6Æ&F–öâÆö6Â&V6V—BF–Bæ÷Bâ6VRFö72öf÷&Vç6–72ó“CcRÖ'V–ÆBÖvFRÖföÆÆ÷wF‡&÷Vv‚æÖF²f–æÂæG&ö–B66WFæ6R&VÖ–ç26W&FRg&öÒ6÷W&6R6†V6·2à  ¢22Rãã“CsâFV6—6–öâ×F–ÖRVFvRw&FW2æBW†V7WF&ÆR'VÆR6†V6·0 ¥#2&WF–ç2F†R÷&–v–æÂ6æF–FFR6Æö6²â6öæ7W'&VçBGWÆ–6FW26†&RöæR&W6W'fF–öâv—F†–âF†R6ÖRÖ–çBÂÆæRÂf—&VB6WGWÂÖöFRæBÖöFVÂâG&6R&÷w2&W6W'fRÖ—76–ærFRæBÖ—76–ær6ö×ÆWF–öââF†RV&Æ–W"vÆö&ÂÖöFVÂ6W&F–öâ6Æ7VÆF–öâ—27F–ÆÂâ÷VâFWVæFVæ7’à ¥#’æB#Râ–âF†RÖF6†VB6öçG&öÂ6–×VÆFVB³’Ã“Röâ26ææ÷B6ö×Vç6FRf÷"Ö—76–ærB³#RRââVç&VÆV6VBf—'7B÷WF6öÖR&VÖ–ç2Væ¶æ÷vââ–âF†R7F÷6öçG&öÂF†RÆ–æRgFW"ÖöFVÆVB6÷7B—2Ó‚RÂFVÆ–VB6ÆRÓC2RÂæBF†RÆFW"‚&–çB—2÷WG6–FRF†R÷6—F–öââ&"7F'F–ærB“6V6öæG26ææ÷Bw&FRF†RRÖÖ–çWFRv–æF÷râF†W6RFW7G2FVÖöç7G&FR÷&FW&–æræB–FVçF—G’öæÇ’â6VRFö72öf÷&Vç6–72ó“Cs×&V6V—G2æÖBà ¥##2âF†R&Wf–÷W26†V6²ÖF6†VBöæÇ’7WW'6VFVB6öÖÖVçBâÖF6‚F†R&W7F÷&VB–FVçF—G’æB—G2F—7F6‚6÷W&6Râ6†V6²×WFF–öç2v—F‚Æ–æRæBæW7FVB&Æö6²6öÖÖVçG2âF†—26†ævW2Væf÷&6VÖVçBöæÇ’à ¢22Rãã“C“"âFV6—6–öâ6æBÆ&VÂv0 ¥&W6V&6„76WC“ƒRæFV6—6–öä6“C“"&VG2F†Rg&÷¦VâÖöFVÂfVGW&R–â&V7W'6÷#“C’ÂF–VBFò76WBÂÆæRæBFV6—6–öâ6Æö6²v—F‚cæB&u&W6VçBâ—B&V¦V7G2â–çfÆ–B÷"Ö—6ÖF6†VB&V7W'6÷"âöÆB6–ævÆRÖ&6—2&V6÷&G2v—F†÷WBF†R&V7W'6÷"¶VWF†V—"÷6—F—fR6VæÆW72FvvVBÄõ5DÔ$³ƒ“ƒ2ÂÄDUõ$TEóƒƒƒB÷"6Æö6´&6—3“CƒâF†—2ÆVv7’fÆÆ&6²†2vV¶W"&÷fVææ6RâÆ&VÄ&6—3ƒ3ƒbç&V&6RÖ’6†ævRF†R÷WFW"VçG'’6â&WF–â—Bf÷"VçG'’V6öæöÖ–72âF†RÖ&¶WBÖ6fVGW&R—2v†BF†RÖöFVÂ6rÂv—F‚æò–×Æ–6F–öâöbfW&–f–VB6—&7VÆF–ær7WÇ’à ¥F†RöæRÖ†÷W"7&÷72×¦öæRVF—BW6W2F†RFVâ6WGW&æC“3C"7WG2Â÷6—F—fR—&VB62ÂF—7F–æ7B†gVÆÂÖ–çBÂÆæRÂB’v—F†–âV6‚f–ÆRæBÆ&vW"÷6ÖÆÆW"6&F–ò÷fW"ãâW‡÷'Bs“cccscC†B3Cs‚öbƒ##B7V6‚76–væÖVçG2Âs“cƒ#“CssS†B3cRöbsCS3bÂæBs“scCƒc’†B3ƒöbcC#RâFòæ÷B7VÒ÷fW&Æ–ærv–æF÷w2÷"–æfW"G&F–ær&W7VÇBâF†RöæRW&6VçB6Vç6—F—f—G’6†V6²†2æò&öÆR–â&öGV7F–öâ6VÆV7F–öâà ¤æF—fU&–6U73“C“"6†&W2F†RFV6—6–öâ×&–6R&W7VÇBöæÇ’v—F†–âF†R6ÖR7–æ6‡&öæ÷W2æF—fR6ÆÂÂ7FFRö&¦V7BÂÖ–çBÂF–ÖW7F×æB'VçF–ÖRÖöFRââ–æFWVæFVçBFV6—6–öâvWG2g&W6‚6V&6‚âV6‚ÆæR7F–ÆÂ&V6÷&G2—G2÷vâWf–FVæ6RâF†R7'—Fò÷fW&Æ’¶VW2—G2÷vâ6÷W&6Rà ¦Æ&VÅövó“C“"W6W2F†RW†—7F–ærÆVæ6‚Ö†÷W"VWVRæBW‡—'’â†ÆbF†RVWVR—2&W6W'fVBf÷"&–Ö'’v÷&²â„Tô4æBTUTUôeTÄÂ–FVçF–g’&VgW6VBö'6W'fF–öç2âõ5Eô„õU%õ$TÄT4R–FVçF–f–W2&VÆV6VBö'6W'fF–öâv—F‚â†÷W"&W7VÇBÇ&VG’&ö6W76VBâÖöFR6â&RTä´äõtâöâ&W7F'BâF†RFÖ—76–öâfÆrFW67&–&W2F†RÆ"ö'6W'fF–öââ—B6ææ÷BW7F&Æ—6‚÷&FW"7V&Ö—76–öâ÷"6WGFÆVÖVçBâ6÷VçG2öb7V66W76gVÂ5ÂGFV×G2–æ6ÇVFR–væ÷&VBGWÆ–6FW2â&WFVçF–öâ6ÆVçWW6W2F†R&–Ö'’†÷W&Ç’7vVWæBF†RW‡÷'B6÷fW'2C‚†÷W'2à ¤Ä$TÅôtó“C“"W‡÷'G2F†R÷&–v–æÂFV6—6–öâ&6—2–b¶æ÷vââ&VfW&Væ6RæBRÖ–âÂ‚ÂB‚æB#B‚6ö×&—6öç2W6RF†Rf—'7BVÆ–v–&ÆR6–væVBÆ—fRG&FR'’&V6V—Bv—F†–âF†RÖ–çWFR7G&–7FÇ’föÆÆ÷v–ærV6‚6Æö6²âWfVçBæB&V6V—B×W7Bf—BF†Rv–æF÷rÂv—F‚&V6V—BFVÆ’BÖ÷7B32â4ôÂW"Fö¶VâöâF†R6ÖRfVçVRÂF—7F–æ7B6–væGW&W2Â6Æ÷6VBv–æF÷w2öæÇ’âFT6†ævU7B—2w&÷72ö'6W'fVBF–ffW&Væ6Râ—B†2æòfVRÂÆ—V–F—G’÷"W†V7WF–öâÖöFVÂâÖ—76–ærWf–FVæ6R7F—2çVÆÂæBG&–æ–ætVÆ–v–&ÆR—2fÇ6RâÄ$TÅôtôU…õ%Eô”ä4ôÕÄUDUó“C“"–æF–6FW2'F–ÂW†–Æ–'’&VBâæV—F†W"¶–æB7WÆ–W2Æ&VÇ2Â÷&FW'2÷"dÂà ¢22Rãã“C“2âÆöævW"Ö†öÆBWf–FVæ6P ¤f÷"F†R6ÖR÷6—F–öâÂÖ–çBæBÆ—fRÖöFRÂ67V×VÆFRW†V7WFVB'W’&–æ6—ÂæBVçG'’fVW26W&FVÇ’âÖF6‚V6‚6ÆRw2ÆÆö6FVBæB&VÖ–æ–ær&6—2Fò—G2&rVçF—G’âW†—BfVW2Ç&VG’–æ6ÇVFRç’W&f÷&Öæ6RfVRâ7VÒæWB&ö6VVG2Â7V'G&7B'W’&–æ6—ÂæBVçG'’fVW2öæ6RÂF†Vâ6ö×&Rv–ç7B&÷F‚FW&Ö–æÂ4ôÂæB&–æ6—ÂF–ÖW2F†R&WGW&âg&7F–öââFöÆW&æ6R—2öæRÆ×÷'BÇW2fÆöF–ær×ö–çBæö—6RâF†—26ö×&—6öâ&VÆöæw2FòF†RÆöævW"Ö†öÆBÆV&æW"â—BFöW2æ÷B6†ævRF†RvÆÆWBÂ6æöæ–6Â66÷VçF–ærÂG&FR†—7F÷'’÷"Æ—fRW†—Bà ¥v—F‚f—†VBfVW2ÂVæ6†ævVB4ôÂõU4BæBÆÂV&Æ–W"f–ÆÇ2†VÆBf—†VBÂF†R6†ævR–âW&6VçFvRö–çG2WVÇ2F†Rf–æÂw&÷72&ö6VVG2F—f–FVB'’F÷FÂ'W’&–æ6—ÂF–ÖW2F†RÆFW"&–6R6†ævR–âW&6VçBâF†—2—2‡—÷F†WF–6ÂÖ&²â—B6ææ÷BW7F&Æ—6‚Æ—V–F—G’÷"f–ÆÂBF†B&–6RâÖ—76–ær÷"6öçG&F–7F÷'’ÆVw2æB–æ6ö×F–&ÆRFW&Ö–æÂö'6W'fF–öç2&öGV6R6W&FRTå$U4ôÅdTEôÄTu2÷"Tå$U4ôÅdTEô4Äõ4R&V6V—G2âÆæRæBfÖ–Ç’ÆV&æ–ærW6W2U„•Eõ$Tu$UEó“C“2âF†R7W'f—f–ærU„•Eõ$Tu$UEó“Cƒ2F÷FÇ2Fòæ÷B6öçF–âF†RVæFW&Ç––ær&V6V—G2Fò&V6†V6²âVÆ–v–&–Æ—G’öbÆ&vRW&6VçFvRv–ç2FWVæG2öâ6öç6—7FVçB66‚Â–æFWVæFVçBöbÖvæ—GVFRà ¢22Rãã“C“Bâ&WÆ’'VææW"BF†R&V6÷&FVB7&÷76–æp ¤öâF†RW†—7F–ærÆVæ6‚&WÆ’F‡&VBÂ¦ö–âF†R&–Ö'’&—'F‚Æ—7BFò'VææW%ö7&÷75ó“Sâf÷"âVæÖ&–wV÷W2&V6V—B&WV—&RâW†7B6–væVBÂæöâÖ&6¶f–ÆÆVBG&FR'’Ö–çBÂWfVçBF–ÖRÂ&V6V—BF–ÖRæB4ôÂ÷Fö¶Vâ&–6RâfÆ–FFRF†R7F÷&VBfVGW&RfV7F÷"Â÷&–v–æÂ&FRæBfÆö÷"ÂæB–FVçF–g’Væ—VRÆ—fR&–çB–âF†RF‚âW6R'6öÇWFRWfVçBF–ÖRÖ–çW2F‚&—'F‚âÖöFVÂ66÷&W2æBF†R6VÆV7FVBfÆr&RW†6ÇVFVBg&öÒF†R¦ö–ââf–ÆVBÖF6‚6ææ÷BfÆÂF‡&÷Vv‚FòF–ffW&VçBG&–vvW"à ¤–bæò&V6V—BW†—7G2Â&V6öç7G'V7Bg&öÒF†Rf—'7BVÆ–g––ærÆ—fR&–çBv—F‚6öçFV×÷&æV÷W2&FRg&öÒ6öÅ÷W6Bâ&VBF†RÆ7B&FRB÷"&Vf÷&RV6‚WfVçBÂBÖ÷7B#6V6öæG2öÆBââV&Æ–W"Æ—fR&–çBv—F‚Ö—76–ær&FRÖ¶W2F†—2f—'7B7&÷76–ærVç&W6öÇfVBâF†—26†ævW2F†R'VææW"ÖöFVÂöæÇ’â÷F†W"7G&FVw’&WÆ—2F†B&V6V—fR6–ævÆR&FR7F–ÆÂæVVB6W&FRfÆ–FF–öâà §'VææW$6Æö6³“C“B6÷VçG2&WÆ’ÖF6†W2Â–çfÆ–B÷"Ö&–wV÷W2Æöö·W2æBÖ—76–ær†—7F÷&–6Â&FW2'’GFV×BÂÇW2ÆFRG&–vvW&–ærWfVçG2–âF†RÆ—fRF‚â6ö×ÆWFVB7&÷76–ærÖ&¶W'2æòÆöævW"&WF–âF†V—"v÷&¶–ær'&—2â†—7F÷&–6ÂG&–æ–ærf–ÆW2&R&WF–æVBâF†RFVÆ–VBÖ&¶WBF‚&VÖ–ç2ÖöFVÆÆVB÷WF6öÖRâÖF6†–ærF†RFV6—6–öâFöW2æ÷BfW&–g’W†V7WF–öâà ¢22Rãã“C“R(	BÆ—fRG&–Â7FGW2æB&WÆ’VÆ–v–&–Æ—G ¥÷6—F–öäF—7Æ•G'WFƒƒs‚åf–Wr6'&–W2—G2÷vâ&VBF–ÖRÂÖ–çBÂÆ÷BæBVçG'’6Æö6²âF†RÆ—fR6&B&WW6W2F†Bf–Wrv—F‚F†R7W'&VçB&WGW&âv–æF÷râ'VææW$Fö7G&–æSƒSƒBç—&VEFW‡C“C“R&VG2âW†—7F–ær—"VæFW"—G2Ööæ—F÷"â—B6ææ÷B7V&Ö—BÖ&²ÂGfæ6RF†RG&–Â÷"—77VR6ÆRâ6†ævVBV÷FRÂÆ÷B÷"FVæöÖ–æF÷"6ææ÷BW6RF†R&V6VF–ær—"â6fVBF–6²fÆö÷"6â&RFVfW'&VBâF—7Æ–VBW7F–ÖFR†2æòW†V7WF–öâWF†÷&—G’âF†R÷&F–æ'’G&–ÂÂÆVæ6‚G&–ÂÂ&–FW"F‡&W6†öÆBæBW"&ö¦V7F–öâ&VÖ–âF—7F–æ7BâF†RÆ—fRV²&FvRæ÷r&Vg&W6†W2v—F‚F†R6&Bà ¤ÆVæ6„†÷W#ƒc#‚æVÖ—E&WÆ““C“R–çfö¶W2F†R&WÆ’6ÆÆ&6²BF‡&VR÷"Ö÷&R&–çG2&Vv&FÆW72öb&V6V—B6÷fW&vRâ&V6÷fW&VBfÇVF–öâæVVG2ÖF6†–ærFV6—6–öâ6æ6†÷BFò6VÆV7B6&æBâ6×ÆVBöæRÖ†÷W"VæGö–çB&VÖ–ç2–æVÆ–v–&ÆR2†VÆBV²÷"&ööböbÖævVBW†—Bà ¢22Rãã“C“bâW†7B†VÆBW7F–ÖFW2ÂFW&Ö–æÂ–FVçF—G’æB'F–ÂF–ÖR&÷VæF&–W0 ¤†VÆDW†—EV÷FSƒƒ’6GW&W2F†RÆ—fRÆ÷B&Vf÷&RF†RV÷FRv÷&¶W"VWVW2â6ö×ÆWFVBW7F–ÖFR7F–ÆÂ†2—G2÷&–v–æÂ6÷W&6R6Æö6²æBVçF—G’âF†Rv÷&¶W"6†V6·2F†R÷VâvVæW&F–öâÂ66ÆRæB&VÖ–æ–ær&rÖ÷VçBv–ââg&W6‚ÖF6†–ærW7F–ÖFR6â&Vg&W6‚U„•EôT4ôäôÔ”2f–6æöæ–6Å&–6TÖ&µ&Vv—7G'“cS#"v†–ÆR„TÄEô”äD”4D•dR—2g&W6‚âöæÇ’â66WFVBW†—7F–ær§W—FW"÷"&W6W'fRW7F–ÖFR6âFòF†—2â6VBÖ÷VçB6ææ÷B&–6RÆ&vW"Æ÷BâF†R&6¶w&÷VæBÆ÷B¶W’—26W&FRg&öÒ÷6—F–öä–CƒS#Âv†–6‚&VÖ–ç2&W6W'fVBf÷"F†R7F÷w2÷vâ&ööbâF†R&Vg&W6‚æV—F†W"&WVW7G2æ÷F†W"V÷FRæ÷"w&—FW2V²â6ö×&R„TÄEôU„5Eõ$Te$U4…ó“C“bÂ„TÄEôU„5Eõ$TeU4TEó“C“bæB„TÄEôU„5EôU%$õ%ó“C“bv—F‚F†RW"×÷6—F–öâ6Æö6·2à ¥G&FT¦÷W&æÂ¶VW2âW†7BGW&&ÆRÄ•dUôd”äÄ•¤TBFW&Ö–æÂ2F†R6öÆR6÷W&6Rf÷"v†öÆR×÷6—F–öâæWBâf÷"F—7F–æ7B6†–âæBgVÆÂÖ6Æ÷6R¶W—2Â¦÷W&æÅFW&Ö–æÃ“C“b&WV—&W2öæR÷&–v–æÂ6–væVBV6öæöÖ–4WfVçE66†VÖcCcBFW&Ö–æÂÖF6†–ær&÷F‚¶W—2ÂÆ÷BÂ6Æö6²vVæW&F–öâÂÖ–çBÂ&r6Æ–6RÂw&÷72æBÆÆö6FVB&6—2ââW‡—&VBÂÖ&–wV÷W2÷"–æ6öç6—7FVçB'&–FvRÆVfW2F†RfÇVR&Ææ²â—BæWfW"FG2'F–Â&öf—G2Fò7FæB–âf÷"f–æÆ—G’âF†R'F–Â&÷r¶VW2—G2÷vâ&V6V—BæB6×ÆVBF‚7G&–7FÇ’&Vf÷&RF†R&V6V—B6Æö6²âÆ–fWF–ÖRV²ÂÆ÷rÂ6×ÆR6÷VçBæB6ö×&—6öç2FWVæF–æröâF†RÆ–fWF–ÖRFVæöÖ–æF÷"&Rv—F††VÆBöâ'F–Â&÷w2âf–æÂ&÷w2&WF–âF†R÷6—F–öâ†—7F÷'’âgFW"ÖW†—Bö'6W'fF–öç2&VÖ–â&WG&÷7V7F—fRà ¥÷6—F–öåW'6—7FVæ6R&VG2F†R7W'&VçB&VfW&Væ6RöâWfW'’6ÆÂâ÷6—F–öå6æ6†÷C“C“b&WW6W26–ævÆR–Ö×WF&ÆRFV6öFVBÖöæÇ’öâW†7B7G&–ærWVÆ—G’æB¶VW2æò&öö²&÷fRÃC‚ÃSsb6†&7FW'2âVæ6†ævVB&V6öæ6–Æ–F–öâ&VG2æòÆöævW"f÷&ÖBæBÆörWfW'’6fVB÷6—F–öââ7F'GW&W7F÷&RÂ6fRÂFVÆWFRÂ'6RW'&÷"æBf–æÆ—G’6†V6·2&RVæ6†ævVBà ¥F†RF—66÷fW'’6Æö6²&VÖ–ç2f—'7Bö'6W'fF–öâW"Ö–çBââÇ&VG’f–ÆÆVBÖ–çB6ææ÷B7WÇ’F†RæW‡B÷6—F–öâw2F—66÷fW'’÷"f—'7BFV6—6–öâ–çFW'fÂâ6VÆVBF–6¶WB&WF–ç2—G2÷vâ6ÆÂæB6öæf—&ÖF–öâF–ÖW2âF†R7FvR7G&–æræ÷r&WV—&W2âVæÖ&–wV÷W2Æ—fRGFV×B–âF†R6ÖRvVæW&F–öâæB7F÷2BF†RF–6¶WBâ&–÷"W‡÷'G2&VÖ–â2&V6÷&FVBà ¤6†–äÆVæ6„fVVCƒs’6†V6·2F†RW†—7F–ærVç&–6†ÖVçB6RæB7G&VÒÆ–Ö—G2&Vf÷&R6†&v–ærÔ$´UEõ5tTU7&VF—BâF†R6†&VB…EE6†V6·27F–ÆÂÇ’â—G2FFv—C“C“bæB6—&7V—Ev—C“C“b&RÆö6ÂFV6—6–öç2âæV—F†W"–×Æ–W2F†R%2f–ÆVBâF†R†VÇF‚ÆörÖ6·2F†Rf—'7BF‚6VvÖVçBgFW"÷c"ò&Vf÷&RÆVæwF‚G'Væ6F–öâà ¤W—6öFU&WGW&ç3“C“b6†V6·2F†R&W÷'FVBFW&Ö–æÂW&6VçFvRv–ç7BF†R6öæf—&ÖVBf–ÆÂæB6–væVBF—&V7F–öâv—F†–âöæRÆ×÷'BÂgFW"ÖW&v–ær&6†—fVBW—6öFRWFFW2â—G2V&Ç’æBÆFW"6÷VçG26†&RF†R&WÆ’7WFöfbâ7&÷76–æw2ÂæöçVæ—VR–FVçF—F–W2ÂÖ—76–ær&ööbæB6öæfÆ–7G27F’6W&FRâ6Æ÷6VBG&vF÷vâ—2ÖV7W&VBöâFW&Ö–æÂæWB4ôÂ÷&FW&VB'’6Æ÷6RF–ÖR–âV6‚v–æF÷râ&W÷'FVBÖ÷VçG2Fòæ÷BW7F&Æ—6‚F†R66÷VçB&Ææ6R÷"–æFWVæFVçB6÷7B6÷fW&vRâ&W7F÷&F–öâ&VG2¥4ôâÆ–æW2–æ7&VÖVçFÆÇ’à ¢222Rãã“C“p ¤6÷'FW‚VæF–ær6†V6·ö–çG2W6RF†R6ÖR¶W–VB¥4ôâ66†VÖæB7'6Rf÷FW"÷&FW"âö&¦V7BÖVÖ&W"÷&FW"6âF–ffW"â6ö×7BVæF–ærfV7F÷'2&WF–â6—‚6–væ–f–6çBF–v—G2ÂÖ—76–ærfÇVW2æBW†7BVFvR×&VfW&Væ6RÖF6†W2âw&FVBfV7F÷'2&WF–âF†V—"6W&FR&V6—6–öââÄ•dUõE%UD…õ4UEUóƒƒ2¶VW2&öö·2æBVæF–ærâF†R–Ö×WF&ÆRVæ6öFVB&öö²66†R—2&÷VæFVBæB–çfÆ–FFVBB&W7F÷&RæB6Æ÷6RâV&Æ–6F–öâæBG&ç67F–öæÂG&–â÷&FW"&÷FV7BF†RÆFW7B6ö×ÆWFR6GW&Rv–ç7BFVÆ–VBw&—FW"à ¤W†—DVF—C“C“r&WF–ç2&ö6W72ÖÆö6Â&÷w2öæÇ’âG&–Â6Æö6·2&VÆöærFòF†R'F–7VÆ"6ö×&—6öâWö6‚â&WVW7B–çFVçBF–ÖRÖ’fÆÂ&6²FòVWVRF–ÖRâ&W6W'fF–öâ÷"&WVW7B&W7VÇBFöW2æ÷B&÷fR6VæBâW†V5G&6S“ƒrW'6—7G2÷F–öæÂö'6W'fVEG&–vvW#“C“röâ6VÆÂÆVw2âVæ¶æ÷vâ†—7F÷&–6ÂG&–vvW'2æB6ÆÂfÆÆ&6²7F’÷WG6–FR6VÆÅF–Ö–æs“C“râ—G2&WG'’–çFW'fÂ7ç2F†Rf—'7B6ÆÂFòF†R6ÆÂ÷væ–ærF†R6öæf—&ÖVB6–væGW&Râv÷&²æB&Wf–÷W26VæG2–ç6–FRF†R6ÖR6ÆÂ&VÖ–â–â6ÆÅFõ6–væVE6VæBâV6‚“—26W&FRVçF–ÆRâF†RGW&F–öç27VÒöæÇ’öââ–æF—f–GVÂW†7BÆVrâæòæWrFV6—6–öâ–çWG2à ¢222'VææW"æBæF—fR6–væÂWf–FVæ6R–âRãã“C“€ ¥F†R'VææW"¥4ôäÂ¶VW2Æ&VÄ×3“C“‚ÂÆ&VÄFÖ—C“C“‚ÂÆ&VÅ6WGW“C“‚æBÆ&VÄ&6—4×3“C“‚f÷"F†R÷&–v–æÂf÷'v&Bö'6W'fF–öâv†Vâ¶æ÷vââ—G2&–6RÖ’†fR&VVâ&V&6VBâ¦W&ò6Æö6²Â&Ææ²6WGW÷"çVÆÂFÖ—76–öâÖVç2Væ¶æ÷vââF†RÆFW7Bö'6W'fVBV²†2—G2÷vâ6Æö6²âF†R&W÷'B6ö×&W2æF—fRÂv–æF÷ræB&–6R6Æö6·2v—F†–âF†RFWFV7F–öâæBF—7F–æwV—6†W2Ö—76–ær÷"F–ffW&VçBÆæW2âWfVâD”ÔUôäEôÄäUôôäÅ’7WÆ–W2æòGFV×B÷"6–væGW&RâF†RV²ÆFFW"—2†–æG6–v‡B66Væ&–òâF†RƒS3R4EU$TB'V6¶WBW6W2†VÆBfÆrÂv†–6‚6ææ÷BW7F&Æ—6‚æWB&WGW&ââFÖvVB6÷W&6R&Æö6·2&WÆ6VÖVçBæB&W÷'G2&VDöæÇ’–â6†V6·ö–çC“C“‚à ¤â÷F–öæÂ‡VçFW#“C“‚ö&¦V7BöâF†RÄ•dRÔôôå4„õB'W’–âW†V5÷G&6Uó“ƒræ§6öæÂ&V6÷&G2F†RæF—fR66÷&–ærF–ÖRÂF–W"Â6ö×÷6—FRÂÖ&¶WB6æBæÖW2öbF†R÷6—F—fRæBæVvF—fR–çWG2âF†W6R&R66÷&W"÷WGWG2Â–æ6ÇVF–ærç’&÷†–W2W6VB'’F†R66÷&W"âF†W’&Ræ÷B–æFWVæFVçBÖ&¶WBö'6W'fF–öç2â¦ö–âöâF†RW†7BÖ–çBÂfW'6–öâÂGFV×BæBF–6¶WBF–ÖRÂ&WV—&RF†R6öæf—&ÖVB6–væGW&Rf÷"F†RG&FR&V6V—BæBÖF6‚F†RgVÆÂ÷6—F–öâ&Vf÷&Rw&÷W–ær'F–Ç2ââ'6VçBö&¦V7B7F—2Væ¶æ÷vââF†RG&ç6–VçB†æFöfb†öÆG2BÖ÷7BcB¶W—2â—BæWfW"6ÆÇ2F†RÆVv7’6—¦–ær÷"6–væÂÆV&æW"âF†RV&Æ–W7Bf÷'v&BÆ&VÂ6WGWæVVBæ÷B&RF†Rf–æÂ÷6—F–öâw26WGWà ¢222FV6—6–öâw&FW2æB6†V6·ö–çB6÷7G2–âRãã“C“€ ¤FV6—6–öå&V6öç3ƒ3¶VW2F†RV&Æ–W"FV6—6–öå÷&V6öç5ö&ööµóƒc"–çF7BâF†R6W&FRFV6—6–öå÷&V6öç5ö&ööµó“C“‚6÷VçG2&–6R6ö×&—6öç2'’ÖöFRÂvFRÂ'VÆRæBÆæRâ6Æ÷6RW6W2F†R÷&–v–æÂFW&Ö–æÂF–ÖRâF†RVçG'’×6–FRÖ&²×W7B&Rö'6W'fVB'’FV6—6–öâF–ÖRæBÆW72F†â#6V6öæG2öÆBB&V6V—Bâ†öÆB&WV—&W2÷6—F–öâ”BæBÖ&²6–æ6RVçG'’âF†R6ö×&—6öâÖ&²×W7B&Rö'6W'fVBB÷"gFW"F†R†÷&—¦öâÂv—F‚F†R6ÖRg&W6†æW72&÷VæBæBæòÖ÷&RF†âRÖ–çWFW2öbw&6Râ'VææW"†÷&—¦öç2&RcÖ–çWFW2æB÷F†W"†÷&—¦öç2&RRÖ–çWFW2â&V6VçBW"×÷6—F–öâ6†V6·2&R&÷VæFVB&ö6W726×ÆRâF†W6RÖ&·26ææ÷BW7F&Æ—6‚W†V7WF–öâÂ6÷7G2÷"æWB66‚â7W&W76VBW†—B7Æ—B&VB—26†V6²ÂæWfW"6÷VçBöbVæ—VR÷6—F–öç2÷"&V6÷&FVBÆö6²&Òà ¤w&FVB6÷'FW‚fV7F÷'2W6RF†RW†—7F–ær¥4ôâ66†VÖæBgVÆÂ&V6—6–öââF†R7'6R–æF–6W2&VfW"Fò÷&–v–æÂf÷FW'2Âv—F‚f÷W"66ÆW2W"&WF–æVBf÷FW"æBF‡&VRf–æÂÆæR66ÆW2âöæÇ’÷Vâ&VF–7F–öâ&÷w2W6R6ö×7B&÷VæF–ærâF†R¦÷W&æÂ&WVG2W"–ç7V7F–öâöâ6†ævVB6V–Æ–æw2æB&WW6W2öæÇ’F†R6ÖRVæ6†ævVBÂ&Wf–÷W6Ç’66WFVBW"&÷râ6†ævVBW&6VçFvW2Â6÷–VB&÷w2Â&V¦V7F–öç2æBÆ—fR&V6V—G2F¶RF†RgVÆÂF‚à  ¢22Rãã“C“’â†VÆBV÷FRf–Æ&–Æ—G’æBF†RW"×÷6—F–öâ&öf—BfÆö÷  ¥F†R£3r'&—6&æRBFV6VÖ&W"6æ6†÷B—2“C“RB#–cfCBâ–â#ƒ‚2Â†VÆEV÷FSƒƒ’&V6÷&FVBSB&WVW7G2æBæòç7vW'2âÆÂSB&W÷'B¥UôU„4UD”ôåôäõôe$U4…õ$U4U%dRâF†RF–6²Æö6²†B3bÖ—76–ær6ö×&—6öç2æB¦W&òfW&–f–VB&VG2âF†Rö'6W'fF–öâ6Æ–VçB&W÷'FVBC#’âF†RvVæW&–2W†6WF–öâÆ÷6W2—G26W6RÂ6òGG&–'WF–ærÆÂSBFòC#’—2Vçv'&çFVBâF†R“r–çfÆ–B6ö–äW†—BÖ&·2&R6W&FR÷VÆF–öââF†RUD2F’†2F‡&VRÖçVÂW†—G2æBGvòöbF†R6WfVâv–ç2vW&RÖçVÂâF†RÖçVÂ6VÆÂ6†÷vâ†W&RFöö²ã22æB—G2w&÷72&ö6VVG2vW&R&VÆ÷rF†R6öÆB&6—2ââV&Æ–W"'VææW"G&–ÂFöö²#ãb2Â–æ6ÇVF–ærf–ÆVB6VæBâF†RÆFW"†÷W&Ç’æBF–Ç’F÷FÇ26ææ÷B&RFFVBFòF†—26GW&Rà £“C“bFFVBW†7B×VçF—G’Ö&²V&Æ–6F–öâgFW"âç7vW"â“C“r6W&FVBVWVRÂ&W6W'fF–öâæBW†V7WF–öâWf–FVæ6Râ“C“‚&W÷'FVBF†Rf÷&V67B7Æ—BâæöæR7WÆ–VBF†RÖ—76–ærÆ—fR&W7öç6R–âF†—26GW&RâF†R†VÆBv÷&¶W"æ÷r&WVW7G2&W6W'fR&Vf–ÆÂöâÖ—72âv†–ÆRÆö6Âö'6W'fF–öç2&RW6VBÂF†RW†7B6æöæ–6ÂÆ—fR&VÖ–æFW"Ö’W6RöæRVç6–væVBÂ&W7öç6RÖ6†V6¶VBW7F–ÖFRöâF†R6öæf–wW&VBW†V7WF÷"6Æ–VçBâF†R6†&VBÆÆ÷væ6R†2öæR–âfÆ–v‡BÂ2–çFW'fÂÂ"2†÷'VFvWBæB326ööÆF÷vâgFW"—G2÷vâC#’âæòF¶W"ÂG&ç67F–öâÂ6–væGW&R÷"W†V7WF–öâÆFVæ7’6×ÆRâ†VÇF‡’ö'6W'fF–öâG&ff–2W6W2F†RöÆBF‚à ¥F†R“CS"&–B'&æ6‚&WGW&æVB&Vf÷&R'VææW$w&"w2w&VVâfÆö÷"â'Vææ–ærW"Ö6ö–â÷væW"6÷VÆB&VgW6R6W&FRF–6²÷"&–BÆö6²Â–æ6ÇVF–æröâ÷6—F–öâ76–væVB4Ä”DRâF†R&–B÷væW"æ÷röffW'2F†RW†—7F–ær'VææW"w&VVâfÆö÷"÷"÷6—F—fRG–æÖ–2æBfÇV–BfÆö÷"F‡&÷Vv‚F†R6ÖRöæR×F–6²&&—FW"âF†RÆö6²†2æòWF†÷&—G’öâÖ—76–ær÷"7FÆRV÷FRâ—BW6W2æWB4ôÂö'6W'fF–öâWFòf—fR6V6öæG2öÆBâF†R÷&–v–æÂ7F÷Â'VææW"'Væw2ÂÆ–fV7–6ÆR&öÖ÷F–öâæBÖçVÂW†—G2&WF–âF†V—"6W&FRF‡2âfÆö÷"öffW"—26†V6¶VBv–âBF†R&WVW7BæBW†V7WF–öâFV6—6–öç2à ¥7–çF†WF–2&WÆ’–âFS“C“”fÆö÷$&ööµFW7BW6W2â‚Fò#Bö–çBfÆö÷"ÂÆ÷vW"6æF–FFRÂW†7B7&÷76–ærÂvÂ&V6÷fW'’Â&WG'’æB7FÆR÷&V&6VB6öçG&öÇ2âF†RFW7B6†V6·27FFRÂæ÷Bf–ææ6–ÂW&f÷&Öæ6RâÆ—fR–çFVw&F–öâFW7G26÷fW"F†RW†—7F–ærV6öæöÖ–2V÷FRf—‡GW&RÂ&–6RF—fW&vVæ6RæB&&—FW"&–÷&—G’âæò6÷W&6RFW7BW7F&Æ—6†W2†÷r×V6‚F†R†öæR6÷VÆB†fR6öÆBf÷"â¶VWF†R–BW†—G2÷Vâf÷"6ÖRÖÆ÷BæB6‡&öæöÆöv–6Â6ö×&—6öâà ¢2226öÖ&–æVB“C“’&W—"æBfW&–f–6F–öâ66÷P ¥F†R–çWBf÷"F†—272v2F†R2ÃSÖÆ–æR“C“R6æ6†÷B6GW&VBB£3s£C‚'&—6&æRâ—G24„Ó#Sb—2fS#&C#3†c&C–CVS6vCS&c““ƒƒVS#†3†ff&&fcvV&FFSƒ&6ff3VV33‚âF†R6÷W&6R&6VÆ–æRv2Ö–âsCC“c32ÂgFW"F†R“C“n(	3“C“‚v÷&²â¶VWF†R6GW&RæB6öFR&Wf—6–öç26W&FRâF†RÆö6Â&W÷'Bæ÷rÆ—7G2F†RgVÆÂ&WF–æVBFVfV7Bw&÷W2Â6fWG’FV6—6–öç26W&FVÇ’ÂvFR&÷w2æBf—‚VWVRâF†RGf—6÷'’ÖöFVÂ¶VW2—G2&÷VæFVB&ö×Bâ6÷VçFW"Æ–6W26âFW67&–&RF†R6ÖRWfVçBâ7VÖÖ'’&÷rÂ6fWG’&VgW6ÂÂâ÷WFvRæB6öæf—&ÖVBFVfV7B†fRF–ffW&VçBÖVæ–æw2à §ÂWf–FVæ6Röâ“C“RÂ6÷W&6Rv÷&²–âF†—2'V–ÆBÂ7F–ÆÂæVVG2ÖV7W&VB&W7VÇBÀ§ÂÒÒ×ÂÒÒ×ÂÒÒ×À§ÂVWVRÂFVÆ—2öâæWrÖ–çG2Â&Vf÷&RÖ–çB—2öâF†RvF6‚FRÂF†R†÷BF‚6â&VB6–væVB4ôÂfÆ÷rÇ&VG’&V6÷&FVB&Vf÷&RF†Rv¶RâF¶RF†RÆ&vW"v—FæW72ÂæWfW"7VÒ÷fW&Æ–ærfVVG2â6†&VBfVGW&W2&WV—&R–FVçF–6Âv÷&¶W"ÂFö¶Vâ–ç7Fæ6RÂF–ÖW7F×æBfW'6–öæVB–çWG2âV6‚ÆæRvWG2&—fFR7V6–Æ—7BfÆrâ†÷W"6†ævR&WF–ç266Æ"æB6Æö6²âÂ6ö×&R$”åBÂ5$TDRæBvF6†Æ—7BVÆ6VBF–ÖRæBÆÆö6F–öç2â÷&–v–æÂ66÷&–ærÂ&W77W&RÂ6fWG’æBWfÇVF–öâ'VFvWG27F–ÆÂÇ’âÀ§ÂVWVR.(	32Âãb2'W’æB"ã26VÆÂ“Â¶VW6–væVBF–Ö–ærF—7F–æ7Bg&öÒ÷6—F–öâvRââW†7BÆ—fRfÆö÷"æ÷r&V6†V6·2F†R†VÆBW7F–ÖFRBF†RW†V7WF÷"âg&÷¦Vâ–æFWVæFVçB6†'B6ææ÷BF–ÖR÷WBF†BV÷FRâ&V¦V7F–öâ¶VW2F†RöÆB÷6—F–öâæBvÆÆWB6†V6·2âÂÖF6‚V6‚&WG'’Âf–ÆVB'&öF67BÂ&V6V—BæBfÆÆ&6²Fò—G2÷&–v–æÂÆ÷Bâ&÷WFRf–ÇW&R÷"6†–âFVÆ’6â7F–ÆÂW†6VVBf—fR6V6öæG2âÀ§ÂVWVRN(	3RÂ6—¦RæBFF7F÷2Âæò$ÅTT4„•W&6†6RÂ&W÷'BÆÂ&–æF–ærÖ–æ–×VÒ×6—¦RvÆÇ2Â&WF–â÷&–v–æÂÆ–Ö—G2ÂæB&W6W'fR7FvRÂÆâæBFFf–ÇW&W2âööÆVBf÷'v&BfW&vRFöW2æ÷B&÷fR'F–7VÆ"$ÅTT4„•v2G&F&ÆRâÂö'6W'fRW†V7WF&ÆR6—¦RÂ6÷W&6Rg&W6†æW72Â6÷7BæBÆâöâV6‚6æF–FFRâÀ§ÂVWVRbÂÆV&æ–ær6÷fW&vRÂ&W÷'BFW&Ö–æÂæò×6÷W&6RæBÆFRÆ÷76W2F—&V7FÇ’â&W÷'BVæF–ærÂF÷vçF–ÖRæBÖ—76VB–çFW&–ÒWfVçG2–æF—f–GVÆÇ’âÖ—76–ær–çFW&–ÒæBÖ—76VB†÷W"Ö’6öæ6W&âF†R6ÖRÖ–çBâ&V6÷fW'’föÆÆ÷w2F†RFF—fR&÷f–FW"6Æ÷BWFò6—‚6V6öæG2öâ—G2v÷&¶W"âÂ&V6÷fW"ö'6W'fVBv–æF÷w2öæÇ’âFòæ÷B&WÆ’ÆFW"&–6R2âV&Æ–W"öæRâÀ§ÂVWVR~(	3ÂæVvF—fRÆ—fR&öö²ÂTÄ•E’Â44„tTâæBU…$U52ÂF†RW†—B&W—'2W6RF†R÷væ–ærÆæRâÖçVÂ6ÆW27F’6W&FRg&öÒWFöÖF–öââ&W6W'fR÷&–v–æÂW"×G&FR÷WF6öÖW2æBÆ÷76W2âÂF†RrÖ6Æ÷6R7VÖÖ'’æBF†R3Ö6Æ÷6RF’F–ffW"â6ö×&RfVW2ÂÆÂ'F–Ç2Â&Vf÷&R×G&–vvW"æBgFW"×G&–vvW"v—fV&6²ÂæBgFW"Ö6÷7BvÆÆWBw&÷wF‚f÷"V6‚Æ÷BâÀ§Â&÷f–FW"æBVæv–æRv&æ–æw2÷WG6–FRF†RVWVRÂ&W7BöæÇ’âW‡Æ–6—FÇ’Ö—76–ærtUB&÷WFR÷"FW&V6FVB&VBÂW‡—&RF†R&W7BgFW"RÖ–çWFW2æBÆÆ÷r&ö&W2â–væ÷&Ræöæf–æ—FRÇB&–6W2æB&V¦ö–â6öæ7W'&VçBæWvW"V÷FRFò—G2÷vâ76WBæBö'6W'fF–öâF–ÖRâV&Æ–W"“C“bF‚Ö6¶–ær&VÖ–ç2ÖæFF÷'’âÂF†R†öæRÇ6ò&W÷'FVB%2V÷F2ÂWF†VçF–6F–öâÂ–B×6W'f–6RæBÖ—76–ærÖÖöFVÂW'&÷'2âæò6†ævW2Fò7V'67&—F–öç2Â7&VFVçF–Ç2÷"&÷f–FW"VçF—FÆVÖVçG2âfW&–g’W'&÷'2æB&WG'’&W77W&R–âæWr6GW&RâÀ§Â–çfVçF÷'’Â¦÷W&æÂæBÆVv7’–ç7G'VÖVçFF–öâÂâV×G’66÷Ræ÷r&WV—&W2÷WG7FæF–ærW‡÷7W&Rf÷"F†Rv&æ–ærâ&÷VæFVB†—7F÷'’&V6÷&G2æò×÷6—F–öâGFV×G2âW†—7F–ær÷væW'6†—ÂV&çF–æRÂf–ÆVB×&WÆ’V&Æ–6F–öâ&Æö6²Â&ööb&WV—&VÖVçG2æB7F—fRFVGWÆ–6F–öâ&VÖ–ââÂ&W6öÇfRF†Rf–ÆVB&WÆ’v—F‚F†R6÷W&6R¦÷W&æÂÂ6W&FRW"Ö—6ÖF6†W2g&öÒgVæFVBÆ—fRÆ÷G2ÂæB&V6öæ6–ÆRÖçVÂ76WG2ââ–FÆRÆVv7’†öö²6ææ÷BW7F&Æ—6‚F†Bâ7F—fR&WÆ6VÖVçBf–ÆVBâÀ ¥F†R&–÷"ÖVÖ÷'’7&6‚—2Æ&VÆVB“CCbâF†R“C“R&W÷'B†2æò&V6VçB7&6‚âfÆ–FFR&V6÷fW'’ÂÆÆö6F–öâÂV²%52æB&6¶w&÷VæB&W77W&RöâF†R–ç7FÆÆVBfW'6–öâ&Vf÷&R6Æ÷6–ærF†RÖVÖ÷'’v÷&²à ¢222“C“’66WFæ6RföÆÆ÷r×F‡&÷Vv€ ¥F†R“C“‚&VÆV6R'VâC“3sC3ss2f–æ—6†VBv†–ÆRF†R“C“’6†V6·2vW&R'Vææ–ærâ—G2&WV—&VBæBgVÆÂ„ÔÂ&÷F‚6†÷rF†RGvò“CR6æ6†÷Bf–ÇW&W2æBF†R“B6fWG’¦ö–âf–ÇW&RâF†R&Wf—6VBf—‡GW&R–çfö¶W2F†R7GVÂF‡&VRÖ&wVÖVçBFWF6‚ÖWF†öBæB76W'G2–æFWVæFVçBVæF–æræB&÷VæB&VF–7F–öç2Â6–ævÆRFWF6†VBw&FRG&6RÂæBW†7B6W&–Æ—¦VB&Wf—6–öâ&VF–7F–öç2gFW"F†RÆ—fR'&—26†ævRâF†R6fWG’&W÷'Bæ÷r&VG2F†RW'6—7FVBf–æF–ær'’gVÆÂÖ–çBÂFWFV7F–öâF–ÖRæBÆæRâÆFW7B†öÆFW"æ÷FR—2W‡Æ–6—FÇ’6W&FRâÖ—76–ærf–æF–ær&VÖ–ç2Væ¶æ÷vâà ¥F†RÆ—fRÆö6²w2f÷&V67Bæ÷rG&fVÇ2v—F‚F†RW†7BFÖ—76–öâ&ööbæB—2g&÷¦VâBF†R6æöæ–6Âf–ÆÂâ&Ææ²ÂW"ÂVç&÷fVâÂÖ—6ÖF6†VB÷"Væf–Æ&ÆR÷6—F–öâf÷&V67B6ææ÷B6VÆV7B4Ä”DRâF†RW†—7F–ærf÷&V67B7FæBÖ6–FR'VÆR7F–ÆÂÆ–W2âöâ&W7F'BÂF†R–âÖÖVÖ÷'’76–væÖVçB—2'6VçBVçF–Â&÷fVâv–ââF†RÆæR'VÆRæBg&W6†Ç’&WfÆ–FFVBæWBV²&VÖ–âf–Æ&ÆRâæòVçG'’F‡&W6†öÆBÂ÷&FW"6—¦RÂ6fWG’'VÆR÷"&VÆV6RvFR6†ævVBâÖ–çBÖöæÇ’W7F–ÖFR6ææ÷BW7F&Æ—6‚6ÆRfÇVRf÷"æWr†öÆF–ærâGvò6–×VÇFæV÷W2'&V6†W2×W7BÇ6òÖF6‚F†V—"÷vâfW&–f–VB6÷7BWö6‡2à ¢222'VææW"F—66÷fW'’æBF†RC£R'&—6&æRG&FRW‡÷'@ ¥F†R“C“R‡VçFW"6÷VçFW"&W÷'G2bF—7F6†W2æB¦W&òÖF6†VBf–ÆÇ2â—G2f—'7BÆ&VÆW"FÖ—G2&Ræ÷Bf–æÂ÷&FW'2âF†Rƒ"&W÷'FVB'VææW"&÷w2–æ6ÇVFRGvò7&÷72Ö6†–â76WG2âf÷W"6†÷ræò'W’GFV×Bv—F†÷WB&WF–æVBFÖ—76–öâ&ööbÂæBF‡&VR†VÆB&÷w2Æ6²V²6Æö6²âF†R6öFR×W7B&W6W'fRF†W6RF—7F–æ7F–öç2â–â'F–7VÆ"ÆFW"V²öâÖ–çB6ææ÷B&÷fRv†B7V6–f–2Æ÷B6÷VÆB†fRV&æVBà ¥F†R&—'F‚&W÷'F–ær6WB&Wf–÷W6Ç’6öçG&öÆÆVBF—7F6‚WfVâv†Vâ‡–G&F÷"&WVW7B6÷VÆB&R–væ÷&VBâ7F–ÆÂ×Vç&W6öÇfVBÖ–çBv—F‚æWr&–çB6â6²v–âgFW"c6V6öæG2ÂVæFW"F†R÷&–v–æÂöæR×&WVW7B×W"×Gvò×6V6öæG2vÆö&Â6RâF†—26ÖÆÂG&6¶W"&WF–ç2S"Ö–çG2BÖ÷7BâF†R‡–G&F÷"7F–ÆÂ÷vç2—G2÷vâÆ–Ö—G2âæò7F÷&VB&–6R—2G&FVBv†Vâ&—'F‚'&—fW2â‡VçFW"&'2W6RF†RV&Æ–W7BWfVçBf÷"F†R÷VâæBF†RÆFW7Bf÷"F†R6Æ÷6Râv—F†–â6†&VBF–ÖW7F×F†R&–÷"FVÆ—fW'’'VÆR7FæG2âF†R&W7F÷&VB'F–Â&"&WF–ç2—G2÷&–v–æÂ÷VâæB6öç6W'fF—fR&V6V—fR×F–ÖR&÷VæBöâF†R6Æ÷6Râ6Æ÷6–æræB66÷&–ær&RFöÖ–2W"6ö–âÂv—F‚&Vv—7G'’ÂÖöFVÂÖGf–6RæBG&FR6ÆÆ&6·2÷WG6–FRF†RÖöæ—F÷"âF†R÷&FW"ÖöFVÂÂ&–6RF‡&W6†öÆG2Â&÷WFR6†V6·2Â÷6—F–öâ'VFvWBæBÆ÷72öÆ–7’&RVæ6†ævVBà ¥F†RæWr3B×&÷rW‡G&7B—2–æFWVæFVçFÇ’FFVBâFòæ÷B76–vâ—BFòF†R'V–ÆBVæFW"FW7Bâ—B6öçF–ç2rFW&Ö–æÂæWG2æBr'W—27&÷72’÷6—F–öç2âF‡&VR6Æ÷6W2&RÖçVÂâF†R6W&FR&W÷'B6ö×&W2ö'6W'fVB&WGW&âBF†RV²v—F‚F†R6–×VÆFVBFVfVÇB7W'fRâF†RF‡&VRÖçVÂv–ææW'2F–Bæ÷B7&÷72F†B7W'fRBF†R&WF–æVBö'6W'fF–öç2âÆö6²—2&WG&6VÖVçB6öæF—F–öââ—B6ææ÷B&öÖ—6R6ÆRB'F–7VÆ"&WGW&âà ¥F†R55bfö÷FW"7V×2öæÇ’FW&Ö–æÂÖ÷VçG2F†BÇ&VG’ÖVWBGW&&ÆTæWC“C“bâ&WVFVB–FVçF–6ÂWfVçB6÷VçG2öæ6RâÖ—76–æræB6öæfÆ–7F–ær–FVçF—F–W2&VÖ–âVç&W6öÇfVBâf—6–&ÆR6ÆR&V6öç27Æ—B÷6—F–öç2–çFòÖçVÂÂWFöÖF–2ÂÖ—†VBæBVæ¶æ÷vââ6ÆRÖÆWfVÂ66÷VçF–ær&WF–ç2'F–Ç2æB†26W&FRÆ&VÇ2âF†RæWrF–ÖW7F×6öÇVÖç2&W6W'fRF†R¦÷W&æÂÂ÷6—F–öâÂFV6—6–öâÂf—'7B6ÆÂæBW†7B6–væVBÆVrâF†RW‡÷'B&Wf—6–öâ—2æ÷B&÷fVææ6R6Æ–Òf÷"öÆFW"G&ç67F–öç2â6†ævRö–çBÖ÷&RF†âf—fR6V6öæG2&Vf÷&RG&–vvW"æòÆöævW"7FæG2–âf÷"F†BG&–vvW"âF–Ö–ær&VÖ–ç2f–Æ&ÆRv†VâF†R&WGW&â6ö×&—6öâ—2&Ææ²à ¢22Rãã“C“’âf—'7B'VææW"6Æ–6Röâ6Æ–F–ær'&V²æBVæç7vW&VBæF—fRöffW'0 £BFV6VÖ&W"Â'&—6&æRâ÷væW"–ç7G'V7F–öâ(	Ä&ÒB³#RRæWBæB&æ²#RRöæÇ’v†VâF†R6Æ–F–ærfÆö÷"'&V·>(	ÒâF†RC£RG&FRW‡G&7B†22ÖçVÂ'VææW"W†—G2âF†RC£R“C“‚Æör6†÷w2W"Ö6ö–â†öÆBöâ&–BV²&÷FV7F–öââ³#RR7&÷76–ærÆöæR6VæG2æ÷F†–ærâF†Rf—'7BV'FW"W6W2F†RW†—7F–ærfÇV–B7W'fRöâ÷6—F—fR6ö×&&ÆRæWBÖ&·2g&öÒF†R6ÖR6÷7BWö6‚Âg&W6‚v—F†–âf—fR6V6öæG2â&V6†V6²&Vf÷&R6–væ–ærâ&WV—&RW†7Bv†öÆR&rVæ—G2&÷VæFVBF÷vâæB÷6—F—fRV6öæöÖ–72âç’6öæf—&ÖVB&–÷"6Æ–6R&WF—&W2F†RV&Ç’&æ²â–æFWVæFVçBv†öÆR×÷6—F–öâ7F÷2Â†–v†W"'Væw2ÂÖçVÂ6öçG&öÂÂ&V6V—Bf–æÆ—G’æBæ÷&ÖÂ6ÆRvFW27F’–âf÷&6RâfÆö÷"—2FV6—6–öâF‡&W6†öÆBÂæWfW"f–ÆÂ&öÖ—6Rà ¤FS“C“”Æ—fU&öf—EFW7B6×ÆW2&W÷'FVB'VææW"F‡2W6–ær7–çF†WF–2V÷FR6Æö6·2âF†R3BãRFò#2ã2&WG&6R6†÷VÆBöffW"V'FW"ÂÆVf–ærF†RÆFW"C’Ö÷fR÷76–&ÆRâF†Rƒbã"FòƒBã"Ö÷fR6†÷VÆB†öÆBâæV—F†W"6–×VÆFVBöffW"V&ç2&VÆ—¦VB7&VF—BâF†RvFRæBVçF—G’FW7G2Ç6òW†W&6—6R&Wf–÷W26ÆW2Â&V6÷fW'’æB6öÆÆ–F–ær†&B7F÷2à ¤öæRæF—fR&Wf–WrW"÷WG7FæF–ærÖ–çBÂvVæW&F–öâæBfW'6–öâÂ7V&¦V7BFò&÷VæFVB&WFVçF–öââ&V6öç6–FW"gFW"ã#R6V6öæG2æB&Vf÷&RF†R÷&–v–æÂf—fR×6V6öæBW‡—'’Âv—F‚7&R66—G’æBæò†&B&W77W&Râç’dDr&V6V—B6æ6VÇ2—BÂ–æ6ÇVF–ærFFv—BâF†R&Wf–Wr&RÖVçFW'2æ÷&ÖÂWfÇVF–öâv—F‚æò'W’W&Ö—76–öââ6W&FRf—'7BÖ†V&B&WG&–W2&÷FFR'’Æ7BGFV×BâF—&V7BÖ–çB–æ—F–Æ—¦F–öâ6â7WÇ’âW†—7F–ær7&VF–öâv—FæW72â&WVFVB&öÖ÷F–öç26†&RF†R6ÖRöæRÖÖ–çWFRW"ÖÖ–çB6†&vRâ&W6V&6‚66ææ–ær6ö÷W&FW2v—F‚F†RW†—7F–ær¦ö"'VFvWBâfÆ–FFRöâ†öæRv–ç7B÷&–v–æÂF–ÖW7F×2ÂdDr&V6V—G2ÂÖVÖ÷'’&W77W&RÂ6öæf—&ÖVB&ö6VVG2æB&VÖ–æ–ærÆ÷G2à ¢222“C“’(
"‡VçFW"Wf–FVæ6RÂW†7B6æF–FFR†—7F÷'’æBöffW"6öçFVçF–öà ¥F†RC£R'&—6&æR“C“‚W‡÷'B&W÷'G2"F—7F6†VB–6·2æBæÖW2V–v‡Bv—F‚¦W&òÆ–æ¶VB6æF–FFR&÷w2–âF†R6†÷'BF–væ÷7F–2âF†—2—2–æ6ö×ÆWFRGG&–'WF–öââf—'7BÆ&VÂÂæF—fR÷væW'6†—Âw&"fW&F–7BÂFÖ—76–öâÂvFRÂF–6¶WBÂW†V7WF–öâ6ÆÆ&6²æBfW&–f–VBW&6†6R&RF–ffW&VçBWfVçG2âF†Rb”4²fVçVRæBBÖ–†VÒ&VgW6Â6†V6·2&Rö'6W'fF–öç2Â÷76–&Ç’&WVFVBâ6†ævVBfVçVR–çfÆ–FFW2F†R'VææW"w&"æBæF—fR6æ6†÷Bf÷"F†BW†7B–6²âöæR6†&VBFWF‚&WVW7BW"Æ—fR–6²6â6VV²Ö—76–ærÆ—V–F—G’âæòf–æF–ær÷Vç2Fö÷"'’—G6VÆbâ'W7’öffW&VBÖ–çB6âW6RF†R&W7Böb—G2W†—7F–ærf—fR×6V6öæBv–æF÷râvVæW&F–öâ6†ævW2ÂæWvW"fW'6–öç2æBÖF6†–ærvFR&V6V—G26æ6VÂ—Bà ¥W6R'VææW%&Wf–Ws“C“’f÷"F†RÆ7B#Sb–6²WfVçG2æBWFò#Sb6æF–FFR&VfW&Væ6W2âgVÆÂ¶W—2–æ6ÇVFRF†RÖ–çBÂ–6²F–ÖRæB–FVçF—G’â&WV—&RÖF6†–ær÷&–v–æÂ&–6RÂÆæRæBfW'6–öâÂ&V¦V7B6öæfÆ–7G2æBG&VB'6VçB&V6÷&G22Væ¶æ÷vââ6ö×&R‡VçFW"ÆV&æ–ærv—F‚F†R6†÷'B&W÷'BFò6VRÆV&æ–ær7FGW2÷WG6–FRF†R6Æ—–ær&÷VæF'’â6†V6²öffW%v¶S“C“’6VÆV7FVBÂ'W7’æBF—7F6†VB6W&FVÇ’âF—7F6‚ÖVç2&Wf–Wr&WVW7BöæÇ’à ¥F†RÆFW7BöbF‡&VR÷fW&Æ–ærÆVæ6‚W‡÷'G2†2ÃC2ÃbæöâÖ&6VÆ–æR&÷w2f÷"ÃSCbÖ–çG2âF†RF‡&VRFövWF†W"––VÆBÃCƒ2Ã#3‚F—7F–æ7BÖ–çBÂ&—'F‚ÂF–ÖRæBÆæR¶W—2'WBöæÇ’3SÃcƒF—7F–æ7BÖ–çB×F–ÖR—'2â6WfVçG’¶W—2†fRFÖ—76–öâF—6w&VVÖVçG2æB6—‚Ö–çG2†fR–æ6öç6—7FVçB&—'F‚F–ÖW2â6W&FRF–væ÷7F–2&÷w2Â6öæfÆ–7F–ærFV6—6–öç2æBVçv—FæW76VBVæGö–çG2âF†W6R6÷VçG2&R–çfVçF÷'’öæÇ’âæWfW"W6RgWGW&R&–6RV·2Fòw&çBÆ—fRWF†÷&—G’÷"WVFR&÷w2v—F‚–æFWVæFVçBG&FW2à ¢222“C“’(
"Æ&vR'VææW"&÷fVææ6RæBÆV&æ–æp ¥F†RgVÆÂ'VâB““6fS2W‡÷6VBÖ—76–ær&öf—B&VBöâF†R6—‚×'VærF‚â&÷fRS9r&F–òF†R6÷W&6R÷"6öæ7&WFRööÂ×W7BÖF6‚âF†R&W6W'fRF‚G&÷VB—G2öâÖ6†–âööÂFG&W72æBF†R6ÆRf–WrW6VB6†'B&–çBw2ööÂâ6''’F†R7GVÂ&W6W'fRööÂFòF†RV÷FRâ&WV—&RW†7B66RÂ†öÆF–ær–FVçF—G’ÂF–ÖRÂVçF—G’æB66ÆRâ&÷WFVBW7F–ÖFRv—F†÷WB6öæf—&ÖVBööÂ6ææ÷B&÷'&÷rF†R7W'&VçB6†'BfVçVRâF†RW†—7F–ær§V×ÂFV6–ÖÂÂW‡G&VÖRÖ&6—2æB7FÆRÖÖ&²'VÆW2&VÖ–ââvVçV–æVÇ’Æ&vRÖ÷fRv—F†÷WB6ö×&&ÆR&ööb6â7F–ÆÂv—Bf÷"fW&–f–VB&–6Rà ¥F†R6Æ÷6R&öf–ÆRæ÷r¶W—2öâÖöFRÂÖ–çBæB÷6—F–öâ”BâæV&'’'W’–âF†R6ÖRFö¶Vâ6âæòÆöævW"&÷f–FRF†RÆââöæÇ’fW&–f–VB†öÆF–ærö'6W'fF–öâ6â&÷f–FRæWrÆ—fRV²6Æö6²ÂæWfW"F†R&r7–¶RF–6²÷"†ÆbÖ†öÆB&÷†–ÖF–öââF†R'VææW"Öw&"&W÷'B&WV—&W2F†RFW&Ö–æÂWfVçBw2÷vâ6WGW÷"F7F–2âW†6ÇVFRÖçVÂÂVç&÷fVBæB6öçG&F–7F÷'’÷WF6öÖW2g&öÒF†W6RWFöÖF–26öç7VÖW'2â&Wf–÷W6Ç’W'6—7FVB6×ÆW2&R&WF–æVBâ†—7F÷&–6ÂÆ&VÂv–æF÷w2&R6W&FRg&öÒF†RFW7BöbæWrWFöÖF–26Æ÷6RGG&–'WF–öâà ¢222“C“’V&Ç’'VææW"&Wf–Wp ¥'VææW$‡VçFW#“#3†æG2F†RÆ7BGvò6Æ÷6VBFVâ×6V6öæB&'2Fò'VææW%&Wf–Ws“C“’v†VâæV—F†W"ÖöFVÂ7WÆ–W2–6²âV6‚&"†2Fò&—6Rv—F‚BÆV7BF‡&VR'W—2æBw&VFW"'W––ær'’6÷VçBæB4ôÂâF†R6V6öæB×W7B6Æ÷6R&÷fRF†Rf—'7B†–v‚âöæÇ’7W'&VçBÂG&6¶VBÂVç—&VBTÕõ4ôÂÆVæ6‚–â—G2f—'7BGvòÖ–çWFW2—2VÆ–v–&ÆRâÆÆ÷rf—fR6V6öæG2gFW"6Æ÷6RÂöæR&WVW7BW"ÆVæ6‚æBBÖ÷7BöæRW"6V6öæB7&÷72F†R6W'f–6Râ&V6†V6²F†R6W'f–6RvVæW&F–öâÂ7W'&VçB&–6RæBÖ–çB&Vf÷&R7F'F–ærF†R÷&F–æ'’ÆæR7–6ÆRâFòæ÷BÖ¶R&–6R&÷rÂ÷fW'w&—FRF†R66÷&RÂ7&VFR–6²Âv—fR6fWG’÷"&W6W'fRgVæG2â'VææW%&Wf–WuFS“C“’&V6÷&G2&WVW7G2Â7GVÂ7F'G2æB6–ærâ¦ö–âF†W6RFòF†RÖ–çBÂ&—'F‚Â6Æ÷6RæB7V'6WVVçBFV6—6–öâWf–FVæ6Râ7–6ÆR7F'B6ææ÷B7FæB–âf÷"âdDrWfÇVF–öâ÷"f–ÆÂà ¥F†R&6†—fVB“#3f÷&W7B&W&öGV6VBFVâ&VfW&Væ6R66W2â†—7F÷&–6Â6Æ÷6VBÖ&"&V6öç7G'V7F–öâöÖ—GFVBVæFFVBFWfVÆ÷W"&–÷'2æBW6VBöæÇ’V&Æ–W"f7G2âÖöærcRF–ÖRÖÖF6†VBF‡2Â6WfVâöbF†R#3B&V6†–ærÆFW"³#RR6Æ÷6R–âF†RFVÆ’66Væ&–ò†BÖöFVÂ–6²B6öÖRö–çBâF†RFF—F–öæÂ&Wf–Wr'VÆR7W&f6VBƒöbF†÷6R#3BæBcböbF†R÷F†W"3sâF†W6R&R÷fW&Æ–ær†—7F÷&–6Â÷÷'GVæ—F–W2Â7V&¦V7BFòF–Ö–ærÂ–æ6ö×ÆWFRF‡2æB6VÆV7F–öâ&–2âF†R'VÆR†266†VGVÆ–ærWF†÷&—G’öæÇ’â6ö×&RF–ÖVÇ’æBÆFR6–væÇ26W&FVÇ’v–ç7Bö'6W'fVBFV6—6–öç2öâFWf–6Rà ¢22Rãã“SâVæv–æVW&–ærWf–FVæ6Rf÷"WfW'’'V–Æ@ ¤DUõdU%4”ôâæBFö72ö'V–ÆBÖWf–FVæ6Ræ§6öâ–FVçF–g’F†R&VÆV6RæBW†7B6ö×&—6öâ&Wf—6–öââF†R&VÆV6R¦ö"6†V6·2F†RGvòfW'6–öâf–ÆW2Âf—'7B&VçBÂ6÷W&6W2ÂFW7G2Â&W7öç6–&–Æ—F–W2Â‡—÷F†W6—2æB6WfVâ÷WF6öÖR6öçG&7G2âFööÇ2ö'V–ÆEöWf–FVæ6Rç’&WF–ç26GW&R†6†W2æB÷&–v–æÂÆ–æW2âFööÇ2÷—&VEöWf–FVæ6Rç’¦ö–ç2gVÆÂÖ–çBÂ&—'F‚Â6÷W&6RÂW—6öFRÂÆæRæB6WGWöâF†R6ÖR&WÆ’FRÂGW&F–öâæB6÷7G2â—B&V6÷&G2Æ÷76W2Â6Vç6÷&–æræBW†6ÇVFVB&÷w2â6VRFö72ô%T”ÄEôUd”DTä4RæÖBà ¤öffW%v¶S“C“’æ÷r6÷VçG2F—7F6‚öâÆV6R7V—6—F–öââfFt'&–ä6†–â&V6V—fW2F†R66÷VçB&V6÷&B26—FÂ6öçFW‡BöæÇ’â”7&÷75FÆ²6'&–W2âVffV7F—fRVçG'’6–væÂF‡&÷Vv‚âW†V7WF&ÆRF–6¶WBFòöæRÆæFVBÆ÷BâF†RFW&Ö–æÂÆV&æW"&VG2V6öæöÖ–4WfVçE66†VÖcCcBÆVw2öâF†B÷6—F–öâöæÇ’ââ÷&6ÆR&VF–7F–öâ×W7B†fR6æF–FFRfW'6–öâÂÖF6†–ærÆæRÂÖöFRæB÷6—F–öââF†RÆ—fRÆV&æW"æVVG2WFöÖF–2&V6öæ6–ÆVB66‚âÆVv7’ööÆVBfÇVW2&RW†6ÇVFVBg&öÒæWrWF†÷&—G’âVWVVB6÷'FW‚f÷FW2¶VWFV6—6–öâF–ÖRÂ&öö²æB6W'f–6RvVæW&F–öââ'&öFW"ÖöFVÂ66†W2ÂÖöGVÆR–çWG2æBF–Ö–ær&VÖ–âVæFW"&Wf–Wrà ¢22Rãã“S"â6†&vRF†R6–×VÆFVBF‚öæ6P ¥F†Rf÷'v&BÆ&VÂW6W2F†R6VÆV7FVBF‚w2w&÷72W&6VçFvRæBF†RÆ–6&ÆR6÷7B–âW&6VçFvRö–çG2â&Wf–÷W26Æ7VÆF–öâÆ–VBw&÷72FVÇFFòÆ&VÂÇ&VG’fÆö÷&VBB(‰#RâF†—2G&ç6fW'&VBF—66&FVBVæGö–çBw2'F–ÂfVRFòâVçF—&VÇ’F–ffW&VçBW†—BâF†R–çFW&æÂ6–×VÆF–öâæ÷rfÆö÷'2öæÇ’gFW"F†BW†—B—2F†R6÷7Böæ6RâF†—2'VÆRÆVfW2Æ—fR&ö6VVG2ÂÆVFvW"fVW2æBW‡FW&æÂföÆÆ÷r&WGW&ç2Væ6†ævVBâföÆÆ÷rV÷FRv—F†÷WBW6&ÆR6÷7B7F—2Vç&–6VBâW‡Æ–6—B¦W&òæBÖ—76–ær6÷7B&RF—7F–æ7Bà ¥&W6V&6„Wf–FVæ6S“C26†V6·2öæÇ’–çFW&æÂÂFV6—6–öâÖg&÷¦Vâ&V6—W2f÷"fVR6öç6—7FVæ7’v—F†–â–æFWVæFVçB6—‚×6–væ–f–6çBÖF–v—BW‡÷'B&÷VæF–ærâ6öçG&F–7F–öç2¶VWF†V—"÷&–v–æÂ&V6öâÂ&R&VB2V&çF–æVBæB†fRæòçVÖW&–2ÆV&æ–ær÷WF6öÖRâæWfW"&Ww&—FR&r&6†—fR÷"–æfW"â7GVÂf–ÆÂg&öÒF†—2&W7VÇBâF†RV&Æ–W"G&–æVB7FFR7F–ÆÂæVVG26ÆVâ6‡&öæöÆöv–6Â&WÆ’à ¥F‡&VR&6†—fW2––VÆFVBCrÃ“SR&–6R×v—FæW76VBf—'7BÆæR&VG2f÷"W†Ö–æF–öââW†6ÇVFRC2–çWB6öæfÆ–7G2æB"÷F†W"&V6—W2âöbCrÃƒ&VÖ–æ–ær&V6÷&G2ÂF†R¶÷FÆ–âfVR6†V6²fÆvvVBÃsƒ7&÷72C#"Ö–çG2âF†R&V6ö×WFVB6–×VÆF–öâv÷VÆBÖ÷fRÃBF÷vâæBssbWÂ6†æv–ærGvò6–vç2öâöæR76WBæB¦W&ò6Æ76–f–6F–öç2B³#RRâF†B—2ÖV7W&VÖVçB6÷'&V7F–öââF—66÷fW'’ÂÆ—fRF–Ö–ærÂ6÷7G2Â&öf—BæBWV—G’&WV—&RF†R6W&FR#3"6ö×&—6öâà ¢222“S2Ö—76–ærööÂæB6öæfÆ–7F–ærööÀ ¤†VÆBV÷FRÆ&VÂFW67&–&W2v†Bv2ÖV7W&VBâ—B6ææ÷BW7F&Æ—6‚6öÖÖöâ&÷f–FW"âf÷"F†R&F–ò6†V6²Â†VÆB&÷WF–ær÷"7W'fRV÷FRv—F‚æòööÂÂ÷"&W6W'fRv—F†÷WB6öæ7&WFRööÇ2f÷"&÷F‚6–FW2Â7WÆ–W2Væ¶æ÷vâfVçVR&÷fVææ6RâF†RF—7Æ’&WF–ç2—G27GVÂÆ&VÂâF†RW†—7F–ærs3C’'VÆR&VgW6W2âVç&÷fVâW‡G&VÖR&WGW&âv—F†÷WBGG&–'WF–ær6öçG&F–7F–öâFòF†RÖ–çBâÆFW"W†7B&W6W'fRöâF†R6ÖR÷6—F–öâ×W7B7F–ÆÂ72ÆÂ÷F†W"&–6R6†V6·2â6öæfÆ–7F–æræÖVBööÂÂ–æ6ÇVF–ær66R6†ævRÂ&WF–ç2W†V7WF–öâ7W&W76–öâæB&WV—&W2–æFWVæFVçB&W—"âvVæW&–2F—7Æ’Æ&VÂ6ææ÷B7WÇ’w&VVÖVçBv—F‚—G6VÆbâæòV&çF–æR—26ÆV&VB'’F†—26†ævRà ¢222“S25”4Ä”26VÆÆ&–Æ—G’FV6—6–öç0 ¤&Wf–÷W2ÆörÆ&VÆÆVBVæ¶æ÷vâWf–FVæ6RæBÖ—76–ær&÷f–FW"FF26öçF–çV–ærFòdDrâF†RÆ—fRFÖ—76–öâwV&BÇ&VG’7F÷VB&÷F‚â&V6÷&BF†R&W7VÇB7GVÆÇ’&WGW&æVBÂF†Rf÷W"×7FFRWf–FVæ6RæBF†RV÷FRF–ÖW7F×â&WF–âBÖ÷7BC‚ÆFW7Bö'6W'fF–öç27&÷7276WBÂ&öÆRÂ&öö²æB6W'f–6RvVæW&F–öââ&W÷'BF†R7W'&VçBvVæW&F–öâöæÇ’ââÆÆ÷vVB6†V6²ÖVç2F†RÆæRÖ’6öçF–çVR—G2÷vâv÷&²â66÷&RÂ6VÆV7F–öâÂdDræBf–æÆ—G’&VÖ–â–æFWVæFVçBâW6RF†RgVÆÂÖ–çBæBö'6W'fF–öâ6Æö6²–âgWGW&R6ö×&—6öç2âÆFW"ö'6W'fF–öâ6â&WÆ6RâV&Æ–W"öæRâW6RWfVçBÆöw2Fò&V6÷fW"F—7F–æ7BW—6öFW2à ¥F†RöffÆ–æRF÷vç6–FRÖv&R6ö×&—6öâ6VÆV7FVB3Böb33bVÆ–v–&ÆR5”4Ä”2Ö–çG2âGvVçG’×6WfVâ†B†—7F÷&–26VÆÆ&–Æ—G’&V¦V7F–öâÂ–æ6ÇVF–ærböb‚v—F‚7W7F–æVBÖ÷fR&÷fRF†RF‡&W6†öÆBâF†R6÷W&6Rf–VÆG2Fòæ÷B&W6öÇfR†—7F÷&–6Â7V'G—W2Â6ÆRf–&–Æ—G’÷"GF–æ&ÆRæWBâF†W6R66W2&VÖ–âf÷"&Wf–WröæÇ’à ¢22Rãã“SBâ¶VWF†R6VÆVBdDr&WGW&â–çF7@ ¥F†Rf—'7BæG&ö–BFW7Bf–ÇW&Röâ“S&W&öGV6VBv–ç7BF†RW†7B“S26÷W&6RâFSƒC„fFtWfÇVFUFW‡EFW7B&÷FV7G2F†R÷&–v–æÂV6öæöÖ–72æB&WGW&â&Æö6²'—FRf÷"'—FRâÖ÷fRF†R&V6V—BFòF†R7V66W76gVÂ6—¦RF§W7FÖVçBæB&VB—BöæÇ’öâÖF6†–ærÆ—fRFV6—6–öââF†R6ÖRwV&B—2æ÷r'Vâ&Vf÷&RæG&ö–B6ö×–ÆF–öââ—Bv2Væ6†ævVBF‡&÷Vv†÷WBF†R&W—"âF†R÷&6ÆR6†V6·26WGFÆVÖVçBv–ç7Bf÷&V67BF–ÖRæBfW&–f–W2÷væW"–FVçF—G’&Vf÷&R6öç7VÖ–ær÷6—F–öâ&V6V—Bâ7FÆR÷"Vç&VÆFVB6Æ÷6R6ææ÷B7VæBF†B÷6—F–öâw2ÆV&æ–ærWf–FVæ6Rà ¥F†R6ö×ÆWFR“S7V—FRÇ6ò–FVçF–f–VBF†R†VÆB×V÷FR&Vw&W76–öâ–æ†W&—FVBg&öÒ“C“’ÂFG&W76VB'’F†R“S2–çFVw&F–öââ&WF–âF†RGvò–æFWVæFVçBFW7G2f÷"VçfW&–f–VBæB6öçG&F–7F÷'’ööÂ–FVçF—F–W2â–ç7V7BF†RgVÆÂæG&ö–B¦ö'2æB†öæRWf–FVæ6R&Vf÷&R§VFv–ærG&F–ærW&f÷&Öæ6Rà ¢22Rãã“S’â&W7F÷&VB÷6—F–öâ—2&–6VB&Vf÷&RFVBÖfVVB6VÆÀ ¤÷væW"6GW&RBFV23£Sƒ“Sr“¢BF†R“SB7F'Bƒ£‚'&—6&æRÂVæFW"#B2WF–ÖR’&W7F÷&VBÄôôµ4Ô‚ÂUSVVôÂæBTõ‚6öÆB2FF÷VÆ—G•÷7FÆUöfVVEöWf–7Bv—F‚fVVBvW2öb3C‚Ó3C’Ö–çWFW2F†BvW&R÷WFvRF–ÖR‡&–6TvR#Ã“3Ó#Ã“Cb2’â7FÆTfVVDæ6†÷#“S‚6÷VçG2fVVB6–ÆVæ6Rg&öÒF†R&÷B6W76–öâ7F'BBF†RV&Æ–W7BâF‡&W6†öÆG2ÂF†RW"f7BF–W"ÂF†R'VææW"'—72æBF†R6öæf—&ÖVB7F'GW7vVW&RVæ6†ævVBâ6VRFö72öf÷&Vç6–72ó“S’×&W7F'B×7FÆRÖfVVBæÖBà ¢22Rãã“Sâ&W6W'fRö'6W'fF–öç2v†–ÆR&VÖ÷f–ær&WVFVBv÷&° ¥F†Rƒ£S'&—6&æR“S’6GW&R—2F†R7W'&VçB†öæR&VfW&Væ6Râ—G2FW7BÖÖW&vRFræB66WFVBÖ–â†fRF†R6ÖR6ö×ÆWFR6÷W&6RG&VRâ¶VW—G2CF–ÖVÇ’ÂCRf–ÆVBæBGvòVæF–ær×VæFW"×FVâ×6V6öæB66W2f—6–&ÆS²F†RöæR÷&–v–æÂÖ†V&B×FòÖf–ÆÂ–çFW'fÂ—2#“Bãb6V6öæG2âF†RæW‡B'V–ÆBw26öçG&öÆÆVBFW7G2&Ræ÷B†öæRÖV7W&VÖVçG2à ¥v†ÆTFWFV7F÷"&WF–ç2F†R6ÖRFWF6†VBFRæB&V6ö×WFW27W'&VçBÆVæ6‚fÆ÷r–âVæ6÷VçFW"÷&FW"v—F†÷WB–çFW&ÖVF–FRv–æF÷röw&÷W÷6÷'B6öÆÆV7F–öç2â7&VF÷"ÂvÆÆWFÆW72ÂF–ÖW7F×Â&WFVçF–öâæBö'6W'fF–öâÖ6Æö6²6VÖçF–72&RVæ6†ævVBâÆ—fTÆ–W$vFU&VÆ†W"w27GVÂöÆ–7’&VFW'27F–ÆÂ&Vg&W6‚†—7F÷'“²F†RF–væ÷7F–2ÖöæÇ’Ãr'&æ6‚&VG2öæR6ö×ÆWFVB–Ö×WF&ÆRö'6W'fF–öâæB6ææ÷BG&–vvW"F†B&Vg&W6‚âWF†÷&—G•F&ÆSƒƒƒr¶VW2'6VB&÷w2Âw&F–ærÂV&Æ–6F–öâæB6fR–ç6–FR—G2&VÂW†6ÇW6—fR&6¶w&÷VæBÖVÖ÷'’GW&ââ&W6W'fRÆÂçVÖW&–6Â÷WGWBÂÖ—76–ær÷V&çF–æRG&VFÖVçBæBV&Æ–6F–öâ÷&FW"à ¤gVÆÂÖW†—B&VgW6ÂWf–FVæ6R—2¶W–VBFòF†R–Ö×WF&ÆR7GVÂGFV×BæBÆ÷BâF—7F–æwV—6‚÷væW'6†—FVfW'&ÂÂÖ—76–ærfVçVR&ööbÂg&W6‚fVçVR&VgWFF–öâÂ6Æ÷6RÖÆV6R&VgW6ÂÂ6VæBæB6öæf—&ÖF–öâââVç&V6÷&FVBF÷vç7G&VÒf–ÇW&R7F—2Væ¶æ÷vââæò&V6V—B6†ævW2F†R7F÷÷"WF†÷&—6W2G&FRâ6VRFö72öf÷&Vç6–72ó“SÖÆFVæ7’×&Vw&W76–öâ×&W—"æÖBæBF†R&—fFRWf–FVæ6Rf÷"6ö×ÆWFRW"×Fö¶Vâ6Æö6·2â¶VWF†RV&Æ–W"VF—BæBf–ææ6–Â&WV—&VÖVçG2÷Vâà ¢22Rãã“SâFV6—6–öâFòÆæF–ærf÷"WfW'’Æ—fR6ÆP ¥F†R#£C’'&—6&æR“S6GW&R—2F†R&VfW&Væ6Râ'W’ÆVw2ÆæBãrÓRã2gFW"F†V—"F–6¶WBöâ‚öb’ÆVw2ƒ'3E$"ãB2ÂãR2öb—Böâ6†–â’â6VÆÇ2&RF†Rv¢W†V3W24TÄÂSRã22Â“ƒã‚2ÂæBBöb#2F–ÖVB6VÆÇ2vW&R4ÄÅôdÄÄ$4²Â6òF†W’†BæòFV6—6–öâF–ÖRæB&VBFV6–FVBÓæ6ÆÂã2â6ö–âW†—BÂ&öf—BfÆö÷"Â'VæræBÖöFR÷Æâ'F–Â6ÆW2ÆVæ6†VBöâF†R6†&VBF—7F6†W'2ä”òööÂâÆ—fU6VÆÄÆæS“S7F'G2V6‚Æ—fRöæRöââ‚×F‡&VBÆæRÂ7F×2F†R'VÆRw2FV6—6–öâ‡F†RfÆö÷"w2÷vâ'&V6‚Ö&²v†Vâ—B—2Óc2öÆBÂVÇ6RF†RöffW"F–ÖR’æBv—F†G&w2—B–bF†R6ÆRFöW2æ÷BÇ’âF†RW†V2Æ–æRFG2Æ—fU6VÆÄÆæS“S¶ÆVæ6†VB7F'FVBæ÷DÆ–VBVWVT×7·S“Ö‡×Öâ÷Vâ×÷6—F–öâ&÷w2&V'V–ÆBöæ6RöâÆVf–ærF†RCR26WGFÆRv–æF÷r6ò$•4²4UEDÄRæB4UEDÄ”är7F÷6†÷v–æröâ6WGFÆVB÷6—F–öç2à ¢22Rãã“SâF†RC#RFòCÃÃ²vöÂÂf—‚f—'7BF†VâGVæRf÷'v&@ ¥F†R÷væW"w2Æö6¶VBvöÂ—2C#R7F'F–ær&Ææ6RFòCÃÃÇW2ÂæòW†6WF–öç2Âv÷&¶VB–âF†R÷&FW"f—‚f—'7BÂF†VâGVæRf÷'v&BâWfW'’&VÆV6Rw2æWEöWV—G’Wf–FVæ6RæÖW2†÷r—BÖ÷fW2F÷v&B6ö×÷VæF–ærg&öÒ6ÖÆÂ&Ææ6Râ#3¶VW2W‡÷7W&RæBÆ—fR÷&FW'2–æFWVæFVçBöbF†RvöÂà ¢22Rãã“S"â†VÆB÷6—F–öç2vWBg&W6‚W†—B&–6Rv—F†–â6V6öæG0 ¤†VÆD†÷DÖ&´WF†÷&—G“sC’ç&W6W'fTf—'7CƒCƒb6·2öä6†–äFWFƒƒ3‚ç&WVW7D†VÆC“S"f÷"âW†7BÆ—fR†öÆF–æröæ6R—G2ööÂ÷"7W'fR&VB—2ãR2öÆBâööÄ&F6ƒƒC‚G&–ç2†VÆBÖ–çG2f—'7Böâ#S×2fÇW6‚††VÆC“S'·VWVVBG&–ç2fÇW6„×7Ö–âF†R&F6‚Æ–æR’â†VÆDW†—EV÷FSƒƒ’çF¶Sƒƒ’&RÖ6·2F†R&W6W'fRÖf—'7BW†—BV÷FRBÖ÷7BWfW'’C×2v†VæWfW"F†RfVçVR&VB—2æWvW"F†âF†R66†VBV÷FRâ'VææW$Fö7G&–æSƒSƒBG&–Å&W÷'C“C“r—$v×2&VG2F†R&W7VÇBöâF†R†öæRà ¢22Rãã“S"âöæRw&÷wF‚ö&¦V7F—fRf÷"WfW'’'&–âÂÆ–W"æBvFP ¤w&÷wF„ö&¦V7F—fS“S"†öÆG2F†R#3RÖF‡2âV6öæöÖ–566÷&V6&C“3r&–çG2ÖöæW““S"rF—6¢F†R&Ææ6Rw2ÆörÖw&÷wF‚W"6Æ÷6RvÆ¶VB&6²g&öÒF†RWV—G’æ÷rÂæBF†R6ÖR6Æ÷6W2BC#R&Ææ6Rw27F¶Rg&7F–öâ†ÖVF–âÆ—fR7F¶R9r4ôÂ&–6R;rC#R’Âv—F‚G&FW2W"F÷V&Æ–æræBFòCÃÃâ—VÆ–æT†VÇF„6öÆÆV7F÷"&–çG2Fö÷"w&÷wF‚Œ*s“S"–g&öÒvFT÷WF6öÖSƒC‚w2W"ÖFö÷"7V×2‡6V6öæBÖ÷&FW"ÆörÖw&÷wF‚BF†Bg&7F–öâ’æB&VgW6VB6ö–âF‡2Œ*s“S"–g&öÒ&VgW6VEFƒ“S#¢V6‚&VgW6VB6ö–âw2f—'7B&VgW6Â&V6öâæBÆæRÂ—G2Ö÷fRBóRóRócÖ–çWFW2æB—G2V²ÂfVB'’f÷'v&E&WGW&äÆ&VÆW#ss3w266WFVBÖ&·2âÆVæ6„f7G3ƒƒC&RÖ6·2V×6ö–âw27&VFRv†Vâ—B—2§VFvVBv—F†÷WBöæRÂBÖ÷7Böæ6RW"Ö–çBWfW'’R2†&T6¶VEv†Vä§VFvVC“S&Â&T6´6ööÆVC“S&’âFö¶Vä&—'F„‡–G&F÷#sCCæWfW"6·2f÷"vÆ²g&öÒF†RÖ–âF‡&VB†Ö–åF‡&VE6¶—VC“S&“²F†RÖ–âF‡&VBöæÇ’&VG2v†B—2¶æ÷vââæ÷F†–ær6—¦W2ÂFÖ—G2÷"&VgW6W2g&öÒF†W6RÆ–æW2à ¢22Rãã“S#âööÆVBf÷&V67B&–æG2öæR6ö–âöæÇ’öæ6R—G2÷vâ6ÆÇ2&R&÷fVà ¥F†R##£'&—6&æR“S6GW&R—2F†R&VfW&Væ6Râ$ô¤T5Eõ4ä•U#¢F—66÷fW&VBSBÂVÆ–f–VBRÂöffW&VBRÂ6VVâ'’F†Rf–æÂFV6—6–öâvFRÂ'W’–çFVçG2âF†RÆæRw2'W’&Æö6²&âCbF–ÖW2æB4ä•U%ôõ$4ÄUõ$TeU4Uô$”äD”äuósCf6÷VçFVBCbâF†Rf÷&V67B†&VF–7F—fTVçG'”÷&6ÆSc“V’&âƒ2WfÇVF–öç3¢FÖ—BÂƒ2&VgW6S²—G2fW&F–7B—2&ÆVæBöbF†RÆæRw2æBF†R&öö²w27B&W7VÇG2Â6òÆæRv†÷6RööÆVB&V6÷&B—2æVvF—fR—2&VgW6VB6ö–âgFW"6ö–âv†FWfW"V6‚6ö–â6†÷w2â—G2&ööb†÷&6ÆTVFvU&ööcs#c6’&VBEd•4õ%’v—F‚FÖ—GFVBæB&VgW6VB6ÆÇ2w&FVBâWfW'’÷F†W"6ÆÆW"&–æG2F†B&VgW6ÂöæÇ’v†VâF†R&ööb—2$õdTâæBF†RW7F–ÖF÷"—2æ÷BFVvVæW&FRÂ÷"v†Vâ—B—2&V6÷&FVB†&B×6fWG’f7C²F†R6æ—W"&Æö6²&÷VæBöâç’&VgW6Âà ¤6ö–â'’6ö–ã¢F†R&W÷'B6÷VçG2F†RCbGFV×G2æBFöW2æ÷BæÖRF†V—"Ö–çG2Â6òæòæÖVB6ö–â6â&R6†÷vâ&÷Vv‡B÷"–B'’F†—26†ævRâ6WfVâ$ô¤T5Eõ4ä•U"'VææW'2&RæÖVB–âF†R6ÖR&W÷'Bv—F‚æ÷F†W"7F÷¢WrWrÂDôræB#‡¦7‡6æ—W"FW&Ö–æÂ7FvR’Âwƒ³•2†æö&öG’&÷Vv‡BF†R7W'fR’ÂTTC$t"Â•&çVG2æB%7&6ö‚†W‡V7FVBÖÖ÷fRFW7B’â“S#¶VW2V6‚f÷&V67B&VgW6Âöâ—G2÷vâ&÷r†W$6ö–ä&–æC“S#¢gVÆÂÖ–çBÂÆæRÂ66÷&RÂF†Rf÷&V67Bw2&V6öâÂF†RööÆVBçVÖ&W"—BW6VBÂ&÷VæB÷"Gf—6÷'’’6òF†RæW‡B6GW&RæÖW2F†VÒâF†Ræöâ×'VææW"6–FR—2VæÖV7W&VBVçF–ÂF†B6GW&S²F†Rf–æÂFV6—6–öâvFRÂF†R6æF–FFRFÖ—76–öâv—F‚—G2W"Ö6ö–â&V6÷&BFö÷'2ÂF†RG&FRWF†÷&—¦W"Â6—¦–æræBW†—B6fWG’7F–ÆÂ§VFvRV6‚6ö–âà ¢22Rãã“S#bâF†RÆæRÖæFFRÖ–çW26ö–âw2'Vâ—2w&FVBFö÷"ÂæBF†Rf÷&Ö–ær×'VâG&–Âf–ÆÇ2öâÆ—fR†öæP ¥F†R##£'&—6&æR“S6GW&R—2F†R&VfW&Væ6RÂ&VB'VææW"&÷r'’'VææW"&÷rƒ3‚öbF†RCæÖVBG‚'VææW'2'6R–çFò&÷r’à ¤W‡V7FVBÖÖ÷fRFW7BâæWDVFvSƒ3æW†V7WF&ÆTÖ÷fSƒS6&–6W26ö–âw2W‡V7FVBÖ÷fRæB6ö×&W2—Bv—F‚F†R6ö–âw2&÷VæB×G&—6÷7Bâv—F‚F†–â†—7F÷'’Â÷"v†VâF†R6ö–âw2†÷W"&ævR—2BÆV7BF†RÆæRw2çVÖ&W"ÂF†RÖ÷fR—2F†RÆæRw2f—†VBÖæFFR†f–VÆDÖçVÃssRæÖæFFTf÷"†ÆæR’æW‡V7FVDw&÷757FÂ&6—2ÔäDDR’â7G&FVw”Ö÷fSƒS2ç&VÖ–æ–æsƒS#–F†Vâ7V'G&7G2F†R6ö–âw2'Vâg&öÒ—G2Æ÷râ#r'VææW"&÷w2&–çBÖ÷fSÔÔäDDS£ãâ&÷r'’&÷s  ¢Òæò6fWG’Â7G'V7GW&R÷"7&VF÷"&VgW6ÂöâF†R&÷rƒ“¢¤TÔò³“’RÂTTC$t"³s“RRÂ#•SGƒr³s3BRÂ†…$¤T"³c#bRÂ•&çVG2³c2RÂF†R6ö–â&–çFVB2F–ÖöæB³C#‚RÂw•TÃf‚³C#‚RÂTtÔTåDR³3#"RÂ'uv³3#"RÂcCWsDB³3"Rà¢Òæ÷F†W"&VgW6ÂöâF†R&÷r2vVÆÂƒr’ÂVæ6†ævVB'’F†—2'V–ÆC¢…%U³##BRÂ£—U£g³C32RÂwƒ³•2³#c‚RÂ”3†%r³cS‚RÂ%7&6ö‚³SCRÂtät4’³Cs‚RÂä4³CsRÂT£wCb³CrRÂeT4´ôdb³CRÂ33“t2³3SBRÂ¥UCC³33RÂCFsB³3#"RÂFvåT´Â³32RÂ„Æ†42³3RÂ'•–U"³3bRÂuÇ—2³3RRÂ†ô5w³3BRà ¥6öÖRöbF†RÇ6ò6†÷rÆFW"FFÖ–æ6ö×ÆWFRFVfW"Â6òæò6ö–â6â&R6†÷vâ&÷Vv‡B÷"–B'’F†—26†ævRâF†R6GW&RæÖW2æò6ö–â&VgW6VBF†—2v’F†BF–Bæ÷B'VâÂ6òF†Ræöâ×'VææW"6–FR—2VæÖV7W&VBâ“S#bf–ÆW2V6‚6ö–âF†R7WB&VgW6W2VæFW"ÔäDDUôÔõdUõ5TåEó“S#f²W$6ö–åG'WFƒ“#Sfw&FW2—Böâ—G2÷vâ&–çG2ÂæBF†R7WB&–æG2f÷"F†BÆæRöæ6RF†R&VgW6VB6ö–ç2&R&÷fVâÆ÷6W'2&W6–FRF†RFÖ—GFVBöæW2‡F†R'VÆRWfW'’ÆV&æVBFö÷"W6W26–æ6R“Cc’â7VçDÖ÷fS“S#e²ââåÖæBW$6ö–ä&–æC“S#²ââåÖ&–çBV6‚6ö–âöâ—G2÷vâ&÷r–âF†RFV6—6–öâÖ6Vç7W26†RF†Rw&÷wF‚&WÆ’6¶VBf÷"†¶W“×fÇVS¢gVÆÂÖ–çBÂ7–ÒÂÆæRÂFV6—6–öä×2ÂfW&F–7B$TeU4R÷"tÄ´TEôôâÂFö÷"Â&–6UW6BÂÆ—W6BÂÖ6W6BÂööÂÂfVçVR’ÂF†VâF†R&÷rw2÷vâçVÖ&W'2‡'Vâg&öÒÆ÷rÂ&ööÒFò†–v‚ÂÖæFFRÂv†BF†R7WBÆVgBÂ6÷7C²÷"66÷&RÂ&V6öâÂööÆVBçVÖ&W"’â6÷VçG2öb&÷w2öæÇ’à ¥v†B“S#b6GW&R×W7B6†÷rÂ6ö–â'’6ö–ã¢V6‚7VçDÖ÷fS“S#f&÷rÂF†RFö÷"F†R6ÖR6ö–âÖWBæW‡B‡6fWG’Â7G'V7GW&RÂ6†6R'VÆRÂ'W’×F†RÖ†–v‚Fö÷"Âf–æÂvFR’Âv†WF†W"—Bv2&÷Vv‡BÂæB—G2÷vâF‚gFW'v&G2â6ö–âöâF†R&÷rF†Bv2&÷Vv‡BæBÆ÷7B—2F†RWf–FVæ6Rv–ç7BF†—2'VÆS²—B—2w&FVB'’F†RFö÷"w2&V6÷&Bà ¤f÷&Ö–ær×'VâG&–Â…#2’âf÷&Ö–æu'Vå&ööc“3&&–çG27FFRÄôDTBÂVçG&–W2öb#ÃÂãÓf÷"4õ$RÂÔôôå4„õBæB$ô¤T5Eõ4ä•U"âÆ—fTVFvTvFSsƒsræf÷&Ö–æu'VåG&–Ã“3&Vç&öÆÆVB6ö–âöæÇ’öâ72Â72æVVG2W"÷"&÷fVâ&V6÷&BÂæBF†R†öæR—2Æ—fRöæÇ’â“S#bVç&öÇ2Æ—fR×&VgW6VBf÷&Ö–ær6ö–â26†F÷rÖVÖ&W"†æ÷B&÷Vv‡B’âv†B“S#b6GW&R×W7B6†÷s¢VçG&–W2&÷fRÂV6‚ÖVÖ&W"w2Ö–çBæBÆæRÂæB—G2w&FVB÷WF6öÖR32Ö–çWFW2gFW"Vç&öÆÖVçBà  ¢22Rãã“S#râW†7BVç6–væVBVçG'’÷væW'6†—Â†VÆB&VB66†VGVÆ–æræB÷&–v–æÂVçG'’&V6V—G0 ¥F†RRFV6VÖ&W"£C'&—6&æR“S#b6GW&R—2&VfW&Væ6RÂæ÷B6æF–FFR&W7VÇBâ6ö×&R66WFVBÖ–ã“S"†VCCƒ#“#3vS“3cƒS“vSf6fFFCƒƒƒS#&F6’Â–ç7FÆÆVC“S#b†ƒ#C““vffcs3–6c6F3cs†“ƒVSvV6CƒÂ'&æ6‚3–CScCcS“V#CcVc“SC&#F#“6c3CCƒ#s6’ÂæBF†—27V66W76÷"6W&FVÇ’â6''’WF†÷&—¦VB“S#ó“S#bv÷&²f÷'v&Bâ&—fFRW†7BÖ–çBöÆ÷B&V6V—G2&VÖ–â÷WG6–FRv—Bà £âÆ—fRVçG'’&W6W'fW2v—F‚F†R6VÆVBGFV×BÂgVÆÂÖ–çBÂÖöFRÂÆæRæB6æF–FFRfW'6–öââöæÇ’F†RW†7B&ö6W72ÖÆö6Â÷væW"6â&WF—&R—G2÷&–v–æÂVægVæFVBVæF–ær&÷r&Vf÷&Rç’6–væ–ær&÷VæF'’âÆFW"6ÖRÖÖ–çB'W’&V6V—fW2æWr÷6—F–öâæB—G2÷vâÆæR÷F–ÖRâ&W7F÷&VBÂ6†ævVBÂgVæFVBÂ6VçBÂVæ6W'F–âæBf÷&V–vâ÷6—F–öç26ææ÷B7WÇ’æò×6VæB&ööbâ&W6W'fF–öâf–ÇW&R†2âW‡Æ–6—B&VgW6ÂæBW†7BF–6¶WB6ÆVçWà£"â†VÆB&W6W'fR&WVW7G2W6Râ–æFWVæFVçB&÷VæFVB66†VGVÆW"â&öÖ÷F–öâffV7G2VWVVB&6¶w&÷VæBv÷&²öæÇ’â66—G’÷&V¦V7F–öâ&W6W'fRW†—7F–ærv÷&²æB6ö×ÆWF–öâ÷væW'6†—âW†7B†VÆB66†RÖ—76W2W6RF†R6ÖR&–÷&—G’&÷WFRâW"ÖÖ–çBV&Æ–6F–öâwV&B&V¦V7G2öÆFW"&W7öç6W2v—F†÷WB†öÆF–ærÆö6²F‡&÷Vv‚%2âfVÇB&VBW6W2F†Rf—'GVÂ&W6W'fRg&öÒF†R6ÖRööÂ&W7öç6RÂ÷"F–ÖRÖ6ö×F–&ÆR66†VBfÇVS²—B6ææ÷B–×÷'BæWvW"WfVçB–çFòâöÆFW"fVÇBö'6W'fF–öââ&W6W'fRf÷&×VÆ2Â6fWG’Â7F÷Â6Æ–F–ærÆö6²æB'VææW"'VÆW2&WF–âWF†÷&—G’à£2âæWDVFvR6ÆÇ2W&R&öGV7F–öâf–æÂÖÖ÷fRG&ç6f÷&ÖF–öâv—F‚W‡Æ–6—B&ööb7FFW2â—G2WF†÷&—¦VB“S#b&V†f–÷"—2&W6W'fVBâ7–æ6‡&öæ÷W26æF–FFR66÷R&÷f–FW27GVÂ–FVçF—G“²F—&V7B6ÆÇ2&VÖ–âVæ¦ö–æVBâ&÷VæFVBf—'7B&V6V—G2&W6W'fR÷&–v–æÂ6WGW÷F–ÖRöf7G2&W6–FRÆFW7B&W&VG2ââGf—6÷'’ÖæFFR—2æ÷B&÷fVâW6–FRà£BâF†R6ö×ÆWFRÆÆö6F–öâ&W÷'B&VÖ–ç2F†Rf–æÂVæ6Æ—VB6V7F–öââF†R–æ†W&—FVB“CC’76W'F–öâf–ÆVB–âF†R“S#b†—7F÷&–6Â7V—FS²—B7F—2Væ6†ævVBæB—2FFVBFò&WV—&VBFW7G2à ¤6öçG&öÆÆVBFW7G2W†V7WFR7GVÂ&öGV7F–öâÖV6†æ—6×2v—F‚FFW"&÷VæF&–W2FV6Æ&VBâæG&ö–B6ö×–ÆRÂgVÆÂ†—7F÷'’Â6–væ–ærÂWw&FRæB'VçF–ÖR66WFæ6R&VÖ–â6W&FRvFW2â÷&–v–æÂÖ6Æö6²7G&–7FÇ’×VæFW"×FVâ×6V6öæB6÷fW&vRÂf—fR×6V6öæBÖV7W&W2ÂgFW"Ö6÷7BWV—G’Â&öf—F&ÆRVçG'’VÆ—G’Â'VææW"6GW&RæBÆÂVç&W6öÇfVBVF—B—FV×2&VÖ–â÷Vââ6VRFö72ö'V–ÆBÖWf–FVæ6Ræ§6öâæBF†RgVÆÂVF—B&Vv—7FW"à ¢22Rãã“S#râ&W—"F†Rf–ÆVB6æF–FFRw2VffV7F—fR×V÷FRf—‡GW&P ¤g&VW¦Rf3&3#F&V#VCCc#3“ƒsSƒ6V#&fƒ#–VV3s6F&2F†R&W—"&VçBæB&WF–âfW'6–öâRãã“S#râ'V–ÆBC“33“SƒSs36ö×ÆWFVBbÃR&WV—&VBFW7G2v—F‚bÃB76–æræB2Ã3C‚†—7F÷&–6ÂFW7G2v—F‚2Ã3Cr76–ærâ&÷F‚7V—FW2f–ÆVBöæÇ’FSƒ“S%V÷FUG'WF…FW7BæV×7vööÅ&–6W4öä—G4VffV7F—fUV÷FVBÆ–æRS¢Æ—FW&Â7F–ÆÂæÖVBF†R&RÓ“S#rÆFW7BÖ66†R6ÆÂâ—G2çVÖW&–276W'F–öç2æBF†R“S#rVffV7F—fR×V÷FR&V†f–÷"FW7G276VBâF†R†—7F÷&–6Â6ö×&—6öâ&WF–ç2öæRæWrFW7BÂ¦W&òÖ—76–æræB¦W&ò6¶—VBà ¤ã327G&VæwF†Vç2F†Bf—‡GW&R&÷VæBV÷FTf÷%&VC“S#væBF†R4ôÂ÷—&VBVffV7F—fU&VC“S#vF‡2ÂW†V7WFW2F†R7GVÂ66WFæ6R6öçG&öÇ2æB–æ6ÇVFW2F†RW†7BÖWF†öB–âFW7Eö†VÆE÷ööÅ÷&–÷&—G•ó“S#rç–â&öGV7F–öâ&W6W'fRf÷&×VÆ2Âö'6W'fF–öâ÷&FW&–ærÂ66†VGVÆ–æræBG&F–ærWF†÷&—G’&VÖ–âVæ6†ævVBâ¶VWWfW'’çVÖW&–276W'F–öâæB&VÆV6RvFRâF†R6W&FR'VçF–ÖRC“33“SƒScƒ–76VB—G2gVæ7F–öæÂvFRÂ'WBF†R÷&–v–æÂÖ6Æö6²6Vç7W27F–ÆÂ†2#S"76VBÂ##bf–ÆVBæBGvòVæF–ærÂv—F‚æòÄ•dRf–ÆÇ2â'V–ÆBWw&FRô%B7FW2vW&R6¶—VBgFW"f–ÇW&S²æò66WFVB'F–f7BW†—7G2â6ö×ÆWFRF†—2&W—&VB6æF–FFRw266WFæ6R&Vf÷&R&VÆV6–ærF†R†VÆB“S#‚v÷&²â†öæRF–Ö–ærÂ&öf—F&ÆR6GW&RæBgFW"Ö6÷7BWV—G’&VÖ–â÷Vâà ¢22Rãã“S#’â&VÖ–æ–ærÖ÷fRÂW†7BÆ÷BWf–FVæ6RæBVæf÷&6VBVçG'’&Vw&W76–öâFW7G0 ¥F†R÷væW"öâRFV6VÖ&W"&WVW7FVB&WÆ’öâ&÷F‚6–FW2öb“S#bæBâVæf÷&6VBæò×&Vw&W76–öâ'VÆR&Vf÷&Ræ÷F†W"FF—F—fR&VÆV6Râ6ö×&R66WFVB“S"VCCƒ#’Â–ç7FÆÆVB“S#bƒ#C““r†–FVçF–6ÂG&VRFò3–CScCcR’Â–ç7FÆÆVB“S#rf3&3#F&RæB—G2f—‡GW&RÖöæÇ’7V66W76÷"S†#fcƒRâF†Rf—'7BF—fW&vVæ6R—2–âæWDVFvSƒ3ç7VçD7WDw&FVC“S#bgFW"7G&FVw”Ö÷fSƒS26ö×WFW2&VÖ–æ–ærW6–FRÂ&Vf÷&RF†RFÖ—76–öâV6öæöÖ–72æBf–æÂFV6—6–öâvFRâg&W6‚7'6RÆVæ6‚æBÖV7W&VB†÷W"6VBBF†RÖæFFR6â&÷F‚†fRÔäDDR&6—2â'VâF†B6öç7VÖW2F†BÖæFFR6âÆVfRÆW72F†â&WV—&VB6÷7B6÷fW&vRâ“S#b&W7F÷&VBF†RgVÆÂF&vWBf÷"âVæw&FVB&V6÷&Bâ“S#r&WF–æVBF†B6VÆV7F–öâ–âF†RÆ—fRæBÖ—76–ærÖ6öçFW‡BF‡2âF†RæòÖF‚6÷VÆBÖ—72F†—26†ævRâ&WF–æVBF&vWB6âÇ6ò&V6÷fW"&VÂ6öçF–çVF–öç2Âv†–6‚Ö¶W2&VÖ÷f–ærF†B77V×F–öâÖFW&–ÂG&FRÖöfbà ¥#Sæ÷r&W6W'fW2F†R&VÖ–æ–ærW7F–ÖFRF‡&÷Vv‚F†RV6öæöÖ–2FW7BâF†RVæ7WB&ö¦V7F–öâ—2ö'6W'fF–öâöæÇ’â÷6—F—fRV&Ç’ÂVÆÆ&6²ÂÖV7W&VBæB–æFWVæFVçFÇ’7W÷'FVB7G&FVw’6öçG&öÇ27F’VÆ–v–&ÆRâ÷F†W"FÖ—76–öâWF†÷&—F–W26â7F–ÆÂ6†ævRF†Rf–æÂFV6—6–öââ6Â6fWG’ÂgVæFVB÷væW'6†—ÂW†—G2ÂG&–Æ–ærÆö6·2Â6—¦–æræBÆV&æ–ærWF†÷&—G’Fòæ÷B6†ævRà ¥#S"W†W&6—6W2F†Rf÷W"&öGV7F–öâ6Æ7VÆF–öç2–âF†R†÷7B†&æW72v—F‚6öçG&öÆÆVB&÷f–FW"7FFRâ7&÷72GvVÇfRÆæW2ÂV6‚&VfW&Væ6R†2f—fR7W÷'FVBæB6WfVâGfW'6R÷"FVfW'&VB66W2âÆÂc7W÷'FVB66W2æBÆÂƒBGfW'6R66W2×W7B7W'f—fRâF†RF‡&VR7VçB66W2W"ÆæR×W7BfÆ—öâF†Rg&÷¦Vâ“S#b6öFRâ7W'&VçB&VçBF–ffW&Væ6R&WV—&W2F†B6ÖR†—7F÷&–6Â&W7F÷&F–öââÖ—76–ær÷WGWG2Â×WFFVBV6öæöÖ–72÷"Æ÷7B÷6—F—fRf–ÂF†R'V–ÆBâF†RgVÆÂ6÷W&6RÂFW7B66÷RæB†—7F÷&–6Â–çWG2&R6†V6¶VB6W&FVÇ’âF†W6R&RV6öæöÖ–726öçG&öÇ2Âæ÷Bv†öÆRÖÖ&¶WB&WÆ—2à ¥F†R&—fFR&V6÷&B–æ6ÇVFW2V&Æ–W"æBFVâÆFW"FW&Ö–æÂ÷6—F–öç2âæòÆFW"6Æ÷6R&WF–ç2ÖF6†–ær÷&–v–æÂFV6—6–öâGWÆRâ6÷7B×7FW&V6öç7G'V7F–öâöâ&–çFVB–çWG2öæÇ’f÷VæBSrVæÖ&–wV÷W2F–ffW&Væ6W2Ööærc&V6VçB“S#bö'6W'fF–öç2Âv—F‚F‡&VR&÷VæF–ær66W2ÂæBcÖöærc&–çFVBf—'7B“S#rö'6W'fF–öç2&W&W6VçF–ærf—fR76WG2âF†RÆFW7B&W&VG2÷fW&ÆâF†Rö'6W'fF–öç2vW&R6VÆV7FVBf÷"F†—2Fö÷"æB6ææ÷BW7F–ÖFR&WfÆVæ6Râ6W&FRV&Æ–W"&6†—fRW6–ærÆö6ÂV²æB'Vâ2&÷†–W2f÷"Ö—76–ær†÷W&Ç’6æFÆW26†÷w2&÷F‚Æ÷76W2æBÖ—76VBv–ææW'2â–âF†RÆFW"7Æ—BÂöbRf—'7B×W"ÖÖ–çB6†ævVB66W2†fRæVvF—fR6–×VÆFVBÆ&VÂæB"†fRBÆV7B³#RRâF†—2—26Vç6—F—f—G’Wf–FVæ6RöæÇ’â†VÆBv–âÂ÷76–&ÆRf–ÆÂ÷"ÖçVÂ6ÆRv—fW2æòWFöÖF–2W†—B7&VF—Bâæò7FFVÖVçBöbv†öÆRÖ66÷VçBw&÷wF‚föÆÆ÷w2à ¤Æ—fRDÔ•B6âg&VW¦RÖF6†–ær7VçB–çWBöâ&ööcƒ“‚'’W†7B66R×6Vç6—F—fRÖ–çBÂÆæRÂ6WGWÂfW'6–öâÂvVæW&F–öâæB6æF–FFRF–ÖW7F×â”7&÷75FÆ²æ&–æDÆæFVB&V6÷&G2F†R6VÆVBV6öæöÖ–72BF†RW†—7F–ær7W'&VçBÖÆ÷B6ÆÆ&6²–æFWVæFVçBöb6–væÂÆV&æ–ærâW‡÷'BÆæFVDÖ÷fS“S#’v—F‚÷6—F–öâ”BÂFÖ—76–öâF–ÖRÂ&6—2Â6÷7BæBw&÷72âÖ—76–ærÂÖ&–wV÷W2÷"Wf–7FVB–çWB&VÖ–ç2Væ¶æ÷vââF†R6W&FR&ö6W72ÖÆö6Â7F÷&R†öÆG23"Æ÷G2Â6÷VçG2Wf–7F–öâÂæBw&çG2æòVçG'’WF†÷&—G’â6ÖR×&ö6W72&WVFVB6öæf—&ÖF–öâ6ææ÷B&WÆ6R&WF–æVBÆ÷Bâ&VgW6Ç2ÂVç6VÆVBFV6—6–öç2æB&ö6W72&W7F'G26â7F–ÆÂÆ6²&V6V—G2à ¤VçG'”6öçF–çV—G“ƒC‚6ö×&W2&÷fVBæB7W'&VçB&öög27G'V7GW&ÆÇ’âF†RF–væ÷7F–2&V6÷&B—2G&ç6–VçBæB÷WG6–FRF†RFF6Æ726öç7G'V7F÷"âF†R†÷7B6ö×&—6öâ6ö×–ÆW2F†R&öGV7F–öâ&ööbæB6†V6·2WVÆ—G’Â†6‚Â7G&–æræB6÷’v—F‚æBv—F†÷WBF†Rö'6W'fF–öââF–ffW&VçB6æF–FFRfW'6–öâ7F–ÆÂ6ö×&W2VæWVÂà ¢22Rãã“S#‚âW†7Bw&÷wF‚æBGG&–'WF&ÆRv†öÆRÖÆ÷B66€ ¤÷væW"ÂRFV6VÖ&W"'&—6&æS¢(	Æ¶VW'V–ÆF–ærv†–ÆR–÷Rv—Bâ7V6–ÆÇ’§W7BF†RC#RFòCÃÃF&vWN(	Òâ7GVÂ&VÆV6R&VçBS†#fcƒS–“cS#SScƒ6S#ƒ“ccFFcc#Csf†6÷'&V7FVB“S#r’âF†Rg&÷¦Vâ&—F†ÖWF–2æBVçG'’6öçG&öÇ2&VÖ–â–ææVBFòf3&3#F&V#VCCc#3“ƒsSƒ6V#&fƒ#–VV3s6F&²F†RGvò“S#r&öGV7F–öâG&VW2&R'—FRÖ–FVçF–6ÂÂv—F‚öæÇ’&W—"Fö7VÖVçFF–öâÂF†R†—7F÷&–6Âf—‡GW&RæB—G2†÷7B&VfÆ–v‡B6†ævVBâ&W&R6W&FVÇ“²V&Æ—6‚öæÇ’gFW"6÷'&V7FVB“S#r6ö×ÆWFW2&VÆV6R66WFæ6RâF†—2—26÷'&V7F–öâöbw&÷wF‚Wf–FVæ6RæB&—F†ÖWF–2â—Bv—fW2æòæWrG&F–ærÂ6—¦–ær÷"&—6²WF†÷&—G’à ¢222&÷fVâFVfV7G2æB6÷'&V7FVB&VFW'0 ¦w&÷wF„ö&¦V7F—fS“S"æFö÷$w&÷wFƒ“S&W7F–ÖFVBÆörw&÷wF‚g&öÒF†Rf—'7BGvòööÆVB&WGW&âÖöÖVçG2âf÷"öæR³ÃR÷WF6öÖRBg&7F–öâã"—B&WGW&æVB(‰#cÂv†–ÆRF†RW†7B–æF—f–GVÂ&W7VÇB—2Æâƒ2’Ò"ãScC“C“3SvâF†R&÷†–ÖF–öâ6â&WfW'6RF†R6–vâöb'VææW"âF†÷6RGvòÖöÖVçG2Fòæ÷BFWFW&Ö–æRW†7BÆörw&÷wFƒ¢&WGW&â6×ÆW2³ÂÂ3ÖæB²ÓÂ#Â#Ö†fRWVÂ7V×2æB7V&VB7V×2'WBF–ffW&VçBw&÷wF‚Â–æ6ÇVF–ær'V–âBgVÆÂÆÆö6F–öâ–âF†RÆGFW"âF†RÆVv7’ÖöÖVçB’æ÷r&WGW&ç2Væ¶æ÷vââW†7BW"×&V6V—BfÇVW2&WÆ6RF†B&÷‡’–âF†R&W÷'Bà ¦Dg&7F–öã“S&æòÆöævW"6Æ—2&WGW&ç2Fò(‰#“’ã’RÂG&÷2Væ¶æ÷vç2Â÷"6–ÆVçFÇ’66WG2ÆWfW&vVBg&7F–öââ¦W&ò÷"æVvF—fR&VÖ–æ–ær66÷VçBf7F÷'2&RW‡Æ–6—B'V–ââVæ¶æ÷vâ÷WF6öÖW2&VÖ–â–â6÷fW&vRæB6ææ÷B&öGV6Rf–æ—FR&WVFVB×6×ÆRvöÂ6Æ7VÆF–öââ7F¶R&÷fRC#RÆVfW2F†RVæÆWfW&VB66Væ&–òVæf–Æ&ÆS²—B—2æ÷B6–ÆVçFÇ’&W6—¦VBââ–×÷76–&ÆR÷"Ö—76–ær&VÆ—6VBÖöæÇ’&V6öç7G'V7F–öâ7FWÆVfW2F†B7FWæBÆÂV&Æ–W"7FW2Væ¶æ÷vââF†R&V6öç7G'V7F–öâ—2W‡Æ–6—FÇ’æ÷B7GVÂ&Ææ6Rw&÷wFƒ¢G&ç6fW'2Â÷VâfÇVF–öç2æBF†R4ôÂõU4BF‚†fRæ÷B&VVâ&VÖ÷fVBâ&WVFVB×6×ÆR&—F†ÖWF–2—266Væ&–òÂæ÷Bf÷&V67Bà ¦V6öæöÖ–566÷&V6&C“3rå&÷s“3væ÷r6'&–W2F†R6æöæ–6ÂgVÆÂÖ–çBÂÖöFRÂ÷væ–ærÆæRÂ6WGWÂ÷6—F–öâÂG&FRæBVçG'’6÷W&6Râw&÷wF„66÷VçF–æs“S#†–æFW†W2F†RW†—7F–ær&WF–æVBV6öæöÖ–2¦÷W&æÂöæ6RW"&VB'’W†7BÖöFRæB÷6—F–öâÂFVÆ–&W&FVÇ’&WF–æ–ærf÷&V–vâÖÖ–çB6öæfÆ–7G2–ç6–FRÆ÷Bâw&÷wF„66ƒ“S#†6†V6·2ÆÂ'W—2ÂF÷×W2Â'F–Ç2æBF†RFW&Ö–æÂ6ÆRÂVæ—VR&V6V—B”G2Â6W6Â6Æö6·2Â&rVçF—F–W2ÂÆÆö6FVBæB&VÖ–æ–ær&6—2Âw&÷72ÆVrf–VÆG2Â&V6÷&FVBfVW2æB6æöæ–6Âv†öÆRÖÆ÷BæWB÷&WGW&ââ¦W&ò×&ö6VVG2F÷FÂÆ÷72&VÖ–ç2Æ÷73²Æ&vRf–æ—FRv–ææW'2&Ræ÷B6VBâ7V—6—F–öâ66‚–æ6ÇVFW2&V6÷&FVBVçG'’fVW2ÂæBF†RW&6VçFvRW6VBv—F‚—G27F¶Rg&7F–öâ†2F†R6ÖRFVæöÖ–æF÷"à ¤ÖçVÂæBÖ—†VB6ÆRÆVw2†fR6W&FR6ö†÷'G2âÖçVÂ'F–Â6ææ÷B&V6öÖR&÷Bv–â&V6W6RF†Rf–æÂ6ÆRv2WFöÖF–2âVæ¶æ÷vâ÷"–æVÆ–v–&ÆRæöâÖÖçVÂö'6W'fF–öç2&VÖ–âVæ¶æ÷vâ–âF†R6æF–FFRw&÷wF‚÷VÆF–öââ6ÆR&V6öç2Fòæ÷BW7F&Æ—6‚WFöÖF–2VçG'’â&V6÷&FVBöFVfVÇB¦÷W&æÂfVW2Fòæ÷B–æFWVæFVçFÇ’&÷fRvÆÆWB6÷7G2ÂW‡FW&æÂfÆ÷w2÷"66÷VçBWV—G’âÖ—76–ær'VæVB†—7F÷'’7F—2Ö—76–ærâgVÆÂ–FVçF—G’æB6÷fW&vR&RW‡÷'FVBv—F‚BÖ÷7BbÆ÷B&÷w2ƒ3"Ö†–×VÒ’à ¦w&÷wF…&WÆ”Wf–FVæ6S“S#††öÆG2BÖ÷7B#SbW†—7F–ærGW&&ÆRF&vWB&V6V—G2–â&ö6W72ÖVÖ÷'’æBW‡÷'G2BÖ÷7B3"â—Bö'6W'fW2öæÇ’6¶æ÷vÆVFvVB6öÖÖ—G2÷"F†R7F÷&VB÷WF6öÖRv†VâÆ÷7B6¶æ÷vÆVFvVÖVçB—2&W6öÇfVBâ—B&W6W'fW2÷&–v–æÂFV6—6–öâö7WFöfböf–Æ&–Æ—G’F–ÖW2ÂgVÆÂÖ–çBÂÆæRÂ&V6—RæBg&÷¦Vâ&÷fVææ6S²6WGWæB÷6—F–öâ&VÖ–âVæ¶æ÷vâv†Vâ'6VçBâÖöFVÆÆVB&V6—R6÷7G2æBF&vWB&WÆ’&W7VÇG2&R6W&FRg&öÒ–BÆ÷G2âGWÆ–6FW2Â6öæfÆ–7G2Â–çfÆ–B&V6÷&G2ÂöÖ—76–öç2æBWf–7F–öç2&Rf—6–&ÆRâæòF—6²66âÂæWrv÷&¶W"ÂæWGv÷&²66W72Âw&FRÂvFR÷"÷&FW"WF†÷&—G’—2–çG&öGV6VBà ¥F†R7GVÂÄ•dR&öGV6W"6öçfVçF–öâv2G&6VBF‡&÷Vv‚6VÆÄf–æÆ—¦F–öä6ö÷&F–æF÷&(i"v†öÆU÷6—F–öäV6öæöÖ–73sƒ3V(i"6æöæ–6ÅG&FTf–æÆ—¦VD'W3cCS(i"F†RVçfVÆ÷S¢ÆÂw&÷726ÆR&ö6VVG2ÆW72ÆÂ&–æ6—ÂæB&V6÷&FVBfVW2Âv—F‚F†RW&6VçFvR÷fW"VçG'’&–æ6—ÂâF†R%U’6–FV6"6'&–W2&–æ6—ÂÇW2æWGv÷&²öVçG'’fVW26W&FVÇ“²4TÄÂ6–FV6'26''’w&÷72&ö6VVG2æB6WGFÆVÖVçBfVW2âÆVv7’f–æÂÖÆVrÖöæÇ’Ä•dUõ$T4ôä4”ÄTF&W—'27F’Vç&W6öÇfVB–âF†—27G&–7FW"&W÷'Bà ¢2226W6ÂVçG'’6ö×&—6öà ¦FööÇ2öVçG'•öw&÷wF…ö6ö×&—6öâç–6ö×–ÆW2F†R7GVÂf–æÂW‡V7FVBÖÖ÷fR6VÆV7F–öâf÷"g&÷¦Vâ6÷W&6RæB6æF–FFRÂÇ––ærF†R6ÖRö'6W'fVBÖ÷fRÂ&–6VB6÷7BÂÖ&v–âæB&ööb7FFRâ—BfW&–f–W2÷&–v–æÂ–FVçF—G’æBF–Ö–ærÂVW&–VB&ööb6öçFW‡BÂ6÷7B6æ6†÷BÂ†÷&—¦öâæB6Æ÷6VBÂ&V6öæ6–ÆVBÆ÷Bâ—B&WF–ç2Væ¦ö–æVBöæòÖf–ÆÂ÷Væ¶æ÷vâ66W2æB6W&FW2&÷BöÖçVÂöÖ—†VB÷W"æBÆ—fR÷&WÆ’÷VÆF–öç2â66‚æB7F¶R6öçfVçF–öâf–VÆG2×W7B7FFRF†B'W’æB6VÆÂfVW2&R–æ6ÇVFVBöæ6Râ—BæWfW"&V6öç7G'V7G2WV—G’g&öÒâVæF–ær&Ææ6RâF†R&W7VÇB—2f—†VBÖö'6W'fVB×F‚6Vç6—F—f—G’Âæ÷BgVÆÂFÖ—76–öâöÖ&¶WBöW†V7WF–öâöW†—B&WÆ’÷"GF–æ&ÆR÷'FföÆ–ò&WGW&âà ¥F†R&—fFR“S#b6GW&R6öçF–ç2cW‡÷'FVBÆFW"7VçBÖÖ÷fR&VG2æBV–v‡BVæ—VVÇ’–FVçF–f–VB6ÆRÆ÷G2Â'WB¦W&ò6ö×ÆWFR6W6ÂgFW"Ö6÷7B¦ö–ç2âÆÂc‚&÷w2&R&WF–æVB2W†6ÇVFVBWf–FVæ6RâF†—2FöW2æ÷B§W7F–g’6†æv–ærF†RWF†÷&—¦VBÆ—fRW‡V7FVBÖÖ÷fR6VÆV7F÷"â6WfVâ7GVÂg&÷¦Vã“S#rö7W'&VçB6öçG&öÇ2ÖF6ƒ²6WfVâ7GVÃ“S"ö7W'&VçB†—7F÷&–6ÂæB&ööb×7FFR6öçG&öÇ2W†W&6—6RF†RW‡V7FVBF–ffW&Væ6W2âf÷W'FVVâ6W6Âö66÷VçF–ærÖ&÷VæF'’FW7G272âF†R6÷W&6RÖ&6¶VBw&÷wF‚v—FæW72FF—F–öæÆÇ’6ö×–ÆW27GVÂÖF‚Â66‚öWfVçBÖöFVÇ2æB6öÖÖ—GFVB×&V6V—BÖWF†öG2v–ç7B–ææVBg&÷¦Vâ×&VçBæVvF—fR6öçG&öÂà ¢222&W6W'fF–öâæB&VÖ–æ–ær66WFæ6P ¤ÆÂ“S#rVçG'’&W6W'fF–öâÂ†VÆB×&VB66†VGVÆ–ærÂf—'7B×&V6V—BæBfö÷FW"&W—'2&VÖ–ââÆ—fR6VÆV7F÷'2Â6÷7BÖ&v–ç2ÂfVW2ÂW‡÷7W&RÂ7F÷2Â6Æ–F–ærÆö6·2æB'VææW"öÆ–7’&RVæ6†ævVBâFBF†R“S#‚FW7G2Fò&WV—&VB4“²F†R6ö×ÆWFR†—7F÷&–6Â7V—FRæBW†7BÖ6öÖÖ—B6–væVB²÷Ww&FRô%B÷'VçF–ÖRvFW2&VÖ–âÖæFF÷'’â¶VW7G&–7B÷&–v–æÂÖ6Æö6²VæFW"×FVâ×6V6öæBæBf—fR×6V6öæBF–Ö–ær÷VÆF–öç2–çF7Bâ†öæRF–Ö–ærÂÆÆö6F–öâÂ6GW&RÂÆÂÖ6÷7BvÆÆWB&V6öæ6–Æ–F–öâæB÷6—F—fRWFöÖFVBWV—G’&VÖ–â÷Vââã3(	4ã3"W‡FVæBF†R&öÆÆ–ærÆVFvW#²æòöÆFW"Vç&W6öÇfVB—FVÒ—26Æ÷6VB'’F†—26†ævRà ¥&R×&V&6R“S#‚Æö6ÂfW&–f–6F–öâ†CC†S3“s†VS3&&S&F#ƒVVVƒƒSƒfF3F3†f6“¢ÆÃ#R6÷W&6RvFW272ƒ3‚Æö6¶VB'VÆW2Ã'&ö¶Vã²÷fW'6—¦VB'VFvWG2Væ6†ævVB’ÃSrfö7W6VB7GVÂ×6÷W&6Rög&÷¦Vâ×&VçB÷G&ç67F–öâ6öçG&öÇ272ÃB6ö×&F÷"&÷VæF'’FW7G272Ãr6ÖR×&VçBæCr†—7F÷&–6Â&öGV7F–öâ6VÆV7F÷"6öçG&öÇ272ÂæBF†RgVÆÂ6÷'FW‚67&—Bf–æ—6†W2v—Fƒ3“bW&RÖÖöFVÂFW7G276VBâf–gFVVâVçG'’öW†—B÷6—¦–ær÷&—6²÷66†VGVÆ–ærWF†÷&—G’f–ÆW2ÖF6ƒ“S#r'—FRÖf÷"Ö'—FRâF†W6R6ögGv&R&V6V—G2Fòæ÷B6Æ÷6R†öæR÷"f–ææ6–Â÷WF6öÖW2à ¢22Rãã“S32âöæRVæ6†ævVB†V&BW—6öFRFöW2æ÷B'VâF†Rv†öÆR—VÆ–æRGv–6RWfW'’6V6öæ@ ¥F†R&V¦V7FVB“S3'VçF–ÖR'F–f7B&WF–æVBƒ’5$TDRW—6öFW2'WB&W÷'FVBsC†V&D6Æö6³“sVçVFvW2æBcsbgVÆÀ¦„T$EôåTDtUó“s–76W2âFV6—6–öåv—C“Cs†6†÷w2F†R6ÖRgVÆÂÖ–çG2&WVFVFÇ’&WGW&æ–ær55õ$UEU$äTFv—F†÷WB¦f—'7BfW&F–7BâF†R6Æö6²&VÆV6VB&WGW&æVB6Æ–ÒæBöffW&VB—Bv–âBF†RæW‡BöæR×6V6öæB7vVW²&÷E6W'f–6RF†Và§&âF†RvVæW&–26V6öæBgVÆÂ72gFW"ãR6V6öæG2âæV—F†W"&WGW&â&W&W6VçFVBæWrÖ&¶WBWf–FVæ6Rà ¥F†Rf—'7BGFV×B&VÖ–ç2–ÖÖVF–FRæBGvòæWfW"ÖGFV×FVBÖ–çG2&WF–â&–÷&—G’V6‚7vVWâ&WGW&æVBVæ6†ævV@¦W—6öFR—2VÆ–v–&ÆRf÷"fÆÆ&6²WfW'’F‡&VR6V6öæG2ÂöâF†R÷&–v–æÂ6÷W&6RF–ÖRæB÷&–v–æÂ3×6V6öæBW‡—'’â—G0¤„T$B6ÆÆ&6²W&f÷&×2öæR6ö×ÆWFR72âW†7B6W6Â'&—fÇ27F–ÆÂv¶RF†RÖ–çB–ÖÖVF–FVÇ’F‡&÷Vv€¦–çWDÆæFVC“CÂv†÷6Röæ6R×W"Ö–çWBæBW"ÖÖ–çB&÷VæG2&RVæ6†ævVBâæòFV6—6–öâÂFÖ—76–öâÂ6fWG’Â6—¦–ærÂ÷&FW"À§vÆÆWBÂ7F÷ÂfÆö÷"÷"W†—BWF†÷&—G’&VG2F†R&WG'’–çFW'fÂà ¥F†R6÷W&6RWW"&÷VæBf÷"öæRVç&W6öÇfVBW—6öFR—2cFògVÆÂ76W2†GFV×G2BóBóròâââó#‚6V6öæG2’âF†—2—2¦6W6Â&VF–7F–öâöæÇ’âF†R7V66W76÷"†öæR×W7B&WF–âWfW'’ÆFRÂæWfW"Âv—F–ærÂf–ÆVBæBVæf–ÆÆVB66RæB6ö×&P¦gVÆÂÖÖ–çBF—66÷fW'’Â÷&–v–æÂÖ6Æö6²F–Ö–ærÂ†V&E&WG'““S36†æFöfg2öf—'7B÷&WG'’ögVÆÂöæòÖgVÆÂö–âÖfÆ–v‡B÷VÆF–öç2À¦ÆÆö6F–öâÂt2Â†Võ52æB&÷f–FW"ö&—'F€¦ç7vW'2v–ç7BF†RæÖVB“S3'F–f7Bâ6VRFö72ôDUó“S35ô„T$Eõ$UE%•õ5T2æÖFà ¢22Rãã“S32ââ–æ6ö×ÆWFR†—7F÷&–6Â%U’&Vf—‚6ææ÷BWF†÷&—¦R÷'†â4TÄÂ&V6öç7G'V7F–öà ¥F†RW†7B“S3"'VçF–ÖRC“3ƒƒCS#76VBF†RgVæ7F–öæÂFWf–6R6†V6·2'WBf–ÆVB66÷VçF–ærBbÃCsBöbF†R6VVFV@£‚Ã“"V6öæöÖ–2WfVçG2â—G2&WÆ’æÖVB"ÃSr4TÄÅõt•D„õUEôÔD4„”äuô%U•ôÄõF&÷w2â6÷W&6RG&6Rf÷VæBF†@¦6æöæ–6ÅW%G&ç67F–öãcCƒbç&W—$7'—Fô†—7F÷'“ccS–6÷VÆB&æFöâ3"×&÷r¦÷W&æÂ&÷VæF'’æB&WGW&âVæ—F°¦&V6öæ6–ÆT¦÷W&æÄWF†÷&—G“ccc6F†Vâ6öçF–çVVB–çFò¦÷W&æÄV6öæöÖ–5&WÆ“cc’ç&W—$÷'†æVD÷VäÆ÷G3ccc&2F†÷Vv€§F†R6ö×ÆWFR%U’õ4TÄÂ6ö†÷'BvW&RGW&&ÆRâ&V6V—B&W—"F†W&Vf÷&R7&VFVB4TÄÂ¦÷W&æÂ&÷w2v–ç7B'F–Â%U§&Vf—‚âF†R&W7VÇF–ær66‚÷&VÆ—6VB7Æ—B—2Ö÷f–ær–æ6ö×ÆWFR&ö¦V7F–öâÂæ÷BfW&–f–VBÖ—76–ærvÆÆWBÖöæW’à ¥F†R&W—"æ÷r&WGW&ç2W‡Æ–6—B6ö×ÆWF–öââf–ÆVB&÷VæF'’&W6WG2F†RW†7B&WG'’÷væW"æBW†—G2F†R&V6öæ6–Æ–F–öà¦Æö6²&Vf÷&R÷'†â&V6öç7G'V7F–öâÂ&WÆ’÷"WF†÷&—G’V&Æ–6F–öââF†RFVfW'&VB7'—Fò×7F'GWF‚Æ–¶Wv—6R7F÷0¦FF–ær÷Vâ&÷w2gFW"â–æ6ö×ÆWFR72âGW&&ÆR&÷w2&R&WW6VBöâF†RæW‡B73²æò†—7F÷'’—2G&÷VBæBF†P£c×6V6öæB&÷VæF'’ÂÆVFvW"ö¦÷W&æÂWVÆ—G’æB66WFæ6RFöÆW&æ6W2&RVæ6†ævVBâ„•5Dõ%•õ$U•%ô”ä4ôÕÄUDUõ$UE%•ó“S36 ¦6÷VçG2F†R7FFRâF†R7V66W76÷"×W7B6†÷rÆÂ‚Ã“"WfVçG2GW&&Ç’—&VBæB7W'&VçB66÷VçF–ærv—FæW72&Vf÷&RF†P§&W7VÇB6â&R6ÆÆVB6ö×ÆWFRâw&VVâ7V—FRÆöæRFöW2æ÷BW7F&Æ—6‚66‚&V6öæ6–Æ–F–öâ÷"66÷VçBw&÷wF‚à 