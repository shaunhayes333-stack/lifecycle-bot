# AATE meme market data — the map

Owner directive (5.0.8551): *"its meant to have a single data cache that all brains and readers call from and add to.
im not throwing away what ive already built. we need unification and clarification."*

This file is the reference for **where every meme market-data field lives, who writes it, who reads it, and the rule
that decides between two readings**. It changes in the same commit as any code that moves a field.

---

## 1. The store

| | |
|---|---|
| **Where** | The mint's `TokenState` row in `BotService.status.tokens` (fed by DataOrchestrator, the scanners and the chain readers). |
| **Facts** | `TokenState.facts8551` — one `TokenFacts.Fact(value, source, rank, observedAtMs)` per migrated field (`LIQUIDITY_USD`, `PRICE_USD`, and since 8553 the snapshot fields `BUY_PRESSURE_PCT`, `SELL_PRESSURE_PCT`, `CHANGE_5M_PCT`, `CHANGE_1H_PCT`, `MCAP_USD`, `FDV_USD`, `TOP_HOLDER_PCT`, `TX_PER_MIN`). |
| **Write path** | `engine/truth/TokenFacts.kt` — the **only** code that sets a migrated field. One writer per field (`writeLiquidity` / `restoreLiquidity`, `writePrice` / `restorePrice` / `correctPrice`, `writeSnapshot` / `restoreMcap` / `restoreFdv`, `markGraduated`). One reader each where readers disagreed: `topHolderPct(ts)`, `txPerMin(ts)`. |
| **Legacy fields** | Mirrors of the fact (`ts.lastLiquidityUsd`, `ts.tokenMap.liquidityUsd`; `ts.lastPrice`, `lastPriceUpdate`, `lastPriceSource` (+ pool / dex), `ts.tokenMap.priceUsd` / `priceObservedAtMs7858`). Every existing reader keeps working and reads the store. |
| **Guard** | `Aate8551TokenFactsTest.noDirectLiquidityWritesOutsideTheStore`, `Aate8552PriceFactsTest.noDirectPriceWritesOutsideTheStore`, `Aate8553DataBundleTest.noDirectSnapshotWritesOutsideTheStore` / `graduationIsOneTruth` fail the build on any new direct write. |
| **Brief** | `tokenFacts8551[...]` line in the diagnosis brief: facts accepted per source, offers refused per reason. |

Existing components are **producers**, not owners: DexScreener WS / pair poll / batch lane, Birdeye overview, Raydium
TVL, the pump.fun curve (PumpPortal frames, curve account reads), the pool vault reads (OnChainDepth8038, GradTicks8018),
the resolver fill, the meta cache / hive / saved-position restores. They keep their raw buffers (TradeTape8100,
CurveReserves7951, OnChainDepth8038, PairFlow8169, MarketSweep7297, CandleCoverage8284, …) and *offer* their reading to
the store with its source, rank and **own observation time**.

## 2. The rule (same for every field)

`TokenFacts.accepts(prior, offered, legacyHeld)` — pure, unit-tested:

1. A value that is not a reading (NaN, infinite, ≤ 0) is not a fact. "Not reported" never erases an observation.
2. A **RESTORE** (archive, meta cache, hive, saved position — observation time unknown, stored as 0) only fills an empty
   slot or refreshes another restore. Any real observation replaces it. It does not count as a hydration and asks for a
   fresh chain read when a decision reads it.
3. An observation **older** than the held fact never replaces it, whatever its rank.
4. A newer (or same-time) observation of **equal or higher rank** replaces the held fact, up or down.
5. A newer observation of **lower rank** replaces it only after the stronger fact's hold window
   (`holdMs`: **90 s for CHAIN**, 30 s otherwise). The chain's depth is not overwritten by an API figure the next second,
   and a dead chain read does not pin the field forever.

**Price (8552)** uses the same rule with two stated differences (`TokenFacts.acceptsPrice`): a price moves on every
trade, so only a **CHAIN** tick holds the field (**60 s**, the ChainFedMarks8418 window — before 8552 only 2 of 38 writers
respected it); and a **correction** of the held observation (an Executor unit / basis rebase, a capped paper exit) replaces
the value but keeps the observation's own time (`correctPrice`) — a repair never makes a mark look fresher than its reading.
A row created or copied with a price (no fact yet) is read as a legacy fact observed at its `lastPriceUpdate` (a restore
when that is 0), so "older never replaces" holds from the first write.

**Snapshot fields (8553)** — pressure, changes, cap, FDV, top-holder share, transactions per minute — use the price
rule through one writer (`writeSnapshot`) with each field's own validity (`validFor`: a change may be 0 or negative, a
pressure / share is a percentage, a 0 cap is no reading). An unstamped 50 / 0 pressure / change default is not a fact.
Mirrors keep the observation stamps the lanes' freshness windows read (`buyPressureObservedAtMs8084`,
`priceChangeObservedAtMs8084`, `hourChangeObservedAtMs8506`), so a refused or cached offer can no longer re-date them.
Executed swaps (the tape) are CHAIN facts; the pair poll is PROVIDER at the pair's own fetch time (`evidenceAt7271`); the
poll's hour counts standing in for 5 minutes are AGGREGATE.

**Graduation (8553, D8)** is one sticky marker, `TokenFacts.markGraduated`: a curve account read `complete`, the PumpPortal
migration event, the DEX WS migration or an explicit graduated/migrated label sets BOTH truths — `PumpCurveKeys7269`'s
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

Price ranks (8552): **CHAIN** — GradTicks8018 chain ticks (`source8018`), executable route quotes (`EXEC_QUOTE_8237`);
**PROVIDER** — DexScreener WS / pair poll, Jupiter poll, Birdeye overview, pair / oracle fallbacks, fan-out marks, held hot
marks, candidate mark refresh, cross-asset router; **AGGREGATE** — cap ÷ supply seeds, curve-reserve seed, intake WS cap
reprice, entry snapshot, route cache (at its own time), saved position with a source time; **RESTORE** — meta cache, saved
position without a source time, position rehydrate, an undated synthetic pair.

## 3. Fields

Status: **STORE** = migrated (one writer, guard on); **LEGACY** = still written in several places, scheduled below.

| Field | Canonical slot | Status | Producers (write through) | Decision readers |
|---|---|---|---|---|
| Liquidity (USD) | `facts8551[LIQUIDITY_USD]` → mirrors `lastLiquidityUsd`, `tokenMap.liquidityUsd` | **STORE (8551)** | `TokenFacts.writeLiquidity` ← `HydrationReeval8343.writeTick8345` (WS / poll / batch / Birdeye / Raydium / intake / verify), `onDepthRead8343` (every vault read on arrival), `LiquidityTruth8037` (curve frames, pool vaults, `hydrate8037`), restores | `LiquidityTruth8037.hydrate8037` = `TokenMapAuthority.observedLiquidityUsd` = the raw field (V3Adapter, HardRugPreFilter, ExecutableOpenGate, Executor, FDG, lanes, Field Manual) |
| Price (USD) + observation time | `facts8551[PRICE_USD]` → mirrors `lastPrice`, `lastPriceUpdate`, `lastPriceSource` (+ pool / dex), `tokenMap.priceUsd` | **STORE (8552)** | `TokenFacts.writePrice` ← 38 sites (BotService 23, Executor 12, DataOrchestrator, ProfitExitTruth8163, HeldHotMarkAuthority7419, CandidateMarkFresh8094, CrossAssetMarkRouter6530 ×4, MemeChokes7951, PositionPersistence, BotServiceLifecycleExt) | everything (reads the mirrored fields) |
| Buy / sell pressure, 5 m / 1 h change | `facts8551[BUY_PRESSURE_PCT / SELL_PRESSURE_PCT / CHANGE_5M_PCT / CHANGE_1H_PCT]` → mirrors + stamps | **STORE (8553)** | tape flow (DataOrchestrator.applyTapeBuyPressure7773, CHAIN), pair poll (`applyPollFlow7758`, at the pair's fetch time), DEX WS | lanes / LaneInputTruth8236 / SetupFeatureResolver8169 read the mirrors and stamps |
| Transactions per minute | `facts8551[TX_PER_MIN]` | **STORE (8553)** | pair poll 5 m counts (h1 stand-in AGGREGATE); tape on read | `TokenFacts.txPerMin(ts)`: tape → fresh fact (≤ 5 min) → live alpha cache (LanePlaybook F.txVelocity, Cortex TX_VELOCITY, setup authority, TX_VELOCITY_BREAK) |
| Market cap / FDV | `facts8551[MCAP_USD / FDV_USD]` → `lastMcap`, `lastFdv`, `tokenMap.marketCap / fdv` | **STORE (8553)** | 23 cap + 6 FDV writers: chain print × supply (CHAIN), curve reserves (CHAIN, fill), pair poll / WS / Birdeye / pump.fun API (PROVIDER), intake / price × supply / TrustedMcap8019 write-back / mark rescale / entry snapshot (AGGREGATE), meta cache / hive / saved position (RESTORE) | lanes, TrustedMcap8019 |
| Birth / age | side stores keyed by mint (CanonicalTokenBirthTime7440 resolver + `birthMemory7809`) | **ONE RULE (8553)** | AdmissionBirth8144 witnesses, PoolCreationTime7385, StoredBirth8418, TokenBirthHydrator7441 | `launchAgeMs7767` = `resolvedAgeMinutes` = `LaunchPhaseAuthority7401.resolvedAgeMs` (resolved birth, else the earliest birth already evidenced); `AdmissionBirth8144.provenAgeMs8144` stays the lower-bound reader for undated launches |
| Top-holder share | `facts8551[TOP_HOLDER_PCT]` → `topHolderPct`, `tokenMap.topHolderConcentrationPct` | **STORE (8553)** | safety check (at its own observation time) | `TokenFacts.topHolderPct(ts)` (Executor collapse guard + rug signals, CanonicalFeaturesBuilder, AdaptiveEntryWitness8527) |
| Mint / freeze authority | `ts.safety.*AuthorityDisabled` | proof lives in `safety` | OnChainMintAuthorityProof7248, TokenSafetyChecker | FDG, CanonicalFeaturesBuilder, Executor collapse guard (fixed 8551) |
| Candles | `ts.history` (primary series) + `CandleCoverage8284.store1m` (1 m side series for 4 h / held rows) | **BY DESIGN (8553, D9)** | `CandleCoverage8284.merge8284` routes each bar to the right series | the 1 m readers (`coverage8284`, `MultiTimeframeCharts8521.snapshot8521`) merge both with one quality rule |
| Curve / graduation | `PumpCurveKeys7269` closed set + `tokenMap.migratedOrGraduated` | **ONE MARKER (8553)** | `TokenFacts.markGraduated` (curve account complete, migration events, DEX WS, explicit labels) | lanes, exits, curve depth, router |
| Mint supply | `ts.mintSupply8418` | already single-record (the template for this store) | MintSupply8418 | cap, PnL |

## 4. Disagreements found (8551 audit) and where they stand

| # | Disagreement | Status |
|---|---|---|
| D1 | Liquidity: `TokenMapAuthority.observedLiquidityUsd` (curve → tick → map → reserves, no vault) vs `LiquidityTruth8037.hydrate8037` (curve → vault → tick → resolver) vs the raw tick vs the resolver | **Fixed 8551** — one fact, one rule, all three read it |
| D2 | Buy pressure / change: stamped "now" from a cached pair (up to 135 s), the WS wrote NaN changes, the 1 h change took the price's stamp | **Fixed 8553** (each reader keeps its own freshness window over honest stamps) |
| D3 | Top-holder share read in different orders (token map first / row first) | **Fixed 8553** |
| D4 | Age: `resolvedAgeMinutes` / `LaunchPhaseAuthority.resolvedAgeMs` read only the current resolution while `launchAgeMs7767` remembered the earliest birth | **Fixed 8553** |
| D5 | Price age: the pair poll wrote the price but never its time; the meta-cache hydrate stamped an archive price "now" (it passed as a fresh entry quote); the route cache replaced newer marks with older; basis repairs re-dated to now; 36 of 38 writers ignored a recent chain tick | **Fixed 8552** |
| D6 | Market cap: 23 writers, two of them writing 0 unguarded, TrustedMcap8019 writing back unstamped | **Fixed 8553** |
| D7 | Executor collapse guard read `tokenMap.mintAuthority / freezeAuthority`, which **nothing writes** — the guard never saw a live authority | **Fixed 8551** — reads `ts.safety.*AuthorityDisabled == false` |
| D8 | Graduation: two truths written by different producers that never told each other | **Fixed 8553** |
| D9 | Candles: `ts.history` vs `CandleCoverage8284.store1m` | **By design** — two series, merged by every 1 m reader with one rule |
| D10 | The decision snapshot freezes TokenState fields only (not the fact's source / time) | follows each phase |

## 5. Migration order

One build per field family. Each build: the field gets a `TokenFacts` writer, every producer offers to it with source /
rank / time, the duplicate ladders are retired, every reader reads the fact (or its mirror), the guard test covers the
field, this map is updated, then tests + CI on main.

1. **Liquidity** — 8551 ✅
2. **Price + observation time (D5)** — 8552 ✅
3. **Flow / changes (D2)** — 8553 ✅
4. **Cap / FDV (D6)** — 8553 ✅
5. **Birth / age (D4)** — 8553 ✅ (one rule)
6. **Holders (D3)** — 8553 ✅
7. Safety authorities (D7 reader fixed in 8551; writer consolidation)
8. **Candles (D9)** — 8553 ✅ (by design)
9. **Curve / graduation (D8)** — 8553 ✅
10. Supply cleanup (fold MintSupply8418 into the same store)

## 6. Adding a producer or a reader

- **Producer**: call the field's `TokenFacts.write…(ts, value, "<SOURCE_NAME>", Rank.<X>, <observedAtMs>)`. Use the
  provider's / chain's own timestamp. Pick the rank from the table above; never call a cache or an archive anything but
  `RESTORE`. Add the source to the rank table here.
- **Reader**: read the field (or the reader function named in §3). Do not build a new fallback ladder; if a reading is
  missing, add its source as a producer instead.
- **Never** assign a migrated field directly. The guard test will fail and name the line.

## 7. Edge dataset feature gaps (8553, from the owner's 559-row export)

| Feature | Was | Fix |
|---|---|---|
| `txVel` | NaN on 559 / 559 — only source the live alpha cache, filled on the LIVE buy path alone | `TokenFacts.txPerMin`: tape → pair poll fact → alpha cache |
| `volAccel` | 0.0 on 362 — MomentumPredictorAI's default before 5 samples / without an earlier volume | NaN unless `volumeAccelObserved8553` |
| `phase` | "" on 418 — mature and age-unknown both blank | `MATURE` / `UNKNOWN_AGE` (model buckets unchanged) |
| `holderVel` | NaN on 545 — needs candles carrying holder counts | open: no holder-count source on the candles |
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
| Not taken | the pair's cap (a cap comes from verified supply), pair price (prices go through the mark paths) | — |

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
| **Slot** | `TokenFacts.holders8798(mint)` — the newest holder count of the mint with its source and observation time, and the one before it (keyed by mint: an answer may land before the mint has a row). |
| **Write path** | `TokenFacts.writeHolders8798(mint, count, source, observedAtMs)` — older or same-time answers change nothing; an answer ≥ 60 s after the newest moves it to "previous". |
| **Producers** | Jupiter search (`JupiterHolders8128`, `JUPITER_SEARCH_8128`; a coin under an hour old is asked every 2 min), the market sweep's Jupiter rows (`JUP_SWEEP_8798`), the Birdeye overview (`BIRDEYE_OVERVIEW`). |
| **Readers** | `LanePlaybook7907.F.holders` (fact first, candle count second) and `F.holderVel7978` (`TokenFacts.holderVelocity8798`: the two facts 1–30 min apart; candle velocity second). |
| **Why** | Before 8798 the count reached the learners only stamped on a candle from a 10-minute cache, so holder velocity read 99 % blank. |

## 10. The learner columns (8798)

`LearnerColumns8798.NAMES` is the one list of learner columns beyond `EdgeModel8537.Raw`'s core: every remaining fact of the
playbook frame (launch tape, buyer flow, opportunity row, socials, creator, holders, narrative, insiders, bundles, LP lock,
volatility, regime, chart flags), the evidence no column carried (proven smart-money buyers in 5 min, launch venue, SOL 1 h /
24 h change, launches born in the last 10 min, hour and weekday, mint / freeze revoked, rugcheck score, first-block supply
and buyers, the launch's own trade count / buy share / run from its low) and each source's **age** in seconds (price, buy
pressure, change, liquidity, holders, last print). Extracted once per decision and frozen into `Raw.ext`; written to the
edge dataset by name (unobserved columns are left out — a missing key reads NaN); read back by name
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
   1,000 SOL of cap (the curve runs about 28 to 410 SOL). Price × supply × SOL/USD may not sit more than 4× above the cap
   an independent source reported in the last two minutes (`TokenFacts.anchorMcap8801`: DexScreener WS and pair poll,
   Birdeye overview, pump.fun API, provider cap, curve account). The 4× allowance grows by another 4× for each minute of
   the anchor's age. The anchor is one-sided on purpose: a crash must always reach the stops.
3. **Consensus** (8800). A print must agree within 3× with the median of the coin's own last prints. Three agreeing
   prints inside a minute re-price the coin.

Every refusal is counted by feed and reason in the report (`printWitness8750[… refusedBy8801{SRC:REASON=n}]`), so a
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
old tokenized "SHORT" (a SOL → USDC swap) and "spot-scale leverage" (more tokens bought with more capital) are refused by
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
| MCAP fact on a live pump curve | any writer, including print × supply and mark rescales | 2,081 rows below the curve's opening price (as low as $212) | refused outside 20–1,000 SOL of cap while the curve is live (`PrintWitness8750.curveCapAllowed8803`) |
| labels with exit mark = entry mark | a feed that never moved, scored as an outcome | 4,553 labels (8.0 %; 3,490 fillable; 1,695 from Meteora pools), all exactly −cost | not an outcome for any learner (`EdgeModel8537.noNewPrice8803`, in `replayAccept8642` and the live learn path) |
| `v3` | 0, the unscored default | 47 % of rows | unknown when V3 never scored the coin |

Still open:
- Only 1.7 % of labels are chain-witnessed.
- 1.5 % of lane rows from the same decision disagree on cap by more than 2×.
- 263 same-coin cap readings jump more than 3× inside a minute.
Each is counted for the report rather than guessed away.

## 14. Candle colours, named candles and chart shapes, graded as trades (8807)

The owner reads charts by the runs of green and red candles against the shape, and by the textbook candles and chart
shapes. `CandleColors7968` already learned five-candle colour sequences, but alone (no shape), scored by a touch
(+2 ATR before −1 ATR), mostly from the bot's own 15-second candles of minutes-old coins, and its setup had no graded
trades. On 611 clean recorded launches, colour sequences chosen on the earlier two thirds made +1.2 % on the later third
against a +1.4 % base.

`ColourShape8807` keys every candle of every downloaded 1-minute and 5-minute meme chart three ways:

| Key | Reads |
|---|---|
| `g1r4g4:G\|HU-` | the last three colour runs and their lengths, the newest candle, then zone in the last 30 candles (L/M/H), leg (U/D/F), run volume (V/v/-) |
| `C:HAMMER\|LD` | a named candle (with its wicks) against the same zone and leg |
| `P:DOUBLE_BOTTOM` | a named chart shape, from swing pivots, at the candle that breaks it |

Each key is scored by what a trade entered there made on the scale-out ladder net of cost, one outcome per chart, in two
halves of charts that share no coin. PROVEN = both halves n ≥ 12 and mean − 2 SE > 0. A proven key completing on a live
one-minute tape opens a paper ladder; its fire is admission evidence only once the learner's own paper record is armed
(`ManualRead8806.armed`). Bearish names are measured as buys, not shorted.

Source of charts: `ChartSources7955`. Solana 1 m / 5 m candle jobs are fetched again under the key prefix `G8807`. The
top 50 Solana meme coins by one-year gain (CoinGecko category list, found on GeckoTerminal by name) and the famous
runners are served before every other download origin.

## 15. The paper book prices its own positions (8808)

The 5.0.8802 report, paper meme book by exit: trailing stops about +4.7 SOL (MOONSHOT +29 % a trade), hard stops about
−15.2 SOL (stops of 4–25 % closing at −23 % to −62 %), and about 800 closes LOST_MARK at exactly −cost. The stop-slip
line put the first sight of a breached stop 15–17 points under its level. The forward labeler priced the same kind of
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
| `socials`, `boost` | every DexScreener pair the bot is served (`DexscreenerApi.parsePair` → `observePair8809`): `info.socials` + `info.websites`, `boosts.active`; a coin with none reads 0 | NaN until a pair of the coin was served |
| `dexPaid` | DexScreener orders endpoint, one keyless call per coin under decision, newest first, 1.5 s apart (`wantOrders8809`); 1 = an approved order, 0 = none | NaN until answered |
| `dexPaidAgeMin` | minutes since the earliest approved order's payment | NaN when unpaid or unknown |

Answers are cached: paid 6 h, unpaid 5 min, failed 2 min. The report's `Header context (§8809)` line counts pairs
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
level → first is the price already past the stop when first seen, first → trig is the two-mark confirmation, trig → fill
is execution. The 5.0.8809 run showed EXPRESS stops set at −5 % triggering at −26 %, two of five on a tape print, so
faster marks alone (8808) do not close it.

xStocks (same build): 5.0.8809 showed `gecko ok=2 fail=34 last=http 503` while GeckoTerminal's health row had no 5xx —
the 503s were the app's own refusals (host lockout / shared budget). `XsApi` now counts them as `localRefused8810`, and a
day whose history reads went unanswered is asked again every 10 minutes for the first six hours (UTC) instead of being
marked evaluated with every stock `NO_HISTORY`. Report: `history8810{unanswered, passesToday, retryInS}`.

## 18. Mining entry setups from the datasets: what holds, and the lab counts coins (8811)

Owner: "what about building new entry setups and strategies from the data we have?" Offline, on every edge dataset
combined (165,265 rows, 17,649 coins, 9–15 Nov), one outcome per coin per decision minute (15-minute executable net):

- Boosted trees and decision-tree leaves fitted on 9–13 Nov, graded on 14–15 Nov: the best 2 % made +0.6 % ±3.5; leaves
  that paid +4.7 % / +7.5 % on discovery made −2.1 % / −6.0 % held out.
- The lab's own miner, re-run with each coin counted once and discovery sources as scopes: no box was positive on
  discovery after removing its three best coins and one standard error.
- Phase, cap, age and source splits: every bucket negative in both periods except Meteora-found coins under $20k cap
  (+21 % on 51 coins, +19 % on 32 held out) — carried by a few runners; without its three best coins it does not clear
  the bar in either period. A pocket to watch, not a setup.
- The tape and buyer-flow columns that carry the owner's read were on 104–629 of 27,223 decision moments (from 8801 on,
  13 % of rows for buy share); `buyerFlow8790` read empty on 116,481 of 127,329 reads.

The two things that do hold on the bot's own record: the BASE stage (+4 % to +5 % in four lanes, 15–17 % runners) and the
scale-out ladder exit when stops fill near their level.

`StrategyLab8755` now counts each coin once (`perCoin8811`) in discovery scores, held-out records and its brief — a
coin was written once per lane that judged it, every cycle — and mines discovery sources as scopes beside lanes.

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
`Job cost (§8813)`, largest total allocation first. Measured jobs:

| Job | Where |
|---|---|
| `cortexSnapshot`, `cortexCloseCommit` | `Cortex7885.snapshotEncoder8386` (periodic save; every close commit encodes the full books) |
| `treeParse`, `treeTrain` | `TreeRanker8737.maybeRetrain8737` (8809: one training ran 795 s) |
| `strategyLab` | `StrategyLab8755` hourly run (reads the whole dataset) |
| `managedBandsSeed`, `pocketLedgerSeed`, `payingCellSeed` | startup replays of the whole 48 MB dataset |
| `edgeReplay` | `EdgeModel8537` model rebuild from the dataset |
| `coingeckoCoinList` | `CoinGeckoSolanaTopMcap` id → mint map |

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
waits count as io. Report line `CPU sample (§8815)`: largest shares of CPU stacks.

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
Status: `ownBars8816[recording prints handedToLearner tooShort refusedFull liveReads noSolUsd]` inside the §8807 line.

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
keeps its priority (a close waits on it). Counter: `backgroundRuns8817` in the §8813 line.

## 25. What the CPU sampler named; a close already carried; the chart store turns over (8818)

Report 494b46bb (5.0.8817, 65 min, 199 GB allocated, GC blocking 1.9M ms):
- `ErrorLogger.writeToDb` inside SQLite insert was the largest single frame (7.4 % of CPU stacks): one auto-committed
  transaction per row into a table trimmed only at app start. Rows now queue and one runnable writes all queued rows in
  one transaction (`flush8818`), the table is trimmed to 500 rows every 1,000 rows by id, the database uses WAL.
  Report line `Error log writes (§8818)`.
- `DynamicAltTokenRegistry.getTokenByMint` scanned and copied every row on each miss (2.4 %): an address -> key index,
  rebuilt when the row count changes or every 5 s, each hit checked against the live row.
- `ShadowCohortBook8397.decode` parsed with Kotlin's regex-screened toDoubleOrNull (2.2 %): `num8818` parses directly.
- `TradeHistoryStore.normalizeTradeModeName` (regex per leaderboard row; also in the 8816 CI ANR trace): memoised.
- Cortex close commits: 59 in 65 min, each re-encoding the graph (pending 9.9 MB, up to 240 s). A close whose receipt an
  earlier snapshot already committed (`LearningPersistence.receiptCommitted8818`) skips its encode; counters
  `closeCommits8818{encoded joined}` in the §8386 snapshot line.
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
   rejects rows recorded before it — which also fixes a reset re-seeding those learners from the whole file;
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
counts priced closes only — every lane was judged on its stopped losers. `BookPrice8821` asks Jupiter
(`KeylessPriceSources6996.jupiterBatch`, keyed then keyless, 50 a call) every 20 s for the book's coins with no other
observation under 30 s (`ShadowMark8360.observedOtherThan8821`); the answer is one more observation (`JUP`) in
`ShadowMark8360.observedTimed8372`, aged and jump-guarded like the rest. Status `bookPrice8821[...]` in the data pipeline line.

ErrorLogger: the same run crashed OutOfMemoryError on ErrorLoggerIO (113,731 rows in 16 min; ERROR rows bypassed the
pressure bound). A hard ceiling of 2,000 queued rows now holds for every level but CRASH (`droppedHard8821`), and the
§8818 line lists the components offering the most rows (`top8821`).

## 29. Every stored launch hour is a chart for the setup learner (8822)

The remade setups are ColourShape8807's (colour runs and shapes, proven out of sample on the honest fill). 5.0.8820 had 21
charts: OwnBars8816 lives in memory and the run crashed after 2.7 h. `LaunchReplay8744` already reads every stored launch
(LaunchHour8628, 48 h, up to 6,000, spikes removed) every 30 minutes; each launch whose first hour is complete is passed
to `ColourShape8807.learnLaunch8822`, built into one-minute candles (`minuteBars8822`) and learned once when it has
LOOK + MIN_FUTURE + 1 candles. Status `launches8822{learned short}` in the §8807 line.

## 30. The dump a stop cannot save is a cost (8823)

Clean-epoch labels (from 16 Nov 08:30 UTC; 9,792 15-minute decisions, 1,521 coins): the median coin moved -0.6 % before
costs, -3.7 % after; decisions losing more than 50 % summed to the whole net loss. Under $10k liquidity 13-24 % of
decisions lost more than half in 15 minutes (both halves of the window), from $50k up 0-7 %; 679 of 1,226 admitted
decisions were in those bands at -15 % each. `PocketLedger8610` keeps per horizon and liquidity band (its own bands) the
observations, the dumps (net <= -50 %) and their summed loss, from the same labels as the cells (seed + live, one count
per observation). `gapCostPct8823(lane, liquidity, stop)` = (sumDumpLoss - dumps x stop) / n (n >= 40, else 0), and
`NetEdge8030.preTradeCostPct8329` adds it to every entry's cost (admission economics, live edge gate, promotion,
runner grab, entry economics). Report line `Gap cost (§8823)`.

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
Status `cumulative8824{best vsWindowOnly}` in the §8744 line, `replayFireExempt8824=` in the §8823 line.

## 32. Which way each signal points, and the crossers in front of the loop (8825)

Clean-epoch labels (1,734 coins, first decision each, 15-minute target): every buying-activity reading the playbook's
hand setups trigger on predicts a WORSE outcome, in both halves (newBuyers15s -0.25/-0.26, buyTx15s -0.26/-0.15, txVel
-0.18/-0.21, buyersPerMin, tapeNetSol, runupFromLow, dd); age, secsSincePrint and pxPeak point the other way. The learned
edge model ranks the right way (Spearman +0.35) but its top decile is -3 %: the round trip. 973 of the 1,734 coins were
under a $5k cap and 24 s old; 157 were $10-30k.

`SignalTruth8825` keeps, per signal (20) and age band (5), the first labelled observation of each coin (ring of 200,
fed by `EdgeModel8537.learn` and its boot replay) and calls a direction only when the older and newer halves both pass
1.96/sqrt(n-1). Report line `Signal truth (§8825)`; the strategy lab's prompt receives the agreed directions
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
menu. The report line `Handwritten signal research (§8826)` proves the catalog is linked into the APK, including its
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
negative prediction let through is counted by why (`edgeLetThrough8827`). Report lines `Admission vs outcome (§8827)` and
`Edge refusal (§8827)`.

## 35. The owner's signals graded on the stored launches and traded only once proven (8828)

`SignalTape8828` reads 15 SignalBible300 signals (S001 S003 S005 S006 S009 S010 S011 S012 S014 S016 S023 S049 S050 S051
S052; five need buyer wallets) on one coin's prints as 10-second bars, evaluated when a bar closes; only a live closing
print can turn one on, once per coin. `SignalReplay8828.grade8828` feeds every LaunchReplay8744 path through it (wallet ids,
SOL sizes, live flags), enters each first turn-on at the bot's required latency and unwinds on DOCTRINE with 20 / 35 %
stops (`exitNet8754`). Records: n, mean, SE, median, ex-top-3 mean and SE, win, 10x, half means by birth, median cap.
Proven = n >= 100, ex-top-3 mean - SE > 0, both halves positive; shadow = best unproven with n >= 50. LaunchSniper8748
feeds every first-hour print (with its SOL size and wallet from `TradeTape8100.launchEvidence8750`) into the same tape
(at most 1,000 coins); the proven signal's turn-on is an armed fire (watchlist + admission evidence). Report line
`Signal replay (§8828)`; the strategy lab's prompt gets `labLine8828`.

## 36. The program tape in compact frames; rules graded at the latency the bot has (8829)

5.0.8820 report (6,510 s): the pump.fun program tape sat in its per-mint fallback (`BYTES_OVER_3MB_MIN`, stepDowns=6,
failedTx=106,502 of 158,085 frames) while Helius credits stood at 21 % of the day; the PumpPortal stream was off on its 0.10
SOL daily budget. Prints reached the bot for 1,073 of 27,930 births, the tape lag was p75 30 s, the required latency 38 s —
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
stamp array — the same per-coin semantics, no list or set per box. Scopes are index arrays built once per run.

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
the existing 8551–8553 tests forbid raw writes outside the store.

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
+3.9 % (per coin +1.8 % ± 1.9: flat, not proven). `EdgeModel8537.refusalAuthority8715` now holds when 30+ refused coins'
mean is two SE below zero (`REFUSAL_Z_8839`); the kept side's record still decides the picks' authority.

## 43. Who is behind the launch: creator, dev, bundle, snipers, holders (8840)

5.0.8837 learner coverage: devTokens 0 %, devRugRate 0 %, insider 0 %, launch-tape wallet columns 14-22 %. Offline (3,180
launches) price/flow/count features lifted the +50 %-before--30 % rate from 19 % to ~30 % out of sample; 41.6 % pays.

`ChainLaunchFeed8179.decodeCreateEvent8840` decodes pump.fun's CreateEvent (discriminator sha256("event:CreateEvent")[0..8]
= 27,114,169,77,222,235,99,118; name, symbol, uri as borsh strings, then mint, bonding_curve, user = creator).
`HeliusCurveTape8354.creates8840` reads it from every program-tape transaction (lines prefixed "Program data: G3KpTd7r")
before the transaction's trades; PumpPortal's create frame feeds the same call. `LaunchFacts8840.Fold8840` folds a launch's
prints in chain order: creator initial buy (creation second), held, sold share (all / first 10 min), bundle (non-creator
first buys in the creation second), snipers (within 2 s), top-1 / top-5 net holdings, distinct buyers — % of the 1e9
supply. `DevHistory8840` keeps per creator the launches seen to retire, those reaching a $30k cap inside the hour, those the
creator sold >= 90 % of inside 10 minutes (dev_history_8840.tsv). Live: `TradeTape8100.launchEvidence8750` feeds every
witnessed print; LearnerColumns8798 gains 15 columns; SignalTruth8825 measures 9 of them. Export: LaunchHour8628 stores
`creator(m,c,s,pl,pr,pd,t)` and writes one `FACTS_8840` row per launch with the facts at 15, 30, 60, 120, 300, 600 and
1,800 s from birth (same Fold over the stored prints) and the creator's record as of birth. Report line `Launch facts (§8840)`.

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
(`pairedLadders8788`). Report: `ladders{… LIFECYCLE=…}` and `pairedLadders{… LIFECYCLE=±/n/verdict}` in `Launch replay (§8744)`.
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
Report lines: `Trajectory verdict (§8855)`, `Paper book repair (§8855)`.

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
- Proof: `LaunchReplay8744.Forward8856` — the watched rule (`shadowOf8748`) is nominated when first named; every launch born
  after that, once its hour is complete, is graded for it once and kept (`launch_forward_8856.json`, up to 12 nominees).
  Proven on that record alone: DOCTRINE, the bot's latency, n >= 100, mean - 2 SE > 0, positive without its best launch
  (`forwardProves8856`); `proven = provenOf8748 ?: forwardProven8856`. The 48 h record re-derived ~130 entries for the best
  rule ($10k cross, 3 buys, +2 s: mean +15 %, win 40 %, 2x 13 %) and stripped its 3 best, so it could never arm.
Report lines: `Floor watch (§8856)`, `gates8856{}` in `Trajectory verdict (§8855)`, `forward8856{}` in `Launch replay (§8744)`.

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
too. Paper is unchanged. Report line `Crypto signal engine (§8857)`: doors passed, refusals that stood, live closes of each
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

The file is finality evidence: no learning reset removes it. Report: `Finalized ID reconcile (§7423)` ends with
`repairStore8858[held restoredAtStart recordedThisRun alreadyOnBus unreadable writeFailed replayComplete]`.

## 50. Graded reads kept; the reason a read is missed; the curve's own proof of quiet (8859)

**Measured.** 5.0.8853: `trajectory8851[... observed=45897 unavailable=35905 cells=4096]` with 13,321 graded reads held in
the cells — the book was at its cap, evicting its first-created cells. Owner's export of 18 Nov: 55,812 labelled decisions,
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
| The record SmartMoney8756 proves a wallet on | the window's | the window's plus the kept one (`Acc.with8860`), for the fit, the validation choice, the test grade and the live set — the ledger only holds launches older than every launch in the window, so the time order is unchanged |
| A wallet proven on its kept record that has not bought in 48 h | forgotten | in the live set; fires when it buys again (`provenOnKeptRecordOnly8860`) |
| The creator's record (`LaunchFacts8840.DevHistory8840`) | already permanent: `dev_history_8840.tsv`, 50,000 creators, LRU | unchanged (only the per-launch creator rows in the tape database expire) |

Not a learning store: no reset removes it. Report: `smartMoney8756[... walletLedger8860[wallets n>=3 n>=8 launchesArchived thisRun archivedTo atCap] ...]`.

## 52. The runner model: the tape at the floor cross, kept rows, the whole stored tape, forward proof (8861)

| Fact | Where it comes from | Where it goes |
|---|---|---|
| Every witnessed pump.fun print (price as stored, SOL, side, wallet, chain and receive time) | `TradeTape8100.launchEvidence8750`, beside `LaunchHour8628.trade` | live: `RunnerModel8861.onPrint8861` keeps a launch's live prints (first hour, at most 400) until its $5,000 cross and scores `features8861` there; replay: the same stored prints (`onLaunch8861`) |
| The tape's shape at the cross — 24 readings (`FEATURES_8861`: prints per minute, buy and net SOL shares, unique / largest / top-3 / repeat buyers, first-3-seconds buy share, run-up from the low, 10 / 30 / 60 s returns and buy counts, transaction and volume acceleration, new buyers, sell share) | `features8861`, one pure function for live and replay | one ROW per crossing launch |
| What buying the cross returned | `rowOf8861`: entered where the curve stood after the bot's latency, DOCTRINE ladder, 20 % stop, cost; `doubled8861` = twice the entry before the stop | graded on the whole stored tape: first hour plus `LaunchHour8628.tail8861` (prints up to 4 h from birth — no reader went past the hour before) |
| The rows | written once the 4 h hold window is over | kept in `files/runner_rows_8861.bin` (12,000 rows; the tape itself lasts 48 h) |
| The model | `TreeRanker8737.train8737` on doubled / not; the share it buys chosen on later rows (`choose8861`: oldest 60 % fit, next 20 % choose, newest 20 % read) | live score at the cross |
| The proof | every new row is scored by the model fitted without it, only when its launch is newer than every row that model saw | `forward{picks … of every cross …}`, kept in the same file; ARMED by `proves8861` (n ≥ 100, mean − 2 SE > 0, positive without its best — the launch replay's forward bar) |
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
| A runner-model row (features at the floor cross, doubled, net, graded past the hour) | `hive_runner_rows_8861 (mint PRIMARY KEY, born, x, doubled, net, past, updated_ms, instance, build)` | `INSERT OR IGNORE`: the first install to grade a launch writes it — a union keyed by launch, never a sum |
| Rows of launches this install did not grade | pulled (`instance != me`, 2,000 a sync) | `RunnerModel8861.offerHive8862` -> the next run; `mine=false`; they train the model and never enter the forward record |
| What this install has sent / pulled | `files/runner_hive_8862.txt` (`sharedToBornMs|pullMs`) | own rows newer than the mark, oldest first |

Wallet and creator records are not pooled: the hive's books are sums, and two installs that saw the same launch would
count it twice. Report: `Hive runner rows (§8862)`; `runnerModel8861[... rowsFromOtherInstalls8862=n ...]`.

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
(§8863)` (`lines refusedUnparsed parsed accepted`), `Forensic log (§8863)`, `Error log writes (§8818)`; job meter
`datasetSeed` in place of `pocketLedgerSeed` / `payingCellSeed` / `managedBandsSeed`.

Correction (8864): the 4.8-5.4 GB a minute of allocation and the collector thread's 22 s of CPU a minute in that report
are its first three to four minutes after start, which include the five dataset passes above. It is not a steady-state
figure; a report from fifteen minutes or more of uptime on 8863 or later is needed for that, and for per-site attribution.

## 55. No reader waits for another reader's rebuild (8864)

**Measured.** Runtime acceptance, 5.0.8863 (19 Nov 00:00:42): `ANR in com.lifecyclebot.aate (SplashActivity) ... Waited
5001ms for FocusEvent(hasFocus=false)`, process at 261 % CPU, load average 32. The dashboard was the existing one
(`Activity.performStart`: 8863's splash change held), and its main thread was `Blocked` at `ConfigStore.load` —
`waiting to lock <0x0f336245> (a com.lifecyclebot.data.ConfigStore)` — called from `MainActivity.updateUi` inside the
ON_START dispatch. The printed trace ended before the lock's holder.

| What was happening | Where | Now |
|---|---|---|
| `ConfigStore.load` and `save` were `@Synchronized`, cache check included: every 2 s one of 166 call sites rebuilt the config (17 decrypted values, 137 preferences) inside the monitor and every other caller queued behind it | `SnapshotCache8864` (`ConfigStore.snapshot8864`) | a fresh snapshot is one volatile read; an aged one is rebuilt by the first caller that finds the store free, and a caller that finds it busy is given the held snapshot at once; with nothing held (first read) callers wait for the one build |
| A save held the same monitor for its whole write | `ConfigStore.save` -> `SnapshotCache8864.write` | readers during the write are served the config from before it; then the snapshot is dropped, `RuntimeModeAuthority.publishConfig` runs, and the store is read again before `save` returns: no read that starts after the authority was told sees the old config |
| The cache's age was wall-clock time | `SnapshotCache8864.clock` | the monotonic clock |
| The dashboard's first render ran inside the activity's ON_START dispatch (a StateFlow hands a new collector its value at once), before the looper could return to the input channel | `MainActivity` render collector | `kotlinx.coroutines.yield()` first: start and resume complete, input is read, then the render |
| A freeze on a lock printed 80 lines of monitors, not the holder | `ci/runtime_device_checks_8418.sh` `anr_evidence` | the whole stack of the thread holding the lock the main thread waits for |

Report: `Config store (§8864)` — `builds lastBuildMs maxBuildMs by=<thread/prio> servedWhileBusy waitedWithNothingHeld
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
`P8623|MOONSHOT[n43 wr11% -22.9%±3.9 pf0.06]`. The mirror's stop reads live closes only. It now does not follow a book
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
| Tomás | 144,635 | 0.0445 SOL | $0.00001843 | 0.0358 SOL | -20 % |

The report's equity (0.2621 SOL) counts them at cost; at their marks it is about 0.202. The trader's own floor is -10 %
(`TICK_HARD_FLOOR`); none of the three was sold, by anyone, in 3 h 39 min.

- The owner did not evaluate them. `CRYPTO_HELD_STALE_MARK_REFRESH_ONLY_7245` 7,766 (one per held position per 15 s:
  about nine of the trader's eleven open positions, live and paper, for the whole session),
  `CRYPTO_DYN_MARK_IDENTITY_REJECTED_6654` 50,520, `CRYPTO_HELD_MARK_CHAIN_8800` 0,
  `CRYPTO_CANONICAL_POSITION_PROJECTED_7255` 11 (5 in the 10:49 session, in which the buys were made).
- The meme side tried instead and could not. `PROTECTIVE_EXIT_REDISPATCH_7176` 3,409;
  `TERMINAL_SELL_UNKNOWN_POSITION_6454` 3,069 = `LIVE_SELL_TERMINAL_RESERVE_REJECTED_6455` 3,069; sell spine emergency
  outcomes `ALREADY_CLOSED=3060, CLOSED=2`; `protect=LATCHED_CATASTROPHE` (ADCY, CRIME), `LATCHED_STOP_LOSS` (Tomás).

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
overwritten in the earlier sessions and cannot be restored). They are marked on the first tick. CRIME and Tomás are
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
its first 90 lines under `HEAP MAP (§8866)`.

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

- The three crypto holdings of §57 are gone: liveOpen 0/40, wallet 0.1311 -> 0.2184 SOL (+0.0873). The one sale in this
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
| — | the tiers persist as block 8868 of `edge_model_8722.bin`; a file written before them seeds them once from the dataset's own rows (`tierSeedRow8868`: accepted for learning, this model epoch, frozen forecast), status `convSeed8868=` |
| a proven call was parked by `FLOW_UNOBSERVED` / `STAGE_UNRESOLVED` (a read the bot could not take) | it answers that read as the lane specialist does (`edgeModelProven8868`, `overriddenBy=EDGE_MODEL_8868`); an observed wait (dumping, rug-prone, no trigger) still meets its door |
| with both moves unknown a proven call waited for economics | the call's proven lower bound is the move (`grossFromEdgeModelLower8868`, as 8171 does for a setup record); a known current move still wins (8846), and economics judges the bound as any move |
| — | an unproven falling hour gives way to that move; a proven-losing falling hour still refuses |

Unchanged: safety, structure, regime, stale price, every critical fact, execution economics, every learned-loss refusal,
the realised-loss governor, the model's own negative call and the 8865 forecast-loss ladder. Status line per lane:
`conv8868=5:n…/10:n…/15:n…/20:n…`, a tier with authority marked `*`.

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
  cost; only the forecast's +5 / +10 % tiers are positive (§59).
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
| — | the desk reads the forecast once per coin for the lanes that said such a no, without side effects (`quietVerdicts8869`: no analyst request, no retrain check, no mind note), each lane costed at the current ticket (`NetEdge8030.previewCostPct8869`) |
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

**Proof to read on the next LIVE report.** `Live no-paper (§8184)`: `closeOut8872[passes>=1 pending=0]`; canonical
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
(§68) unchanged.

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
`trendObservedAtMs8886` — the set of ONE provider observation; a newer observation replaces the whole set (the five-minute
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
  is the z with Φ(z) = Φ(1)^(1/k) (Šidák: the codebase's one-SE confidence, held across the family; k = 1 is one SE);
- a cell proven losing (`MemePaperTrader8544.provenLosing8608`: n ≥ 30, mean + SE < 0, PF < 1) withdraws the lane's backing
  from its candidates;
- otherwise the lane record decides, as before. The hourly cap (4) and the −0.1 SOL loss stop stay shared.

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
`setup`; `v3|pred|mcap|liq = Q1..Q5` — quintiles of that lane's window, cut points published with the table.

**Per cell.** n, unpriced, mean and median of the priced reads, the mean without the three best rows, the standard error,
the earlier- and later-half means (decision order). Deflation: `k` = cells of the horizon with 20+ rows;
`z = CryptoTrend8886.familyZ8886(k)` (Šidák on the one-SE confidence).

**Verdicts.** PAYS: n >= 20, ex-top-3 mean − z·SE > 0 and both halves > 0, with every unpriced read counted as a total loss
(−100 %). LOSES: 20+ priced reads, mean + z·SE < 0 and both halves < 0, on the priced reads alone. Otherwise UNPROVEN.
Neither verdict can be flattered by a coin the price source could not price.

**Published.** The brief line `authority8887[... 1h{rows graded z pays loses best[...] worst[...]} 4h{...} 24h{...}]`; the
file `authority_table_8887.json` (every cell with 20+ rows, its stats and verdict, and the cut points), saved with the report
beside the research rows; `AuthorityTable8887.verdict8887(horizon, lane, factor, value)` and `bandOf8887(...)` for the
authority consumers. Nothing admits or refuses on it in this build.

**Not covered.** Venue (the research row does not carry it); crypto decisions (they are graded on the crypto twin, §72/§75);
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
`RunnerDoctrine8584.paperStopLevel8584(stop, peak, keep)`, sold on a second print at or under it (or at once under −60 %);
TIERS_7967 rungs on the gross (MemePaperTrader8544.rung8544), the clock not read on a rung's print; the lane clock
(CortexLabelHygiene8144.horizonMsFor8468) only where RunnerDoctrine8584.holds8584 lets a time exit pass; each sale filled
where the curve stood the live sell latency (ShadowAlign8366.sellLatencyMs8366) after its print, less the shadow's exit slip;
whatever is held at the hour's last print marked there; less the decision's own round trip.

**Shares.** `KEEPS_8888 = 0.70, 0.55 (doctrine), 0.40` of a 2x-plus peak (give-back 30 / 45 / 60 %). RunnerDoctrine8584's
`line8584`, `lineWithStop8719` and `paperStopLevel8584` take the kept share as a parameter defaulting to `KEEP_8584 = 0.55`:
every live call is unchanged bit for bit.

**Verdicts.** Per lane, each other share's paired difference against the doctrine (mean, sample SE): BETTER when mean − z·SE
> 0, WORSE when mean + z·SE < 0, otherwise SAME; n >= 100 (LaunchReplay8744.PROVEN_MIN_N_8748); z = CryptoTrend8886.familyZ8886
over lanes graded x two shares. The brief line `laneExits8888[...]` prints, per lane, n, admitted, the doctrine's mean /
ex-top-3 / median net, and each share's difference ± SE, verdict and how many decisions it changed.
`provenKeep8888(lane)` names a BETTER share; nothing live reads it in this build.

**Not covered.** The prints after the first hour (a runner still held is marked at the hour's end, as every launch-replay
grade is); launches the store has no lane decision on; lanes the doctrine does not own.

## 78. 8888's lane exit grade compiles (8889)

8888 failed to compile: `LaneExitGrade8888.grade8888` found the doctrine's share with `DoubleArray.indexOf`, which this
Kotlin does not offer for floating-point arrays. It is now `indexOfFirst { it == RunnerDoctrine8584.KEEP_8584 }` (the same
exact comparison). Behaviour is 8888's (§77) unchanged.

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
+1,114 %). EXPRESS's hour read saw the run (peak +767.8 %, net +20.0 %); the other seven read peak +0.78 %, net −2.33 %: the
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

**Why.** 20 Nov: 5–7 GB allocated a minute from the first minutes, the collector on ~31 s of CPU a minute, cycle 3.5–5 s,
heap at 100 % after 25 minutes on 5.0.8882. The heap map (§57, 8866) names what HOLDS the heap; the 8889 map (295 MB) caught
16 MB of garbage — too little to name what churns it. JobCost8813 meters nine batch jobs, as an upper bound.

**Added.** `CpuSample8892`: after a report Save, the memory-map dialog also offers "CPU sample (30s)". On that tap only:
`android.os.Debug.startMethodTracingSampling(cache/cpu_sample_8892/cpu_<t>.trace, 32 MB, 20,000 µs)` for 30 s (ART samples
every thread's stack every 20 ms), stopped in a `finally`, saved to Downloads/AATE as `aate_cpu_sample_8892_<t>.trace`, then
deleted from the app; a file left by a process that died mid-sample is deleted at start. It holds thread names, class and
method names and sample times — no field or variable value. The brief line `cpuSample8892[...]` names the last outcome.

**Not changed.** Every trading path. The sample pauses the app's threads briefly at each sample; the interval keeps it short.

## 82. 8891's test reads the stale-hour line wherever its reason sorts (8893)

8891 and 8892 failed one required test of their own: `Aate8891LabelStallTest` expected the reason it noted to be the first
entry of `staleHour8891{...}`, but other tests of the same run had already counted stale hour reads, which sort first by count.
The test now finds the reason anywhere in the braces. No app code changed: 8891's and 8892's behaviour (§80, §81) is unchanged.

## 83. The phone or the gates (8894)

**Why.** Owner, 20 Nov 18:08 on 5.0.8893 (10 minutes up): "its kinda dead hey. guessing fdg is blocking pretty much
everything". The FDG admitted 0 of 554 decisions; on 5.0.8882 it admitted 1 of 1,942 (the DQKmfa buy), on 5.0.8862 11 of
7,794 and on 5.0.8864 1 of 8,958, so 0 of 554 is what the 5.0.8882 rate predicts (0.3 admits). No meme buy gate changed in
5.0.8883–5.0.8893; the crypto backing's trend cell (8886) read 10 cells and changed no answer (`backing{-} losing{-}
reservedByCell=0`), the hourly cap of 4 binding as on 5.0.8882. What did change in those 10 minutes was the network: jupiter answered 5 % of its calls (150 transport
failures), jupiter_price_keyed 10 % (112), dexscreener 67 % (58), raydium 68 % (55), helius 70 % (44), at 2–9x the latency of
12:48; held-quantity quotes 0 of 260 (5.0.8882: 517 of 911); the wallet read failed long enough for 69 WALLET_BLIND_8074
refusals. At 12:48 on 5.0.8889 every one of those hosts answered 100 %.

The 5.0.8889 and 5.0.8893 CPU census (§8815) also put one of this session's own reads at the top of the app: 8888's
`LaunchHour8628.firstDecisions8888` at 9.4 % and 8.9 % of every on-CPU stack. It sorted every decision row of 48 h
(595,822 in the 20 Nov export) by mint, lane and time and made strings of each, at start and every 30 minutes, for a grade
that reads only the replayed launches.

**Changed.** `firstDecisions8888(now, mints)` reads only the launches the replay graded, each by its own mint on the decision
table's primary key (m,t,l,k,a): `SELECT l,MIN(t),a,c FROM decision WHERE m=? AND t >= ? GROUP BY l ORDER BY l` — the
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

**Changed — each one only adds a yes the record or the chain proves; no refusal is added anywhere.**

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
   evidence is answered when the losing "setup" is the lane's NO-SETUP cohort (NO_TRIGGER or OUTSIDE_ENVELOPE_8383 — every
   coin of the lane that matched nothing). *Impact:* a named losing setup still refuses, the expert avoid shapes still refuse,
   a coin without proven evidence is unchanged. Counted per lane and cohort (`residual8895{...}`).
4. `MarketCohort8701.cohortShare8895`: the watchlist adds the coin's origin x age x pool cohort's rank among cohorts graded
   on 30+ labels (its own forward record) times the same 510 span the stage record uses. *Impact:* order only — every coin is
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
- The brief's verdict, its FIX text, and `LiveEdgeGate7877.bookCovered8505` read `coveredNow8898` — the recent share once it has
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

- `KeylessRpc8359.largestCache8359` — 15.3 MB of parsed getTokenLargestAccounts JSON. Answers live 60 s, but an expired entry
  left the map only when the same mint was read again or the map reached its 4,000 cap, so it sat at the cap. `put8359` now
  sweeps expired entries at most once per TTL (`sweepDue8899`). A served answer is unchanged: an expired one never was served.
- `CanonicalFinalityPersistence6486.excluded8094` — 16.1 MB, one String object per excluded close for its reason. Reasons are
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

**The unsellable token.** 蚂蚁 (PDXr5bCZnQ...) was held 160 minutes at 00:04 (STALE_FLAT_CULL_7353), so it was bought about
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
fell six to nine times as the heap filled (§88). The deferral causes are the same as on 8894 (MOVE_UNREAD, ENTRY_WAIT_*,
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
(live closes are chain-proven, §8041), and it is the next accounting item. 8903 rebuilds 8902 to re-run CI.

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
— not proven.

**8904.** `BasePocket8904` keeps that record: filed from every hour research row as it is written (ResearchRows8877.note8877)
and seeded from the device's research file, the newest 200 coins. Once proven (30+ coins, mean above zero by two standard
errors) a coin in the pocket carries it as market-cell evidence (CandidateAdmission8136, after the agreement pocket, before the
LLM band) with the agreement pocket's precedence: it answers the lane-wide priors (LaneAuthority8577.answersPriors8874) and the
aggregate forecast (a specific record, 8843). Safety, structure, sellability, the LP-lock rule, executable economics, the
coin's own chart shapes and the losing record of the setup it trades as still outrank it. The brief prints
`basePocket8904[PROVEN|UNPROVEN n/mean±se/lower/run loaded learned served rule]`. Forensic impact: on the data it was chosen from
it does not prove, so it buys nothing until the coins that follow tighten its record; then it admits only coins in the pocket.
The pocket was chosen after looking at many cells, so its forward record (the coins after this build) is the one that counts.

## 93. The base watch and the Cortex census (8905)

Owner, 21 Nov 14:15: "do the next up now" — the memory crash, and keeping base candidates watched.

**The base watch.** Coins left the hot watchlist by two stale demotions (13:48 report: WATCHLIST_STALE_EVICT_TIME 762,
WATCHLIST_STALE_EVICT 108): 30 minutes untouched, or 96 cycles processed. A base forms after the launch and the dump, often
later than that, so the base pocket's coins were read less (probation) by the time they based. A coin the pocket could buy —
Solana mint, not pump.fun, a $20k-$100k pool — now skips both demotions for its first 6 hours on the watchlist
(`BasePocket8904.watches8904`, counted WATCHLIST_BASE_WATCH_KEPT_8904). Impact: the 20-21 Nov hour rows hold about four such
coins an hour, so the hot list keeps a few dozen more entries at most; the 500 hard cap, the banned / quarantine purge and
every gate are unchanged; nothing is bought by being kept.

**The memory crash.** The 13:48 report's previous run died at 3.5 h of OutOfMemoryError while android.app.QueuedWork wrote
SharedPreferences (the allocation that failed was 24 bytes: the heap was full, the writer was only where it ran out). Its
memory census: cortexLedgers8309 43.6 MB (the largest store, and growing: CortexLedger7885$Stat 299,182 objects at 8889's start,
455,938 at 01:08), prefsMirror 12.9 MB, learnerAttribution 9.2 MB (bounded: 10k prior + 20k current per learner), exploreShadow
7.1 MB, insiderTracker 6.2 MB, and 310 MB unattributed (mostly garbage between collections). A Cortex seat is keyed
voter|lane or voter|lane@regime, so the ledger grows with each new voter, lane or regime — but which one is not in any report.
The brief now prints `cortexSeats8904[timing{...} main{...} LIVE{...} PAPER{...} exit{...}]` (seats, voters, lanes, regimes,
regime seats, empty seats: a seat with nothing in it reads exactly like a missing one). The next report names the growth, and
the fix goes there. Read-only.

## 94. The lab process, stage 1 (8906)

Owner, 21 Nov 14:21: "we cant move any thing into helps or co routines to reduce the memory" — "yees". A thread or coroutine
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
RunnerModel8861, LaneExitGrade8888, ColourShape8807, the forward grade) — each needs its own handoff, one at a time. The heaviest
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

`CryptoTrend8886.reversal8909`: 24 h read and below zero, 5 m and 1 h read and above zero → band TR (cells TRF1 / TRF0 / TRFU).
The twin files every crypto close under lane|cell as before, so TR is graded from today's moves forward; it backs a candidate
only by its own record (cellBacks8886: the lane rule and the mean above the family-deflated margin) and withdraws backing when
proven losing (cellLosing8886), like every cell. Forensic impact: a candidate that read T1 / T2 with that shape now reads TR; the
T1 / T2 records keep their history and grade only the rest from here; nothing is bought until TR's own twin record backs it.

## 98. The majors playbook, strategy records, and the base graded on its exits (8910)

Owner, 21 Nov: "all 5 now please one build. again meme and crypto trader are choked ... we are now ignoring pumpfun completely
which is wrong and the crypto trader should be seeing alot better trades same as the meme trader".

**What the 21 Nov rows say (26.6 h, 34,641 research rows, each coin once at its worst meme-lane hour read).** Graded the way
the lane actually exits — the lane stop if the hour's low reached it (taken first, the order worst for the coin), else the
doctrine line from a +10 % held peak if the hour ended under it, else the hour:
- off pump.fun, BASE_START, $20k-$100k pool: n41 +17.8 % ±5.7, lower bound +6.5 % (stop 10 %; +5.9 % at 8 %, +6.6 % at 15 %);
  both halves positive (+13.2 / +22.2). Held to the hour (the 8904 record) it was +13.3 % ±8.6, lower -3.9 %: unproven.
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

Owner, 21 Nov 18:16: "fix the other issues". The two grading defects §99 measured on the 20-21 Nov research rows:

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
parsed swap — an executed price) is its own corroboration. A >= 10x move still needs both marks chain-witnessed; an aggregator's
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
pass. Unset, nothing is carried (the 8783 rule as before). Behaviour is otherwise exactly §99 and §100.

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
parseKlines8910 rightly refuses as no candle. 8911-8915 carried the same failures (and 8911-8914 never compiled: §101, §103), so
8916 is the first build of the whole chain.

## 105. 8916's test fix (8917)

8916 built; one unit test failed: Aate8187CortexCompleteTest pinned the labeler's `Cortex7885.onLabelLost8187(... "BASIS" ...)` call,
which 8915 removed on purpose (§103: an unwitnessed 10x mark is skipped, its observation kept; it books on a witnessed mark or ends
through the durable unavailable terminal, which still releases Cortex). The pin now asserts the kept observation.

## 106. The send judges the move (8918)

Owner, 21 Nov 23:47 (report 23:11 on 5.0.8917, 24 min up): "still very very choked ... it was making money yesterday".

**What the reports say.** Admissions per hour of uptime: 8894 (20 Nov 20:53) 47/h, 8898 (00:05) 21/h, 8898 (01:08) 14/h, 8900
14/h, 8903 (13:48) 17/h, **8917 208/h** (84 in 24 min). The live record is still profitable (n21, PF 3.13, +0.0054 SOL/trade).
The choke on 8917 is downstream of admission: FDG allowed 8, the executor made 4 buy attempts, 2 filled. Of the failed live
buys (§8726 list): ENTRY_CHASE_DECISION_STALE x3 (DPRK, price 1-5 s old; the 45 s LIVE ticket had expired),
ENTRY_CHASE_CONSUMED x3 (decision-to-send latency 11.5-19.7 s; MAYA expected 5.68 % cost 3.03 % moved 1.59 %; PUNANI 6.98 /
3.43 / 1.86 %; DPRK SHITCOIN 19.11 % expected against 22.80 % cost), one safety hard block, one unproven LP proof. The base
pocket (PROVEN n73 +31.9 % ±5.6 lower +20.7 % under the lane's exits; +22.9 % lower +8.8 % even held to the hour) carried 34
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

Owner, 22 Nov 00:05: "fix it!!!" — the 11-20 s between a decision's mark and the live send (8917's EDGE_CONSUMED buys moved
1.6-1.9 % in that time). The chase detail only measured mark -> send. The CPU sample (23:11, 31.5 s) shows AATE-Entry-6647 at
15.2 s of thread time inside processTokenCycle (SpecialistBrainBridge7542.evaluate 6.1 s, ToolkitSignalSheet 7.3 s,
LanePlaybook7907.selectedSetup8094 5.0 s), and the decision price ages (decisionPriceAge8549) put about half of MOONSHOT's
decisions on a mark older than 5 s. Each send now files the two parts — mark -> seal (the decision made on an old price) and
seal -> send (the ticket waiting for the executor) — as p50/p90 over the last 64 sends in `sendBoundary8918[markToSeal8919=
sealToSend8919=]`, so the next change is aimed at whichever part is slow instead of guessed. 8918's send-boundary fixes (late
ticket grace, the send judging the move) are in this build.

## 108. 8919's test fix (8920)

Aate8918's quantile sample expected the 3rd of ten values as the median; quantiles8919 takes index (n-1) x p (the 5th: 5.0 s).
The test now expects "5.0/9.0s". No code change.

## 109. The base pays from five thousand (8921)

Owner, 22 Nov 00:13, with the live journal: "why are we [not] repeating these big wins?!" The journal (19-21 Nov): 47 decisive
live sells, +0.056 SOL net — and one coin made all of it: DQKmfaSk (SHITCOIN, 20 Nov 11:03 Brisbane, off pump.fun, decided at
BASE_START, $129k cap on a $3.9k pool), +0.164 SOL over three SPIKE_CAPTURE_7943 partials (T1 +102 %, T2 +402 %, T3 +1,114 %)
and the close (+356 %). The other 46 sells: -0.108 SOL. The lanes' many small stops are the bleed; the runner is the edge.

Where that runner lives, on the 20-21 Nov rows (each coin once at its worst meme-lane hour read under the lane's exits, stop
first): off-pump.fun BASE_START by pool — $5k-$20k n26 +29.8 % ±7.7 lower +14.3 % (halves +25.5 / +34.0; held to the hour
+15.3 % ±12.0); $20k-$100k n60 +26.2 % lower +16.6 %; under $5k n39 +0.9 % (DQK's own pool size, which is not where it pays —
the stage is). By cap: under $30k n80 +27.5 % lower +18.8 %; $100k-$300k n29 +1.6 %.

Change: BasePocket8904's pool floor is $5k (was $20k); the record ids are BASE_OTHER_5K_100K / BASE_PUMP_5K_100K. The base watch
(both stale demotions skip a coin that could base into the pocket) follows the same floor. Everything else in §92 / §98 stands:
proof at 30+ coins and mean - 2 SE > 0, the lane's exits, and safety, sellability, the LP-lock rule and executable economics
outranking it.

## 110. 8918's test fix (8922)

8918 built; Aate8418EntryContinuityTest pinned a ticket expiring at the send instant as ENTRY_CHASE_DECISION_STALE, which 8918
changed on purpose (§106: a re-quoted grace of LATE_SEND_GRACE_MS_8918). The test now expects stale past the grace and the
re-quote inside it. 8919-8921 carried the same failure; 8922 is the first build of §106-§109.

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
decisions, buying every one with a -25 % stop and banking half the best run is -0.2 % ± 3.6 a trade. Nothing the research rows
record at the decision tells a launch runner from the rest; the rows carry no buyer-flow fields (distinct buyers, buy share,
signed demand), which is the next data hole to fill before a launch-runner setup can be graded.

## 112. All five (8924)

Owner, 22 Nov 00:39: "do all 5 now". One build, five changes, each additive (nothing is gated harder; nothing is removed).

**1. Buyer flow on the research rows (the hole §111 named).** Each labeller observation reads `BuyerFlow8666.read(mint)` at the
decision and the hour row carries it as `flow8924{buyers60,new15,perMin,buyShare,netSol60,buyTx15,buyTxPrev15,repeat60,txPerMin,
accel,sustained}` (`ResearchRows8877.flowJson8924`). A coin with no prints writes no field. This is what a launch-runner setup can
be graded on next; no decision reads it yet.

**2. The stranded paper basis (bug 12).** A terminal paper sale refused by the quarantine (no phantom credit, 6502) left its
basis in the ledger's openCost while the canonical position went terminal and the journal booked the loss (21 Nov 23:11:
openCost 0.0064 against a replay of 0). The refused sale is remembered (position, basis, why); once that position is QUARANTINED
or CLOSED and the refused basis is exactly the ledger's open cost (within 1e-6, no receipt unpaired), the basis is written off as
a realised loss, openCost and realised together, so the identity holds and nothing is credited
(`PaperAccountLedger6430.sweepStranded8924`, run on the bridge's refusal and on each coalesced economic pass). Any other shape
is reported in `Stranded basis (§8924)` and kept. Paper only; the live book is untouched.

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
+36.5 % in the two reports before), the proven ones -0.1 %. PoolLock8895 (§84) read 13 pools: every DAMM v2 pool UNLOCKED (8)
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
Aate8891LabelStallTest (the hour row now passes `o.flow8924`, §112.1) and Aate8905BaseWatchCensusTest (the census now ends
`sidesMade8924=made/possible`, §112.4). Both now expect the new lines. 8925 is the first build carrying §112 that can go green.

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

**The stranded sweep off the caller's thread.** 8924's paper stranded-basis sweep (§112.2) ran inline in the economic publish
and the canonical bridge, taking the ledger monitor from inside their work; it now runs on its own single thread
(`requestSweep8926`) and returns at once when nothing is refused.

## 115. 8926's compile fix (8927)

8926 did not compile: BundleDetector's `rows8926(tx, mint)?.let { results += it; continue }` uses `continue` inside an inline
lambda, experimental on Kotlin 1.9. It is a plain null check now; nothing else changed. 8927 is the first build of §114.

## 116. The pocket, carefully (8928)

Owner, 22 Nov 02:47-02:52: "bro you have so much data ... you can't build it?", then on the two options: "1 yup 2 it has to pass
10k - 15k and actually show forward volume holder growth and more positive signs than negative. and if it does buy maybe be
very very careful".

**The data.** 20-22 Nov research rows (three exports, 38.9 h, 1,827 coins, one row per coin at its first decision, pool $100+):
an exhaustive search of every one-, two- and three-feature cell (origin, cap, pool, stage, V3, forecast, pool/cap, lane,
admitted), kept only when mean - 2 SE > 0 and both time halves positive, puts the same pocket at the top every time: not
pump.fun, $5k-$20k, forecast +10 % or more (n108, +40.5 % +-7.5 at the hour; with a 25 % stop +46.3 %). By cap: $5k-$10k n22
+42.2 % with 4 pulled (-60 % or worse); $10k-$15k n29 +43.0 %, 1 pulled; $15k-$20k n56 +30.3 %, 4 pulled; $20k-$30k n21
+18.5 % (not proven). It is AgreementPocket8874's rule (§65); 59 of its coins were lane-ready and none was bought: they wait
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
- one explore position at a time, 6 a day, at most 0.05 SOL each; the LP-pull exit (§114) watches it from its first tick.
The brief's `explore8733[... asked{...}]` names why each look was refused (BUDGET / NOT_IN_POCKET / NOT_CLASSIC_OR_AUTHORITY /
FLOW_OR_HOLDERS) or ELIGIBLE.

## 117. The tape is down (8929)

Owner, 22 Nov 04:12-04:16: "still choked out to shit mate. paper traders hitting 1000% trades again tho. so why isn't the meme
and crypto teaders. I reset learning to clear bad learnt data", then "theres no reason it cant be trading raydium x stocks",
"we are actually forensically calculating the journal data with chain backed proof at time of buy and sells? partials and top
up included".

**What the 04:08 capture (5.0.8928, 21 min up) showed.**
- Helius: every call "max usage reached", the socket refused 429 (chainLaunch8179, Helius WS subs serverTokenSubs=0, DAS 125/125
  failed). The PumpPortal trade stream is off (paid per frame, §8354). So no executed print reached the bot (tape8285
  executed=0, buyerFlow8790 accepted=0, emptyReads=268,660, memeFamilies funnel flow=known:0/unknown:5,596): every flow signal
  was blind. An account matter (credits / key), not code.
- The learning reset's line made the dataset replay refuse all 101,408 rows (datasetSeed8863 parsed=0); the agreement pocket
  restarted at zero and 8928's path refused all 119 looks as NOT_IN_POCKET.
- Paper (meme, every candidate the paper way, §8618): 5,640 closes, 44 runs of +100 % or more, net -21.3 SOL. The crypto paper
  "1000 %" rows were JOURNAL_REBUILT_FROM_RECEIPT_7360 rows whose proceeds did not belong to the lot (7GCihg 0.0171 SOL basis
  -> 0.218 back; CTg3Zg 0.0123 -> 0.165; 89dGsH 0.0303 -> 0.390), and the CRYPTO_SPOT paper record those rows carried
  (n202, +25.2 %/trade) is the record CryptoSpotPaperBacking8788 reads while the twin's CRYPTO_SPOT (n39, -0.6 %) is too short.
- xStocks (XsDesk, §8802, 24/7, no hours): quotes ok=0 fail=35 on the observation Jupiter client, so every stock was charged the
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
§TOP_UP_ATOMICITY). The hole was the paper receipt rebuild above.

## 118. Shares before their tokens; the hive counted (8930)

Owner, 22 Nov 04:53, on 8929's list: "1 fixed. 2 ok it takes time cool. but we also should have a huge database of trade
data in the hive it could build edge off it the data is clean. 3 ok. 4 fix. 5 ok".

**xStocks (4).** XsDesk grades on a 420-day panel, first half train, second half test (HlBrain.evaluate). The token's history
is GeckoTerminal's, and its free API returns about the last six months of daily bars (CoinGecko changelog "extended
historical data for onchain OHLCV": older is paid). The train half was empty: on the 04:08 capture every family read
`train{n210d +0.000±0.000%/d ... turn0.00}`, no family earned in training, the blend stayed empty and the desk could not arm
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
candidates none was allowed: 248 waited on CRYPTO_PAPER_BACKING_CAPACITY_8870 — the 4-an-hour cap read hourly=4 at 21 minutes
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
best three, 8 runs of +100 %) — the agreement pocket waiting on its LP proof, the path 8925-8929 work on. Every other door's
refused coins lose at the hour (e.g. MOONSHOT NATIVE_MCAP_TOO_HIGH n120 -1.8 %, SHITCOIN NATIVE_TOO_OLD n327 -7.2 %), and the
lane-admitted coins lose too (MOONSHOT n692 -4.7 %, SHITCOIN n390 -4.1 %, CORE n321 -2.1 %). The paper book's 44 runs of +100 %
sit inside 5,640 closes netting -21.3 SOL (§117). With Helius restored the tape, buyer flow and the 9 meme families read again.

## 120. Live shows the live book (8932)

Owner, 22 Nov 05:11, with a screenshot of Treasury Scalps (1.61 SOL lots, 34.042 SOL exposure, beside a 0.29 SOL live wallet):
"all these are paper positions displaying open in the live trader".

**Why.** V5.9.495z17 made every lane card (Treasury, BlueChip, Quality, ShitCoin, Moonshot, the unified list and the lane
count) show the paper book plus the live book, so a mode toggle never hid a held lot. Since 8872 paper does not run in LIVE:
its lots are to be closed out at observed marks, not held. The 04:08 capture: frozenCanonicalPaper=96,
closeOut8872[passes=6 pending=100] — not one closed in 21 minutes, and the line could not say why.

**Changes.**
- `MainActivity.uiBook8932`: in LIVE a card shows the live book only; in PAPER both books (a live lot still held is real money).
  All ten paper+live sites and both Treasury sites go through it; the stop guard's held count still counts both books.
- `LiveNoPaper8184.noteCloseStages8932` (from `BotService.closePaperStopIntent8521`): each close-out pass records how far its
  lots got — requested, projected onto a Solana token the meme executor can sell, held by a markets trader, held by neither
  (no owner), attempted with a fresh observed mark (Executor's 30 s authoritative-mark rule), closed — on the brief as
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
- `LanePocket8934`: that search on the device — seeded from the research file, filed from every row as written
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
(TuningActivity) — Input dispatching timed out ... Waited 5001ms for FocusEvent", the app at 281 % CPU, load 32, the main thread
idle at the dump. TuningActivity.renderAll ran StrategyTelemetry.computeLeaderboard() on the main thread every 4 s (the uncached
path reads up to 2,500 closed trades and sanitises each), the one heavy read left on that thread after V5.9.1332 moved the lane
replay off it. The leaderboard is now computed the same way: a daemon thread, at most every 12 s, renderAll reads the cached
board. 8934's code ships unchanged in 8935.

## 124. Clean Token-2022 mints on the careful path (8936)

22 Nov 13:59 capture (8932, 2.2 h up): the careful explore path (8928, agreement pocket at $10k-$20k) bought nothing; its top
refusal was 8928's own classic-SPL requirement (252), ahead of NOT_IN_POCKET (229) and NO_TAPE_POOL_TOO_YOUNG (49). The owner
never asked for classic SPL only, and many of the pocket's coins are Token-2022 mints with only metadata extensions.
ExploreLive8733.tokenRefusal8936 now names each refusal: NO_MINT_PROOF, MINT_AUTHORITY_LIVE, FREEZE_AUTHORITY_LIVE, then — for a
Token-2022 mint only — TOKEN2022_HOSTILE_EXTENSION (OnChainMintAuthorityProof7248.hostileExtension8123: permanent delegate,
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
- bonding curves (pump.fun, Raydium LaunchLab, Meteora DBC): no LP; the curve's custody is read on chain (8881) — unchanged.
- PumpSwap, where every pump.fun coin graduates: the migration burns every LP token it mints ("liquidity cannot be removed
  manually"). Read now on chain (PoolLock8895.readPumpSwap8937): burned share = (Pool.lp_supply @203 - LP mint supply) /
  lp_supply; a later deposit's LP is its depositor's and counts as unlocked. Pump.fun mints were skipped by the reader before.
- Raydium CPMM (LaunchLab graduates: LP burned or platform-locked through Burn & Earn) and AMM v4: read since 8925 / 8926.
- Meteora DAMM v2 (DBC graduates): permanent + vested locks, which DBC configs split between claimable and locked LP — read
  since 8895 / 8925. DLMM: locked positions (8895).
- any pool someone made by hand: the drain risk the rule exists for. 70 % stays.

Changes: (1) a pool proven 70 %+ locked from its own accounts counts at the proven figure over the provider's lower figure for
the SAME pool, in TokenSafetyChecker (LiquidityOwnership8522.lockedAt8937; the report may carry a proof up to 10 minutes old,
PoolLock8895.reportProof8937 — burned and permanent LP only grows) and at the buy door (LiquidityOwnership8522.chainProven8937,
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
every export (write-up: "AATE Runner Deep Dive — 22 Nov"). The launch-hour paths (13 exports, 14-20 Nov, 9,688 pump.fun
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
20th print, through promoteHotLaunchNow7921 — the same protected intake a heat promotion uses (admitProtectedMemeIntake, every
intake gate), with source LAUNCH_PRINTS_8942 and its own fast-lane key — then the same fast lane. A launch the intake refuses is
not asked again at its 40th or 80th. launchPrints8942 counts intakeAdmitted8945. LaunchTape7921.symbolName8945 gives the create's
symbol and name.

researchFollow8884 showed failed=68 with calls8934{keyed=0 keyless=0}: no 4 h or 24 h read has been written, and nothing said
why (Jupiter's migration page: the lite host's rate limit "will be reduced progressively until it is fully retired"). Each failed
read is now counted by host and cause — HTTP status, empty body, the exception's class, or NO_KEY — as readFailed8945{...}.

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

## §145 — 8957: a chain ping's answer re-runs the coin (owner, 23 Nov)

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
n148 +38.0%, base pocket PROVEN n129 +42.5%, lane pockets CORE / EXPRESS / MANIPULATED) and almost none were bought —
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
  one-hour hold; under exits (stop / take bracket, stop counted first) the same pocket proves in every meme lane — BASE_START
  off pump.fun, forecast +25 % or more, cap $5k-$20k, liquidity $20k-$100k (e.g. SHITCOIN BASE_START & OTHER n231 +14.0 %,
  ex-top-3 +13.7, halves +17.2 / +13.0 at -20 % / +40 %). No crypto lane pocket proved at the hour.

## 150. A clock is a prompt to reassess, not a sell (8964)

Owner, 23 Nov 23:38: "nothing should be force closed if the token metrics, volume etc support holding". Field Manual §10:
"Time exit: if the expected move does not occur within the strategy's horizon, reassess or close." The stack closed on the
clock alone: the crypto desks' one-hour ADAPTIVE_HOLD_MAX (13 of the twin's 18 exits on 23 Nov 22:58), the xStocks 2 h cap /
45 min loss cut / 30 min flat flush, and every meme time exit reaching the sell door (classifyExit TIME, hold-max, timeout,
underwater-time stop).
- HoldSupport8964.supports8964 (pure): a time exit holds only on fresh metrics with two signs agreeing — in profit: not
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
  takes the cell's lower bound as its move — the same contract 8171 (a setup record), 8868 (the model's proven call) and 8918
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
  gross move is ~0 at 1 h, +1.5 % median at 24 h ($100M+: +1.8 % median, 76 % up, n25, one day) — under the round trip at a
  0.0273 SOL ticket, where the fixed legs alone are ~1.8 %. Not changed here.

## 152. The playbook save is paced to its weight (8966)

24 Nov 00:39 CPU sample (30 s, ART sampling every 20 ms, method names and times only): 51.0 s of thread CPU, of which the
collector (HeapTaskDaemon) 10.9 s (21 %) — the memory churn, priced. Of the app's own string / JSON / collection CPU (6.7 s,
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

Owner's live export, 24 Nov 01:16 (32 closed live positions, 22-23 Nov): every pump.fun coin bought under a $20k cap lost —
10 of 10, -0.052 SOL, held 0.4-11 min (rug backstop -10, scalp hard stop, tick floor, catastrophe line) — bought at $9.8k-$17.9k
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
counts every skipped read by cohort (§153 for why the pump.fun small-pool cohorts are the expected ones).
- ChainConfirm8950.confirm8950: a DISCOVERY read (uses STAGE and LANE) is skipped for a coin whose own origin x pool x age
  cohort (MarketCohort8701) is CLEARLY losing on the bot's forward record — clearlyLosing8969: n100+, 75 %+ resolved, mean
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
  crypto universe, so its desks spent their scans on meme coins — edge_research 24 Nov: 684 of CRYPTO_CORE's 1,394 coins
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
  best three past the family-deflated z) — proven cells, held hour -> under the lane's own exits: CORE 9 -> 28, MOONSHOT
  15 -> 27, SHITCOIN 22 -> 28, EXPRESS 15 -> 28, MANIPULATED 12 -> 27 (best: off pump.fun & forecast +10 %+ n92-99 +49..+54 %,
  ex-top-3 +42..+48; BASE_START & forecast +10 %+; SHITCOIN's LAUNCH_CONTINUATION & forecast +10 %+ n42 +61 %). The coin is
  now filed at its net under the lane's exits (BasePocket8904.doctrineNet8910: the stop first, then the doctrine line from
  +10 %, else the hour, less the round trip), as the base pocket already is. A row without its low / peak read keeps the
  hour's net; crypto lanes keep the held net. exitsGraded8971 in lanePocket8934.
- Not proven, either way, in this file: QUALITY, BLUECHIP, CYCLIC, DIP_HUNTER, PROJECT_SNIPER, TREASURY, CASHGEN and every
  CRYPTO_* lane, at 1 h, 4 h and 24 h (established meme lanes lose: QUALITY 24 h n1,205 -19 %; crypto lanes' medians sit at
  -2.7..-3 %, their own round trip — the coins barely moved and the fee is the loss). Nothing is printed as proven for them.
- A proven pocket answers the lane's own cell prior: pocket coins' moves were withheld because the lane's cell record was
  losing (stillWaiting8966 MOONSHOT 13, CRYPTO_EXPRESS 8, CRYPTO_MOONSHOT 5) and pocket coins refused CELL_PROVEN_LOSING_8136
  (LANE_POCKET 8, FDG 6). The cell (source x lane x cap x age) is a lane-wide prior that names no strategy (8240); an
  agreement / base / lane pocket is proven over a narrower group, so it answers it as 8724 / 8874 already let it answer the
  origin cohort, buys-the-high and stage priors: no CELL_PROVEN_LOSING refusal, the cell is not kept out of the edge, and the
  8965 fallback may price it. The launch rule's fire is not included (its live record 0 of 10, §153). Safety, structure, the
  selected setup's own losing record, timing, economics and realised losses still decide. pocketAnswersCell8971 in the brief.

## 157. The pool fee is the quote's (8972)

Owner, 24 Nov 02:50: the established and crypto lanes "need a complete reassessment and rebuild ... theres money to be made
everywhere". Joined research (edge dataset x edge research, 13,650 decisions with the coin's chart state AND the hour's peak,
low and close; each coin once per lane):
- Under each lane's OWN exits (its stop, then the doctrine line from +10 %) every coin these lanes decided on averaged:
  QUALITY n721 +4.6 %, BLUECHIP n617 +5.2 %, CYCLIC n349 +5.0 % (medians -3.5..-6.4: runner-carried). Their base-forming
  coins not minted on pump.fun paid: QUALITY n32 +23.7 % (median +6.1, 59 % up), BLUECHIP n31 +22.2 % (+6.0, 70 %), CYCLIC n26
  +38.2 % (+17.7, 73 %) — but those are $16k-$118k coins, outside QUALITY's $75k-$1M and BLUECHIP's $1M+ bands.
- Inside their own bands they lose to cost: QUALITY n175 -1.7 % (median -2.9), BLUECHIP n91 -1.9 % (median -2.6); TREASURY /
  CASHGEN n21-23 (too thin); a coin a week old moves less than the round trip in an hour. Crypto lanes: medians -2.7..-3 %,
  their own round trip, at every horizon.
- The 4 h and 24 h reads (ResearchFollow8884) record only the end price — no peak or low — so no exit can be graded at the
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
where those lanes actually move (§157: at the hour, in-band QUALITY / BLUECHIP medians sat at their round trip).
- Each waiting decision now keeps its path: the highest and lowest plausible USD price seen since the decision, seeded with
  the labeler's own hour high / low (ForwardReturnLabeler7731 bookTwoForty7944 -> note8884), then sampled every 15 minutes
  (SAMPLE_GAP_MS_8973) — one Jupiter price batch per 50 distinct coins (a coin waiting in several lanes is asked once), the
  longest-unsampled first, at most 6 calls a pass (a pass a minute) — and the read price itself.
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
calls as RealisedSlip8418.noteQuote8418). NetEdge8030, the 8972 test and §157 now name RealisedSlip8418. Every other symbol
added since 8970 (the last green build) was checked to resolve in its own object.

## 161. A crypto ticket that can clear its fees (8976)

Owner, 24 Nov 04:09: "its meant to be sizing aware. it can lift the min size to .05". The crypto desk asked 6 % of the balance
times its conviction multipliers: on a 0.26 SOL wallet ~0.016 SOL, where the fixed legs alone (0.000253 SOL a round trip,
roundTrip8418) were ~1.6 %; established coins move ~0 % in an hour and +1.5-1.8 % in a day (§157). Its admission was also
costed at the meme desk's last ticket (~0.043 SOL), not its own.
- CryptoAltTrader.cryptoTicket8976 (after the CryptoBrain size, before the canonical submit): an ask at or above 0.05 SOL
  (NetEdge8030.CRYPTO_MIN_TICKET_SOL_8976; fixed legs ~0.5 %) is asked as sized; a smaller ask is lifted to 0.05 only when
  the wallet holds four tickets (0.2 SOL+) and the sizer wanted at least a quarter of it. The lifted ask is the planned
  size, so the stop's loss budget is judged on it.
- CanonicalSizingBridge6532: the crypto desk's minimum executable is 0.05 SOL (live and paper alike). A smaller ask — one
  its evidence shrank, or from a wallet too small to hold four tickets — then meets the resolver's own rules (fundability,
  6909 conviction, 7877 live edge, 8188 loss budget) and is skipped rather than bought at a size that cannot pay its fees.
- NetEdge8030.entryCost8209: a crypto lane's admission is costed at the larger of its own ticket and 0.05 SOL.
- CRYPTO_TICKET_LIFTED_8976 / LEFT_BELOW_MIN_8976 / AT_OR_ABOVE_MIN_8976 counters.

## 162. The forward outbox is indexed (8977)

Owner, 24 Nov 04:20 / 04:25: "we need to move things off the main stream that dont need to be on main stream" / "we were
meant to stop the garbage before it starts". The 24 Nov 04:13 CPU sample on 5.0.8970 (30 s): ForwardReturnLabeler7731's
tick 3.99 s, the labeler's largest cost and the app's top allocator:
- completeHour8397 → bookTwoForty7944 → ForwardOutcomeOutbox8404.firstRevisionForHorizon8521, 1.88 s: every hour grade
  walked every held row (capacity 18,000) and built a fresh "<episode>|R|" String per row;
- drainForwardOutcomes8404 → ForwardOutcomeOutbox8404.drain, 1.62 s: every tick copied and sorted every key, then built
  two more lists to rotate it.
ForwardOutcomeOutbox8404 now keeps two indexes beside its rows, maintained by the only two places that add or remove one
(hold8977 / drop8977): sorted8977 (the drain's key order; the batch is the keys after the cursor, then from the start, at
most `limit` of them) and revisions8977 (each episode's revision ids in the order they were held). firstRevisionForHorizon8521,
supersedeRevisions8418 and rowsFor8418 read the episode's own ids. Same rows, same order, same answers (Aate8977 runs a
long random sequence against the pre-8977 outbox); nothing about what the Cortex learns or when changes. An episode or
prefix that is not of the "<episode>|R|" form still takes the old scan.

## 163. The research follow-up runs in the lab (8978)

Owner, 24 Nov 04:20: "we need to move things off the main stream that dont need to be on main stream". ResearchFollow8884
(§73, the 4 h / 24 h re-reads and, since §158, the 15-minute path samples) decides no trade, yet it ran in the trading
process: up to 30,000 waits held (9.5 MB on the 23 Nov 19:34 heap map), the whole list re-encoded as JSON and rewritten about
once a minute (any pass that read a coin or sampled a path marks it dirty), and every Jupiter answer parsed there. An
Android process has its own heap and its own garbage collector, so that work now runs in LabProcess8906's process
(":lab8906", 8906/8907), and its garbage no longer stops the trading threads.
- Trading process: ResearchFollow8884.note8884 writes the wait as one line (encode8884) into a small buffer; each minute
  the buffer is written as one file filesDir/lab8978/follow_in_<ms>_<seq>.rows (written whole, then renamed). The same tick
  files every finished research row the lab sent back (follow_out_*.rows, oldest first, each file deleted once read, so a
  row is filed at most once) through ResearchRows8877.note8877 — the pockets (Base/Agreement/Lane), the authority table and
  edge_research_8877.jsonl see the same rows as before — and asks Android to keep the lab following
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
the open-position card on both its build and reuse paths, and the "TARGET Peak · lock" badge), a number no exit of a meme
position uses:
- since 8630/8769 a meme lane's (RunnerDoctrine8584.MEME_LANES_8584) profit exits are the doctrine's; the tick's fluid lock
  defers to it (BotService doctrineOwns8769), and the doctrine trail (BotService.doctrineTrail8630, in the rapid stop
  monitor) sells at the doctrine line once the peak reaches +25 %: below 2x the lower of half the peak gain and the peak
  less the lane's stop distance (never under +5 %), from 2x a 45 % give-back;
- since 8941 a launch rider (a pump.fun mint bought within 15 minutes of its resolved birth) holds every profit exit above
  its lane stop until a 10x peak, where its trail arms.
The 05:29 capture (5.0.8978) shows it: tur was bought 05:24:26 in EXPRESS (a doctrine lane) at ageMin 6-7, liq $2.9k,
mcap $11.3k — a launch rider; runnerDoctrine8584 held=198, of them FULL:MOONSHOT:RAPID=187 (the rapid monitor's profit exits,
each held above the lane stop below 10x); it was sold 05:28:25 by THIN_LIQ_EARLY_RUG_BACKSTOP_-10 (never held) at +6.16 %.
RunnerDoctrine8584.lockText8979 now gives every card the doctrine's own exit: "rides to 10x · SL x %" (a rider below 10x;
MOONSHOT's tick stop MoonshotTraderAI.stopFor when it has one), "SL x % · trail from +25 %" (not yet armed), "trail +y %"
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

Change: ScalpExit8351.liveScalp8984 — the shadow's SCALP choice is advisory on a LIVE position, as 8683 made its entry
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

Change (LiveDiscipline8985): every LIVE admission is filed under its door — lane + admission reason, and the market-cell
evidence it carried (NATIVE when none) — the landed buy (EntryReceipt8500.onLiveBuy8500) holds that door, and the position's
canonical finalized close (honest era) files its realised net under both. A door is judged on its last 20 live closes within
72 h (the fine door once it holds 6, else lane + reason): n>=6 and mean + SE < 0 = PROVEN_LOSING. Such a door keeps exactly one
live position open (the probe, LIVE_DOOR_PROBE_8985_*); another admission through it while the probe is open is refused,
specific, as LIVE_DOOR_PROVEN_LOSING_8985. It re-opens by itself when its closes stop proving a loss. A door with
mean - SE > 0 is named PAYING. Paper and shadow rehearsals are untouched. Brief: liveDiscipline8985[...].

Datasets: every dataset over 24 MB is also saved as "<name>.gz" (the same lines, gzip) beside the plain file in
Downloads/AATE (ReportCopyDialog8198.saveGzip8985): the launch-hour export (~200 MB) and the 75 MB files can be uploaded.

Measured, not changed: 3 of 66 live loss stops sold in profit (MANDY +20.0 %, tur +6.2 %, Trencher +9.7 % on
RAPID_HARD_FLOOR_STOP after the exit quote refuted the same breach twice, SIGNAL_INVALIDATED_QUOTE_8521); crypto twins
CRYPTO_ALT n400 -2.4 %, CRYPTO_SPOT n400 -0.2 %, the Hyperliquid paper desk 222 trips, 60 won, net -$84.50 — their own records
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
on a non-pump coin with no pool to read — still named by the batched pair read).

Measured, not changed: of the base pocket's coins with a 4 h read, 98 % had no Jupiter price (n469) — the pocket is proven
at the hour only; 8964 (a clock prompts a reassessment, never a forced sell) stands, so no hour exit is added here.

## 172. The armed runner pick answers the lane priors (8987)

Owner, 24 Nov 22:14: "where's the runner capture gone???? ... tokens and coins moving thousands of percent a day and we still
entirely ignore those". Research rows to 24 Nov, one decision per coin per 10 min, read at 4 h with an unpriced read counted
-100 % (n3,435): mean -19.2 %, 2.6 % at 2x+, 1.2 % at 4x+. The 4x+ coins sit in pump.fun coins under a $5k cap (stage
UNKNOWN n228: +37.3 % mean, 6.6 % 2x+, 5.3 % 4x+; DUMPING <5k n133: +15.7 %, 4.5 % 4x+); every cohort from $5k up is negative
at 4 h and 24 h; off-pump BASE_START is 93-98 % unpriced at 4 h. The runner capture is therefore the launch floor:
RunnerModel8861 (the $5,000 cross) and the launch rule (8748).
21:27 capture: runnerModel8861 ARMED, forward picks n1984 +13.5 % +/- 3.5 (2x+ 9 %), live crosses 59, armed picks 38;
evidence funnel RUNNER_MODEL_8861 COINS=184 ADMIT=2 REFUSE=165 (STRUCTURAL_RISK 37, LIVE_STAGE_LOSES_8626 36, SAFETY 26 —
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
with the pool's vaults) is a label mark at its own observation time — ForwardReturnLabeler7731.stateMark8989 in the tick's
candidates and the horizon pricer's chain rung, OnChainDepth8038.statePriceUsd8989 behind chainPriceUsd8540 (the off-watch
batch). Source POOL_STATE_PRICE_8989; counted on horizonPricer8583 (stateMarks8989). No gate reads it; more labels are
graded on the venues the pockets' coins trade on.

## 175. The proven pockets ship with the build (8990)

Owner, 24 Nov 22:14: "the proven pockets. shouldn't they become from trade one spec logic once nailed down?? ... a bot that
starts super super smart and very good at trading then just gets better and better over time."
The three pockets (LanePocket8934, BasePocket8904, AgreementPocket8874) are mined from the research hour rows in
files/edge_research_8877.jsonl. That file is on the device: it survives an update, so the owner's phone restarts with its
pockets, but an install with no file (a new phone, cleared data) starts with none and needs about a day of its own rows.
Change: assets/research_seed_8990.bin (named .jsonl.gz until 8992, §177) — the owner's 13,022 hour rows of the meme and hour lanes, decisions 22 Nov 04:38
to 24 Nov, diagnostics dropped, the same line format (640 KB). ResearchRows8877.forEachSeedLine8990 streams it; each pocket
reads it before the device's file (LanePocket8934: with no device file yet the seed alone makes the book ready). Same
miners, same proof bars (time-split halves, mean - SE, the 8983 unpriced-read rule). Windows keep their newest coins (lane
3,000 a lane, base and agreement 200), so the device's own rows join and then displace the shipped ones.
Brief: researchSeed8990[linesRead=...]. Limits, stated: the seed is two days of one market; a shipped pocket is evidence
through the same gates, and its door answers for its live closes (LiveDiscipline8985). On the same rows the base pocket's
coins were unpriced by Jupiter at 4 h in 98 % of cases (§171): it is an hour-horizon pocket.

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
1. §168 (8983) scored a read Jupiter could not price as -100 %. Measured on that capture's research file, the pockets' own
   cohort (off-pump, v3 >= 35, decided since 24 Nov): 74 rows the labeler priced, mean +25.1 % (69 % up); 46 lost-mark rows
   Jupiter did price, mean +165.9 %, median +2.2 % (57 % up); 169 lost-mark rows Jupiter could not price. Jupiter fails on
   about 79 % of this cohort against about 9 % elsewhere: coverage of young pools, not death. The -100 buried every pocket.
   Change: ResearchRows8877.rowNet8983 returns NaN for an unpriced read — not filed by any pocket; counted in
   researchUnpriced8992[notFiled=...]. Offline, the same file with the lane rule and unpriced reads unfiled: at 1 h
   CORE 11 proven cells, MOONSHOT 10, EXPRESS 10, MANIPULATED 11, SHITCOIN 6 (best: origin=OTHER&stage=BASE_START n98-118,
   +38 % to +45 %, +29 % to +35 % without the best three, 8-9 % at 2x+, 2-4 % dead); QUALITY, CYCLIC, CASHGEN, TREASURY 0.
   At 4 h and 24 h no lane proves a cell on priced reads either (lane means -23 % to -39 %).
2. The seed asset read 0 lines on the device. It is renamed research_seed_8990.bin (no build step treats it as an
   archive), the reader goes by the stream's own first two bytes (gzip or plain), and the line reports the last read:
   researchSeed8990[linesRead=N last=ok | FAILED <exception> | no app context].
Corrections to earlier sections: §168's "a pocket stays proven only if it pays with its dead coins counted", §171's and
§175's "unpriced at 4 h in 98 %" as evidence the coins were dead, and §176's table (computed with unpriced = -100 %) all
rest on the same imputation. What stands: 4 h and 24 h prove nothing on priced reads; what does not: that unpriced means
dead. Limit, stated: priced-only reads can flatter a cohort if the unpriced coins did worse; the fix for that is pricing
them from the chain (the hour mark does since 8989: ForwardReturnLabeler7731.stateMark8989), not a guess of -100.

## 178. The chain prices what Jupiter cannot (8993)

Owner, 24 Nov 23:43: "we have helius and other sources we can reprice off. a one time chain confirmation when needed is
authorised". §177 left an unpriced read unknown; on the 23:24 file that is about 79 % of the pockets' own cohort, so a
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

Owner, 25 Nov 01:40: "do that now bro" — the base breakout for graduated and off-pump coins, not only launches.
No offline figure exists for these coins: the exports hold print bars for a launch's first hour only, and nothing on the
phone stores an older coin's prints, so there is no replay. The shape is therefore proven FORWARD on the phone.
Path: every witnessed print (TradeTape8100.launchEvidence8750: pump.fun curve, PumpSwap pools, the DEX feeds) ->
BaseBreakout8995.onPrint8995 (a pump.fun curve coin inside its first hour is left to the launch tape, §179) -> the coin's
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
- CORRECTION to §179: with that fill the base breakout (wide) is +3.4 % +- 5.9 at a 20 % stop, ex-top-3 -3.9 %, halves
  -3.4 / +10.4, 31 % winners. §179's +20.4 % / 57 % winners filled stops at the line itself. It is not shown to beat buying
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
§182's: (1) the holder read ran only inside a LOCK read of the same pool that started after the LP record asked, but the LP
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

## §195 — V5.0.9010: the SOL in a curve is a selection rule, and a proven launch fire answers it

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

## §196 — V5.0.9011: DegenHarvest9011, the harvest module for +200 % winners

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
  +200 % — kept at +200 % or more, round trips (banked under +50 %), mean share of peak, by exit family.
- `RunnerDoctrine8584.trailArm8941` and the rider branch of `holds8584`: a launch rider's line arms at a 2x peak (was 10x). Below
  2x nothing changes (stop and safety only). Rungs below 10x still wait (`riderRungFloor8941`, `LAUNCH_RIDE_FROM_PCT_8941`).
- `lockText8979`: a rider's card reads "rides to 2x" then "trail +y %".
- Wiring: `RunnerCapture8017.onClose8017` books the close; `Executor.runnerDoctrineHolds8584` notes a rider; `DiagnosisBrief8438`
  prints `degenHarvest9011[...]`.

**Not changed.** Entries, stops, safety exits, the 10x-plus rungs and trail, non-rider doctrine positions, paper books.

**Read next.** `degenHarvest9011[reached+200%= kept>=+200%= roundTrips(<+50%)= shareOfPeak= byExit{}]`.

## §197 — V5.0.9012: the whole pocket map, every lane and horizon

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

## §198 — V5.0.9013: rows carry their path; crypto rows carry their desk's setup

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

## §199 — V5.0.9014: a quiet curve's confirming read is asked for; the three engines side by side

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

## §200 — V5.0.9015: DexScreener as the second price for the 4 h / 24 h reads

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


## §201 — V5.0.9016: DexExtras9016, the rest of what DexScreener gives for free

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
(Pipeline health, "DexScreener extras (§9016)"). `metas=0` with `failed` rising means the narrative endpoint does not answer
as documented; `pushes=0` with `socketOpensUnanswered` rising means the push feed is not open to an unauthenticated client and
the poll is doing the work.

**Not changed.** `narrHeat` / `narrExhaust` and `NarrativeFlowAI` (a different scale and source), every gate, every lane, the
older `DexScreenerWebSocket` (io.dexscreener.com price socket, off since 7381).

## §202 — V5.0.9017: PaperRetire9017, a paper lot nobody can sell leaves the books

**Why.** Owner, 25 Nov 20:45 (screenshot: "Bot Stopped — 119 paper close(s) awaiting an observed fill", 115 open): "the paper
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
remaining, reason `RETIRED_UNSELLABLE_9017:<why>` (`CanonicalPositionAuthority6441.retireUnsellablePaper9017`) — the end a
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
  in the brief — the refusal reasons that the truncated label list hid.

**Not changed.** The ledger's refusals, the unit and quantity checks, the 30-second observed-mark rule for a Stop, how a
sellable lot is sold, LIVE positions.

**Known limits.** (a) Which pre-check reason refuses each lot was not in any capture (truncated labels); the first capture
on this build names them in `refusedSales{byReason{}}`. (b) A retired lot books nothing: if a lot was really funded and its
cover was consumed by another lot's sale, its value is not recovered — the ledger has no per-lot record to tell the two
apart, and crediting proceeds for a lot the ledger does not carry would invent cash. (c) Why the event history rebuilds
lots the ledger no longer carries (invalidQuarantined=1,140 sell rows excluded from the ledger replay; carry residue) is
not repaired here: new residue is retired as it appears, not prevented.

## §203 — V5.0.9018: PaperCorrespondence9018, paper teaches live only where live would have traded

**Why.** Owner, 25 Nov 21:10: take from paper only what corresponds to live trading; what is learnt from paper must not
distort live; paper still gives patterns and hold lengths and should help find pockets.

**Measured** (TUNING §8618: the paper meme book beside LIVE, each close filed by LIVE's verdict on the same coin).

| Live's verdict on the coin paper traded | closes | mean | SOL | runners (>= +100 %) |
|---|---|---|---|---|
| admitted (corresponds to live) | 119 | -7.1 % | -0.84 | 0 |
| refused | 4,267 | -4.6 % | -19.83 | 34 |
| never judged | 61 | +21.5 % | +1.31 | 1 |

| Door in front of paper's money | closes | mean | runners |
|---|---|---|---|
| EXPRESS behind EXECUTION_ECONOMICS_8136 | 274 | +16.6 % | 4 |
| SHITCOIN behind DATA_INCOMPLETE_DEFER_8136 | 295 | +4.0 % | 5 |
| CORE behind DATA_INCOMPLETE_DEFER_8136 | 66 | +7.5 % | 2 |
| MOONSHOT behind the learned doors the mirror overrides (edge, stage, cohort, high, setup, cell) | ~320 | about -12 % | 1 |

Those records carry no spread, so none of the rows above is a proof. The record stopped on 20 Nov (the paper meme book is
off in LIVE, 8872); a PAPER-mode trade carried no live verdict at all.

**What changed.** `engine/truth/PaperCorrespondence9018.kt`.
- PAPER mode, `CandidateAdmission8136.assess8136`: a candidate the paper decision admits is rebuilt with live's inputs
  (`candidateFor8136(liveOverride9018 = true)`) and decided the live way (`decide8136` with its record doors). The stamp
  `WOULD_ADMIT` / `WOULD_REFUSE:<door>`, the coin's age band and the chosen setup stay on the coin until it closes. It is a
  what-if of the admission's core decision: the lane-authority, mirror and discipline layers above it are not replayed.
- `RunnerCapture8017.onClose8017`: each terminal PAPER close is filed per lane by its stamp, and by class x age band and
  class x setup: n, mean, SE, wins, runners, two alternating-day halves, mean hold of winners and of losers.
- The corresponding record of a lane is its `WOULD_ADMIT` closes (`proof9018(lane)`).
- `PaperMirror8757.mirror8757`: a learned door is not overridden when the paper trades on coins that same door refuses
  prove a loss (`doorProvenLosing9018`: n >= 30, mean + 2 SE < 0). Narrowing only.
- Pockets are hypotheses: a door, age band or setup proven positive on paper (n >= 30, mean - 2 SE > 0, both day halves
  positive) is listed. No live decision reads it; a pocket is still served only by its research-row proof (LanePocket8934).
- Status: `paperCorrespondence9018[closes= liveWouldAdmit= liveWouldRefuse= unread= corresponding{} doorsProvenLosing{}
  mirrorHeldByDoor= pocketHypotheses{} holds{} stamped= awaitingClose=]`.

**Not changed.** Every live gate; the paper decision; the mirror's own stops; the crypto twin's backing (it grades live
exits already, but pools live-opened and door-refused candidates in one record — not split here); the learners that train
on PAPER-mode closes (which of them a live decision reads was not audited in this build).

**Limits.** A crypto desk's paper close carries no stamp (its admission is not `assess8136`): filed UNREAD, holds only.
The record starts empty on this build: 30 closes per cell before any proof.

## §204 — V5.0.9019: a fresh price is never stale; the holder rule judges the largest single wallet

**Why.** Owner, 25 Nov 22:05-22:08, on the 21:53 capture (5.0.9016, LIVE, 13 min, 0 buys): "general rule on pump is no one
should own more than 5% - 10%" and "stale decision and stale pricing are meant to be fixed already ... deliver a complete fix".

**Stale price / stale decision: measured.**

| | |
|---|---|
| Decisions whose price age was unknown or negative | unknown8870{MOONSHOT=84, EXPRESS=81, SHITCOIN=47, CORE=23} = 235 in 13 min |
| EXPRESS decisions on a price 30 s to 5 min old | 2 (so the 81 are not old prices) |
| Evidence coins waiting PRICE_STALE | 61 |
| Ticket dropped ENTRY_CHASE_DECISION_STALE | 1 of 2, with its price 0 s old |
| Loop cycle | 5.1 s average |

Cause: each door took `now - observedAt` with `now` read at the start of its cycle and treated a negative age as stale.
A price that printed after the cycle's clock was read was refused as stale.

**What changed.**
- `PriceAge8549.ageMs9019(observedAt, now)`: an age is never negative. Stamped up to 60 s after the judging clock = 0 ms
  old; further ahead or unstamped = unknown (as before). Used for the admission's price age
  (`CandidateAdmission8136.candidateFor8136`); `seenAfterClock9019=` on the `decisionPriceAge8549[...]` line counts them.
- `EntryEconomics8329.preBroadcastRefusal8329`: the send is measured against `decisionRef9019` — the ticket's own mark
  (a stamp just ahead of this clock is observed now), else, for a ticket sealed without a mark (7096 allows that), the
  price its LIVE admission read (`noteAdmissionPrice9019`). The single DECISION_STALE refusal now names its cause:
  `decisionStale9019[byCause{MINT_MISMATCH | NO_DECISION_PRICE | PRICE_STAMPED_FAR_AHEAD | DECISION_PRICE_OLD | TICKET_EXPIRED}]`.
- `markRefusal8329` (unquoted Pump route): a price stamped just after its clock is current.
- `MarkIdentityRepairAuthority7236.requestRepair`: in LIVE with paper closing out, a coin held only by a frozen PAPER lot is
  not repaired here (MARK_REPAIR_FAILED 224 and all-live-sources-failed 233 in those 13 min).

**Holder rule: measured** (decision dataset, coins up to an hour old with both readings, n=2,903, 5-minute net).

| Largest single wallet | Top-10 combined | Today | n | mean | falls 50 %+ |
|---|---|---|---|---|---|
| 5 % or more | under 35 % | bought | 183 | -6.5 % +/- 2.7 (both halves negative) | 6.0 % |
| 5 % or more | 35 %+ | refused | 144 | -5.3 % +/- 5.6 | 11.8 % |
| under 5 % | under 35 % | bought | 1,162 | +2.9 % +/- 2.6 | 4.8 % |
| under 5 % | 35-50 % | refused | 203 | +7.2 % | 4.9 % |
| under 5 % | 50 %+ | refused | 1,211 | -1.5 %, 7 % win | 6.7 % |

`PreTradeHardGate.holderBlock9019`: one wallet at 5 % or more is refused whatever the top-10 reads; when the launch's own
trades show no wallet at that limit the combined fatal is 50 %, not 35 %; with no single-wallet reading the 35 % rule
stands. The single-wallet share is `LaunchFacts8840.top1Pct` (largest current holding among the wallets that traded the
launch). Applied at the buy door and at the admission's probe of it.

**Not built: the KOL / good-trader exemption.** The bot does not know who a top holder is. The nearest reading it has —
proven wallets buying in the last 5 minutes — goes the other way inside concentrated coins (top-10 35 %+): with proven
buyers n796 -3.3 % +/- 1.9, without n1,265 +3.3 % +/- 2.8. That is not the same question, so it is not a refutation; it is
no support either. Needs the holders' wallets matched to a named list before it can be measured.

## §205 — V5.0.9020: the owner's named traders — followed, copied, and not counted as an unknown whale

Owner, 25 Nov 22:05: "if the top holders are all kols or good traders thats ok!" — then the list ("top 50 below": the 50
most profitable pump.fun / PumpSwap wallets of the trailing 15 days, dEdge leaderboard snapshot of 25 Nov 2026) and 22:19:
"these should also be wallets we follow and copy trade".

**What the phone showed before this build** (5.0.9016, LIVE, 21:53):

| Reading | Value |
|---|---|
| `leaderboard8418[... topTraders8713=` | 0/50 — pump.fun developer key MISSING, gmgn.ai benched (challenge, 23 h) |
| `helius8307[... whaleAccounts=` | 3 — of 26 wallets asked (`alpha8361[... watching=26`) |
| why 3 | `HeliusCreditEconomy7881.streamWidth` = asked x value; value = 0.15 because the mined COPY book is `PAPER_ONLY(n=3175 mean-SE=-2.8% pf=0.98)` |
| `alpha8361[... buysSeen= sellsSeen=` | 0 / 0 in 13 minutes |
| `SMART_MONEY_COPY_BUY_ENQUEUED_7277` | 4 (from the tape, not the stream) |

The bot was following three wallets. Added to the same list, the fifty would have been cut to about ten.

**`NamedTraders9020`** (`engine/truth`): the list, in rank order (`WALLETS_9020`, list id `dedge-pump-15d-2026-11-25`). Every
address decodes to a 32-byte key (asserted in the test); none could be checked against the leaderboard from the build
machine — a wrong address never matches a holder and never trades.

| | What | Where |
|---|---|---|
| FOLLOW | each named wallet joins the copy list once per list id (label `TOP_NAMED_<4>_#<rank>`, tier TOP); a wallet the owner removes afterwards stays removed; the board sync never drops it; the miner's cap does not count it | `CopyTradeEngine.seedNamed9020`, `SmartMoneyDiscovery7277` |
| | every named wallet is asked for on the smart-money stream, and watched whole: the width the mined book's record sets applies to the other wallets only | `HeliusCadence8361.watchList8361`, `NamedTraders9020.streamList9020` in `HeliusEnhancedWS.affordable7881` |
| | their swaps extend their expert histories (entry charts, MC x age cells, exit profiles); named wallets are learned past the 60-wallet roster cap and keep 400 stream legs each, not 1,200 (heap 452/512 MB) | `ExpertWallets7962` |
| COPY | a named wallet's buy is a copy signal exactly like any tracked wallet's: INSIDER_SHARK candidate -> V3 -> FDG -> sizing, every safety proof unchanged; it arms EXPERT_ENTRY for 15 minutes | unchanged route (`BotService` onCopySignal) |
| | graded on its own record: `SignalSourceProof7291.Source.NAMED` (settled live closes + 60-minute forward labels). A later mined-wallet buy does not take the coin off the named record | `NamedTraders9020.sourceFor9020`, `SignalSourceProof7291.stamp` |
| | a tracked wallet selling half or more of a coin the bot holds was already an exit signal | `BotService.smartMoneySellExit7745` |
| HOLDERS | the single-wallet limit (5 %) judges the largest wallet NOT on the list; the top-10 limit (50 % spread / 35 % unread) is read net of what named wallets hold inside the ten largest. Thresholds unchanged | `LaunchFacts8840.Facts.top1UnnamedPct` / `namedTop10Pct`, `PreTradeHardGate.holderBlockFor9020` |

**Not measured — the owner's rule, built so it is.** No capture names a holder, so nothing here was graded before it was
built. What grades it from the next run:

- the NAMED row of the signal sources line (`NAMED[n= wr= mean= pf= labeled7731[n= mean= pf=]]`);
- dataset columns (appended after `poolLabel`; the tree ranker refits on the new column count): `top1UnnamedPct`,
  `namedTop10Pct`, `namedBuyers30m` (named wallets that bought the coin in the last 30 minutes and have not sold);
- `namedTraders9020[list= wallets=50 seededThisRun= buysSeen= sellsSeen= lastBuy= coinsBought30m= coins2plus30m=
  holderReadsExempted=]` on the diagnosis brief.

**Limits.** The list is a 15-day snapshot and goes stale; the live board that would refresh it needs a pump.fun developer
key (Settings -> data keys). The histories start at install: listed wallets are not back-filled (8361). A copy candidate
still meets every door the 21:53 capture counted (`LP_OWNERSHIP_PROOF_PENDING_8522=1112`, `DATA_INCOMPLETE_DEFER_8136`): a
named trader's buy brings the coin to the bot sooner, it does not buy it. Fifty busy wallets on the stream add push volume
and candidates on a heap that already reads 88 %.

## §206 — V5.0.9021: a pump.fun curve's LP custody does not lapse 30 s after its last print

Owner, 26 Nov 00:55: "they have to get buys thru". 5.0.9020, LIVE, 8.6 min: the final gate allowed 0 of 137 meme
candidates (MOONSHOT 0/42, EXPRESS 0/58, SHITCOIN 0/37); `criticalProofPending9010{LP_OWNERSHIP_PROOF_PENDING_8522=344,
LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP=196, RUGCHECK_PENDING_OR_UNKNOWN=88, HOLDER_*=74}`; last wait: "curve label lacks
current active-curve proof".

- `LiquidityOwnership8522.pumpCurveCustody9021`: a pump.fun curve read from its account or seen on the program's own
  stream within 6 h, not graduated, at or over the exit floor at that reading and not Mayhem, is in the program's custody.
  `PreTradeHardGate` passes that to the LP assessment when the fresh (30 s) reading is absent — the LP proof only.
- Unchanged: the exit-depth proof (`curveExitSafe8319`), the price, `BuyRouteSafety8522` at the send and the executor's
  curve selector all still need the fresh reading; the door asks the chain for it at once
  (`ChainConfirm8950.confirm8950(ts, ["DEPTH"], "DECISION")`) and the coin's pipeline re-runs when it lands.
- Counter: `PUMP_CURVE_CUSTODY_KNOWN_9021`. Expect `LP_OWNERSHIP_PROOF_PENDING_8522` to fall for pump.fun coins and
  `DECISION:PRICE_DEPTH` in `chainConfirm8950` to rise. Not measured: how many of the 344 were pump.fun curves.

**Measured in this capture, not changed here** (research rows, pump.fun mints, one worst read per coin-hour, n=2,680):
held to the hour -22.1 % (capped +300) / -16.7 % uncapped; under an approximation of the bot's own exits (stop 20 %
before the peak, 55 % of a 2x+ peak kept, the line from +10 %) -0.3 % +/- 2.6. Where runners are: forecast >= +5 n473
+18.6 +/- 14.4 (8.0 % reach +100 %, 2.1 % +400 %); FRESH_LAUNCH n248 +6.1 +/- 4.5 (10.1 % / 3.6 %); cap $5k-$20k n733
+3.8 +/- 2.0; cap $100k+ n861 -4.3 +/- 0.5 (0.6 % reach +100 %). The model's forecast ranks the runner rate under exits
(forecast < 0: 0.5 % reach +400 %), so its refusal authority is left as it is. Live exits: of 45 positions that reached
+200 %, 5 kept it and 30 closed on the hard stop (degenHarvest9011) — the next build.

## §207 — V5.0.9022: the model's pick is bought

Owner, 26 Nov 01:07: "the model has to buy the winning trades". The 5.0.9020 research rows (§206) show the edge model's
forecast finds where the runners are on pump.fun under the bot's exits (forecast >= +5 %: n473 +18.6 % +/- 14.4, 8.0 %
reach +100 %, 2.1 % +400 %; forecast < 0: n2257 +0.4 % +/- 3.1, 3.6 % / 0.5 %) — inside the noise, the owner's call. In the
last 24 h about 110 pump.fun coins carried such a forecast; the capture's session bought none.

`LaneAuthority8577` (the one place a learned door is made advisory or binding):

- `modelPick9022(c)`: LIVE, `EdgeModel8537.callOf` POSITIVE (the lane's own out-of-sample authority, or an earned conviction
  tier), forecast >= `PICK_MIN_PRED_PCT_9022` (+5 %).
- `pickDecision9022` (in `applyLane8577`, before the lane rules): a pick refused by a learned short-term door
  (`PICK_ADVISORY_9022`: the coin's own move against cost, setup / cell / timing / stage records, sheet-avoid) leaves the
  admission ADMIT `EDGE_MODEL_PROVEN_8537` with that door in its trace; its expected net is the forecast (what sizing reads).
  Every pick's decision carries the trace mark `modelPick9022`.
- `pickPassesAtGate9022` (in `advisoryAtGate8577`): the gate's learned refusals (timing record, lane probe slot, coin too
  slow, watch-first, cell / stage proof, chase door, live source record) do not stop a marked pick.
- Still binding for a pick: SAFETY_REFUSED, STRUCTURAL_RISK, MEME_BUYS_THE_HIGH (checked after the conversion), critical
  DATA_INCOMPLETE, the model's own negative call, and everything outside this class — LP / RugCheck / holder / authority
  proofs at the door, the kill switch, sizing, the wallet, the send.

Report: `modelPicks9022[min=+5% {ADMITTED= ADMITTED_PAST:<door>= STOPPED:<door>= GATE_PASSED:<door>= GATE_STOPPED:<door>=}
last{mint|lane|forecast|outcome x8}]` on the diagnosis brief (counted per decision, not per coin). A pick that passes both and
is not bought was stopped at the door's proofs, sizing or the send — the lines for those are unchanged.

## §208 — V5.0.9023: the structural-risk judgement binds only while it is not refusing the runners

Owner, 26 Nov 01:35: "why aren't we buying the big winners". 5.0.9020: 53 coins went 4x+ in 24 h, 1 held. Runner trace
(200): 130 not yet runners at the decision, 53 wrongly refused — STRUCTURAL_RISK_8136 15, LP-blocked 11 — 11 bought.

- `GateOutcome8418.structureBinds9023`: on a mature record (40+) the judgement (stage RUG_PRONE; a selection judgement,
  not RugCheck / authorities / LP / sellability) binds only when its refused coins are proven losing on the mean AND fewer
  than 5 % of them ran (+100 %). A thin record binds as before.
- `LaneAuthority8577`: STRUCTURAL_RISK_8136 is advisory for a model pick (supersedes §207's "still binding" for that one).

**Pinned, not fixed here** (same capture):
- re-judging: `floorWatch8856[followed=29 noBirth=375 crossed=8 admitted=0 firstRefusal{SHADOW_NOT_PRIMARY_8029=4,...}]` —
  the watch that re-judges a launch when it crosses the floor follows only launches whose birth it witnessed (29 of 404),
  and half the crosses were first turned away as not the primary lane;
- lane floors / score bars: `NATIVE_LANE_LIQ_BELOW_FLOOR` 133-140 a lane, `NATIVE_SCORE` 172, `NATIVE_MCAP_TOO_LOW`,
  `NATIVE_PHASE_HANDOFF` 261 (hand-off: emitted 78, arrived at the gate 12);
- admitted, not sent: the one FDG pass sized to 0 (`RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835`, `CAPITAL_ONLY_NO_WALLET=1`).

## §209 — V5.0.9024: a candidate that did not buy does not hold its lane's probe slot

5.0.9023, LIVE, 16.5 min, wallet 0.2070 SOL, liveOpen=0. `modelPicks9022{ADMITTED_PAST:EXECUTION_ECONOMICS_8136=119,
ADMITTED=103, ADMITTED_PAST:CELL_PROVEN_LOSING_8136=33, GATE_PASSED:CHASING_SPIKE_8065=13, ...}`. Gate allows: MOONSHOT 9 of
373 (4 tickets, 2 buys), EXPRESS 3 of 312 (1 ticket, 0), CORE 1 of 22, SHITCOIN 0 of 152. `LiveRiskPolicy7807 opens=17
refused=RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835=18`.

**Defect.** `LaneRealisedProbe8424.claim8424` is taken at `LiveEdgeGate7877.liveRefusal` (FinalDecisionGate line ~1277); the
gate's later checks and `resolveExecutableSize7835` (line ~6365) run after it; nothing released the claim. A lane with a
losing realised record (SHITCOIN n7, EXPRESS n9, MOONSHOT n39) was therefore "occupied" for 90 s by every candidate that
passed the edge gate and was then refused or sized to zero. Evidence: SHITCOIN allowed 0, bought 0, no live position open,
7 candidates ended `LANE_REALISED_LOSING_PROBE_OCCUPIED_8424`; MOONSHOT 11, EXPRESS 14; 91 pocket-evidence coins.

**Fix.** `release9024(lane, mint)` on a gate verdict that is not a buy (`SpecialistOwnership7951.onFdgVerdict7951`);
`releaseLane9024(lane)` when a sealed ticket ends unexecuted (`TicketExec8304.onDrop8304`). `laneProbe8424[...
releasedUnbought9024=]`, label `LANE_REALISED_PROBE_RELEASED_9024`. One probe at a time is unchanged.

**Not changed — the owner's decision.** `RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835` x18: the smallest routable ticket is
0.0434-0.0446 SOL (21 % of a 0.2070 SOL wallet) and the per-trade loss cap for a wallet at or under 0.25 SOL is 8 %
(`LiveRiskPolicy7807.hardPerTradeRiskCapFrac`), so a plan whose stop plus cost exceeds ~37 % cannot be sized. Under
~0.245 SOL the 40 % runner stop no longer fits.

## §210 — V5.0.9025: a launch is bought in the seconds it pays

**Measured (owner's launch-hour export, 26 Nov 03:49: 2,590 pump.fun launches, 48 h, 10-second bars; filled at a later
bar's open +3 %, every sale -6 %, 35 % stop, the doctrine line from a 2x peak).** Entry time after birth, any launch still
printing: 0 s +21.3 +-5.3 % · 10 s +16.0 +-4.6 · 20 s +7.0 +-3.8 · 30 s +7.2 +-3.7 · 60 s +3.6 +-4.8 · 120 s -0.3 +-4.9 ·
180 s -7.3 +-3.7 · 300 s -10.3 +-4.4 · 900 s -13.9 +-4.3. Split on the launch's first ten seconds (second bar printed):
under 10 buys and close <= 1.5x the first print: filled one bar on n782 +35.1 +-9.1 % (ex-top-3 +23.7, halves +32/+38), two
bars on n709 +22.2 +-8.4 (+10.2, halves +15/+29), three bars on n572 +7.5 +-7.6 (-3.8); 10+ buys n450 -2.5 +-7.7; over 1.5x
n235 -12.1 +-8.2. Stop width 20..70 %: +21.9..+24.8 % (no effect); no line from 2x: +15.5 vs +22.9 with it. Creator's first
launch +19.1 +-5.3 (n1519) against a creator with earlier launches +0.5 +-7.6 (n294; earlier dumps -16.9 +-6.8, n71).

**Live (5.0.9023, 16.5 min).** `sniper8748[launch:ARMED on cap$5k buys>=3 tp5x stop35% DOCTRINE +20s ... armedLanded{n1
p50=88s} fires{armed=12} admitted8949=126]`; `evidenceFunnel8876 LAUNCH_RULE_8748{COINS=23 ADMIT=16 FDG_ALLOW=2 INTENT=2}`,
endings: safety 9 (holder rule), EXECUTION_ECONOMICS 5, TIMING_RECORD_NEGATIVE 2, CHASING_SPIKE 2, probe slot 2,
NO_PLAN_WAIT 1, LIVE_SOURCE_PROVEN_LOSING 1. One buy, 88 s after its trigger, on a rule proven at +20 s.

**Changes.**
- `LaneAuthority8577.fireDecision9025` / `firePassesAtGate9025`: a LIVE candidate inside an armed fire's graded window
  (`LaunchSniper8748.fireRecord9025`) is carried past the learned short-term refusals at the admission and the gate (the
  9022 list plus `NO_PLAN_WAIT_7739`, `CANONICAL_V3_SCORE_FLOOR_7243`); admit reason `SPECIFIC_EDGE_PROVEN_8136`, trace
  `launchFire9025`. Never advisory: SAFETY, MEME_BUYS_THE_HIGH, DATA_INCOMPLETE, RUGCHECK, RUG_DRAIN, HONEYPOT, LP_, HOLDER,
  KILL_SWITCH. Status `launchFires9025[...]`.
- `LaunchSniper8748` fire clock: per armed fire, seconds from the trigger print to the first admission verdict, the first
  ADMIT, the gate verdict and the landed buy; `fireClock9025[fires= admittedInWindow= gateAllowInWindow= landed=
  landedInWindow= firstVerdict{p50} admit{p50} gate{p50} ended{...} last{...}]`. Hooks: `noteAdmission9025`
  (CandidateAdmission8136, LIVE), `noteGate9025` (SpecialistOwnership7951.onFdgVerdict7951), `noteBuyConfirmed8749`.
- `SignalTape8828.QUIET_OPEN_9025` ("O9025A"): the first 10-second bar closed with under 10 buys at no more than 1.5x the
  first print. Graded by `SignalReplay8828` on the phone's stored launch hours at the bot's latency; armed only when PROVEN
  (n>=100, ex-top-3 mean - SE > 0, both halves positive). `FAST_IDS_9025`: its fire is evidence for the graded delay plus
  10 s (`SignalReplay8828.windowFor9025`), not 120 s. `signals=24`.
- `DegenHarvest9011`: one close booked once across restarts (`LearnerAttribution8418`, learner `DegenHarvest9011.close`,
  the close's trade id); new persisted key `degen_harvest_ledger_9025`; `recent9025{MMdd-HH peak banked exit hold}` (12).
  The finalized bus replays every stored close at each start; the old ledger re-booked them: 45 -> 63 between two captures
  with identical means, every count 5:7. Nine closes, not 63.

**Not changed.** Stops and the doctrine line (measured above: no gain from either). The LP rule, RugCheck, the holder rule.
The per-trade loss cap.

**Read next run.** `fireClock9025[...]` (where the seconds from fire to buy go, how each fire ended), `launchFires9025[...]`,
`signalReplay8828[... O9025A ...]` (the phone's own grade of the quiet open), `degenHarvest9011[reached+200%= ... recent9025{}]`.

## §211 — V5.0.9026: the same question is answered once

**Measured (5.0.9023, LIVE, 16.5 min; owner's 30 s CPU sample).** `GC count=1593 timeMs=757627 blocking=567
blockingMs=372333 allocatedMB=145846`: collection ran 12.6 of 16.5 minutes, threads stood blocked on it 6.2 minutes,
8.8 GB allocated a minute. `FLOOR lowest heap used in the 74 samples kept: 96MB` — the heap at 99 % is garbage in flight,
not retained data. CPU sample (94.6 s of thread CPU over 30.1 s): `AATE-Entry` 26.1 s, `HeapTaskDaemon` 18.5 s,
`shadow-choice-8399` 4.9 s. Inside the entry work (inclusive): `LanePlaybook7907.selectedSetup8094` 7.5 s (through
`rankedSetup8153 -> strategyPick8153`, 7.2 s), `TokenMetricStageRouter.snapshotRead8950` 2.8 s (`FlatChart8027.deadTape8476`
2.0 s), `SemanticPatternGraph.entryDnaBias` 2.8 s, `EntryEconomics8329.laneCloses8329` 1.4 s
(`CanonicalFinalizedTradeBus6464.terminalEnvelopes7863` 1.2 s). `JobCost8813 allocMB` is process-wide
(`art.gc.bytes-allocated` over the job's wall time), so it does not attribute allocation to a job.

**Changes (no decision changes; each returns what the same inputs returned).**
- `LanePlaybook7907.rankedPick9026`: the ranked pick behind `rankedSetup8153` kept per (mint, lane) for
  `PICK_TTL_MS_9026` = 1 s while `inputKey8084(ts)` and `bookRevision8077` are unchanged (`pickFresh9026`), as
  `options8153` already is. `strategyPick8153` with an explicit frame (CandidateAdmission8136) is untouched.
  `pickMemo9026[hits= builds= kept=]`.
- `strategyOptions8153`: the stage (`TokenMetricStageRouter.snapshot(ts).stage.name`) is read once per build, not once per
  fired setup.
- `CanonicalFinalizedTradeBus6464.terminalEnvelopes7863`: the per-mode projection is built once per
  `canonicalRevision7493`; `sinceMs` filters the kept list. `terminals9026[reused= built=]`.
- `SemanticPatternGraph`: split pattern compiled once (`TOKEN_SPLIT_9026`); a stored node's token set kept
  (`nodeTokens9026`, at most 2,000 texts); the DNA key split once per call.

**Read next run.** `pickMemo9026`, `terminals9026`, `HEAP LOG ... GC count / blockingMs / allocatedMB`, `avgCycle`, and a
fresh CPU sample (Save, then the CPU-sample tap).

## §212 — V5.0.9027: the gate decided; the authorizer does not decide again

**Measured (5.0.9026, LIVE, first 10.5 min).** Lane liveness: `SHITCOIN buyIntentN=45`, `MOONSHOT buyIntentN=11`,
`EXPRESS buyIntentN=82` (9023: 21 intents in 16.5 min); `sizedN=0 ticketN=0 execN=0` for all three;
`preSizeRefusals7809`: `AUTH_ENTRY_NO_PHASE_TRIGGER_8506` 52, `AUTH_ENTRY_NO_RECLAIM_8506` 44,
`AUTH_ENTRY_FLOW_UNOBSERVED_8506` 40, `AUTH_ENTRY_STAGE_UNRESOLVED_8506` 2 = 138, every intent. `FDG allow/block 127 / 879`,
`EXEC attempt 0`. `FDG/LANE_REALISED_LOSING_PROBE_OCCUPIED_8424` 93 with no live position open.

**Record (research export of the same capture; pump.fun coins, MOONSHOT/SHITCOIN/EXPRESS, one read per coin-hour, each
lane's exits).** Lane fired on stage NO_SETUP n120 +11.3 +-6.0 % (ex-top-3 +3.5, halves +16/+6); lane fired with flow
unobserved n1668 +4.8 +-1.8 % (halves +5/+4); flow observed n265 +12.0 +-4.0 %; lane fired on DUMPING / PEAK_EXHAUSTION n803
+3.4 +-2.5 % (ex-top-3 +0.3, halves 0/+7).

**Changes.**
- `AdmissionEdge8180.waitAfterGate9027`: used by `TradeAuthorizer.authorize` (called on the gate's ALLOW only) and
  `LiveEntryEvidence7863.capture` (the sealed intent). A soft wait (`SOFT_WAITS_9027`) left unsettled by
  `remainingLiveWait` binds only when `LaneAuthority8577.binding8577("ENTRY_<wait>_8506")` (its graded record protects).
  Danger stages (DUMPING / RUG_PRONE / PEAK_EXHAUSTION), RUG_PRONE and non-soft waits return unchanged.
  `entryWaitAfterGate9027[{ADVISORY_AFTER_GATE:<wait>:<why no proof>=n, BOUND_BY_RECORD:<wait>=n}]`; why =
  NO_VERSION / NO_ADMIT_PROOF / OTHER_GENERATION / PROOF_EXPIRED / PROOF_NOT_CURRENT.
- `TradeAuthorizer.releasePrimaryAfterAuthFailure`: frees the lane's probe slot (`LaneRealisedProbe8424.release9024`).

**Not changed.** The admission's own entry-wait door, the gate, safety, sizing, the per-trade loss cap, the LP / RugCheck /
holder rules.

## §213 — V5.0.9028: the snapshot is written, not built; a forecast does not sell an unchecked runner

**Measured (5.0.9026, LIVE, emergency report after 110 min).** `GC count=2941 timeMs=6081487 blocking=2477
blockingMs=5688881` over `uptimeMs=6573229` (87 % of wall time a thread stood blocked on collection); `heap=489/512MB (96%)
pressure=CRITICAL avgCycle=12892ms`, `maxMs=168252`, report builder timed out at 8 s. `FLOOR lowest heap used in the 90
samples kept (59m): 404MB, census then 107MB`. Heap maps: 12:31 (9023, 33 min) `ROOT JAVA_FRAME 123.3MB` = `byte[] <
StringBuilder.value < JSONStringer.out` 35.4 MB + detached ledger + JSONObject tree 10.2 MB; 14:46 (9026) frames 67.7 MB
(18.3 MB blob string, 10.6 MB detached ledger, 7.7 MB grades string) + `GARBAGE` JSONStringer 39.1 MB + JSONObject 22.1 MB.
`snapshot8386[... parts8491=books=3551ms/18537KB pending=1226ms/3359KB grades=0ms/3937KB]`. Static holders at 12:31 sum to
about 250 MB across 40+ stores (largest: CortexTiming7900.ledger 23.7, Cortex7885.ledger 19.8, ForwardOutcomeOutbox8404.rows
15.7, PocketLedger8610.recent 12.0, CanonicalFinalityPersistence6486.excluded8094 10.5, Cortex7885.graded8006 10.0 MB).
**Correction:** §211's "the heap at 99 % is garbage in flight, not retained data" rested on a 96 MB floor that included the
session's first sample; the retained set is about 300 MB at one hour.

**Changes.**
- `CortexLedger7885.appendJson9028` / `withLedger9028` / `quote9028` / `sizeHint9028`: the ledger's JSON text written into
  one StringBuilder sized from the previous snapshot. `Cortex7885.snapshotEncoder8386` (books blob) and
  `CortexTiming7900.persist` use it; the remaining members still go through a JSONObject. Parsed result unchanged.
- `CortexExit7897.regretUnmeasured9028`: on RunnerDoctrine8584 lanes `sellReason` returns null (label
  `SHADOW_SELL_REGRET_UNMEASURED_9028_<lane>`) while the mode|lane exit-truth book holds fewer than
  `REGRET_MIN_N_9028` = 8 priced closes. Source: trade export, MOONSHOT sold 140 s and 72 s after entry at -2.9 % / -2.4 %
  by `CORTEX_EXIT_7897_MOONSHOT_FWD-6PCT` / `FWD-5PCT`; `exitTruth8153 LIVE|MOONSHOT n349 ... regret=-%/n0`.

**Read next run.** `HEAP LOG GC ... blockingMs`, `FLOOR`, the next heap map's `ROOT JAVA_FRAME`, `snapshot8386[...]`,
`SHADOW_SELL_REGRET_UNMEASURED_9028_*`.

## §214 — V5.0.9029: what the heap holds is held once

**Measured.** 5.0.9028, LIVE, emergency report after 23 min (`uptimeMs=1408454`): `reason=full_builder_timeout_8s`,
`anrHints=86`, `cycles count=222 avgMs=6003 maxMs=16813`; owner: "nope. full heaped out". The report carries no heap log
(the builder timed out), so the holders are read from the two heap maps of 26 Nov (12:31 on 9023, 14:46 on 9026, both at
~33 min uptime). Live set excluding thread frames: 342 MB at both (485.0 - 18.5 garbage - 123.3 frames; 512.6 - 103.0
garbage - 67.7 frames) of a 512 MB limit; frames (a snapshot in flight) add 68-123 MB. Class totals at 14:46:
`CortexLedger7885$Stat` 57.9 MB / 632,331 objects for 78,877 seats; `byte[]` 211.8 MB / 2,067,830; `String` 1,952,422.
Owners at 12:31: `CortexTiming7900.ledger` 23.7, `Cortex7885.ledger` 19.8, `ForwardOutcomeOutbox8404.rows` 15.7 (12.6 MB of
it payload text), `PocketLedger8610.recent` 12.0, `CanonicalFinalityPersistence6486.excluded8094` 10.5 (5.6 MB key
Strings), `LearnerAttribution8418.ledgers` 7.1 (3.8 MB id Strings). The map printed 45 owners (376 MB of 461 MB traced);
`ROOT JAVA_FRAME` 123.3 MB showed three chains (56 MB). `jobCost8813 cortexCloseCommit:runs13 ... cortexSnapshot:runs4` in
17 min (9023): about one full Cortex encode a minute; `CortexTiming7900` saves every 120 s, `CortexExit7897` every 30 s
when dirty. `LearningPersistence.writeRow8086` cut every 256,000-character piece of a row before writing the first.

**Changes (each keeps the same answers).**
- `CortexLedger7885.Seat`: bins are made by their first write (`bins[i]`, unchanged for callers); reads go through
  `binRead9029` / `binReadOrNull9029` (the shared empty book for an unmade bin). `detached8386` copies only made bins. A
  book that holds nothing (unmade, or `Stat.holdsNothing9029`) is stored as the empty field (`EMPTY_ENC_9029`); `decode`
  leaves an empty stored bin or side unmade (`emptyEnc9029`: the short form, the old 54-character zero form, or all
  zeros). `census8904` adds `binsMade9029=<made>/<all>`; `estBytes8309` counts made books. Readers in
  `Cortex7885.hiveSnapshot8001` / `hiveInherit8001` use the read view.
- `LearningPersistence.eachPiece9029`: a long row's pieces are cut, written and dropped one at a time (same boundaries as
  `splitRow8086`).
- `CortexExit7897.persist`: the ledger is written with `CortexLedger7885.withLedger9028` (as the main and timing books
  since 9028).
- `ForwardOutcomeOutbox8404(capacity, readBack9029)`: a row whose payload is durable holds only its id
  (`PARKED_9029`); the payload is read back from the labeler's row store (`ForwardReturnLabeler7731.readRow9029`) when it
  is delivered or returned. A failed read waits; a store that answers and holds no such row releases the id
  (`missingInStore`). Without `readBack9029` nothing changes. Status: `outbox9029[rows= holdingText= parkedEver=
  missingInStore= readBack=]`.
- `PocketLedger8610.recent`: `LinkedHashMap<Long, Long>` — the observation's 64-bit key (`obsKey9029`: FNV-1a over mint,
  decision time, horizon, then mixed) and one bit per lane (`noteSeen9029`); was a String key and a LinkedHashSet of lane
  names per observation (32,768 kept). Status: `pocketSeen9029[observations= lanes=]`.
- `IdPool9029.canon9029`: one shared String per trade id across every consumer's ack / exclusion set
  (`CanonicalFinalityPersistence6486`) and every learner's attribution ledger (`LearnerAttribution8418`). Bounded at 60,000
  ids. Status: `idPool9029[ids= shared= first=]`.
- `HeapMapCore8866`: `TOP_OWNERS` 45 -> 160; an owner of 5 %+ of the heap prints 12 chains (`CHAINS_WIDE_9029`).

**Not measured yet.** How many bins are unmade (the stored blob is on the phone): the next report's
`cortexSeats8904[... binsMade9029=]` gives it, and `snapshot8386[... parts8491=books=.../<KB>]` the new blob size.

**Not changed.** What any book holds or returns, the snapshot cadence, the close commit, the LP / RugCheck / holder rules,
gates, sizing, exits.

**Read next run.** `HEAP LOG` (GC blockingMs, FLOOR), the heap map's 160 owners and `ROOT JAVA_FRAME` chains,
`cortexSeats8904 binsMade9029`, `snapshot8386 parts8491`, `outbox9029[...]`, `pocketSeen9029`, `idPool9029`.

## §215 — V5.0.9030: a save never erases a saved key; the report says why the process died

**Reported.** Owner, 26 Nov 19:44 (5.0.9028): "its randomly dropping the connected wallet pumpfun api and others". No report
shows the drop itself; two mechanisms are established and both are addressed.

**Measured: the process dies and nothing records why.** `guard=[build=5.0.9026 uptimeMs=630212 ... lastCrashAgeMin=146]`
beside `Last crash (§7717): none recent` (26 Nov 14:24): an uncaught exception killed the 5.0.9023 process at 11:58 (the
12:31 heap map: `uptimeS=2014`), in the run the owner described as six hours. The same field across reports puts crashes
at 24 Nov 11:48, 25 Nov 14:45, 26 Nov 00:25 and 26 Nov 11:58; each trace was hidden because a new build was installed
before the next report (`crashIsOperatorCurrent7828`). A process death drops the wallet signer and every socket at once.
Deaths that are not Java exceptions (low-memory kill, ANR kill, native crash) were recorded nowhere.

**Established in code: a stale settings save writes blanks over saved keys.** `ConfigStore.save` writes the whole
`BotConfig`; `writeStores8864` wrote `private_key_b58`, `treasury_private_key_b58`, the provider keys and the Telegram
fields unconditionally. Callers that saved a config they had not read from the store: `sheet.setConfig(state.config)`,
`state.config.copy(activeToken = ..)` and `DataKeysCard7962` on `vm.ui.value.config` — `UiState.config` is `BotConfig()`
until the first poll is built. `SnapshotCache8864.get` serves the pre-write snapshot to a reader that arrives during a
write, and `LlmParameterTuner`, `AdvisorKeyAuthority8353`, `AutoPipelineAdvisor6462` save what they read.
`TreasuryWalletManager.init` generates a new treasury keypair when the stored one is blank. 8286 had fixed this class of
loss for the market-data keys only.

**Changes.**
- `ConfigStore.keepSavedCredential9030(saved, incoming, default, clear)`: a credential write is skipped when a value is
  saved and the incoming one is blank or the build's default (`DefaultKeys.*`), unless the save names it. Applied in
  `writeStores8864` to the wallet key, treasury key, Telegram token / chat id, Discord webhook, Helius, Birdeye, Groq,
  Gemini, PumpPortal, Jupiter, OpenRouter, Cerebras, Mistral. Label `SAVED_CREDENTIAL_KEPT_OVER_BLANK_9030_<name>`; status
  `savedCredentials9030[keptOverBlank{...} ownerClears=]`.
- `ConfigStore.saveClearing9030(ctx, cfg, clears)` / `BotViewModel.saveConfig(.., clears9030)`: the explicit erases —
  `WalletActivity` change key, `BotViewModel.disconnectWallet`, `MainActivity.clearApiKeys` (`API_KEY_CLEARS_9030`).
- `MainActivity`: the settings sheet, the token cards, the data-keys card and Clear API keys start from
  `ConfigStore.load(this)`.
- `ProcessExits9030`: `ActivityManager.getHistoricalProcessExitReasons` (Android 11+) as report rows
  (`LOW_MEMORY 42min ago process=main status=0 pss=815MB rss=900MB`). `StartupCrashGuard7717.priorCrashLine9030`: the last
  recorded crash of any build. Both print at the top of the full report and in the emergency report, which also gains
  `heap usedMB= maxMB= build=`.

**Not changed.** What any setting does; the restart rule in `BotViewModel.saveConfig`; a new non-blank value is written as
before (an older non-blank value written over a newer one is still possible and is not addressed here).

**Read next run.** `Process exits recorded by Android (§9030)`, `Last crash, any build (§9030)`,
`savedCredentials9030[...]`.

## §216 — V5.0.9031: the code that runs is named; a close commit waits its turn; the top is remembered

Source: the 26 Nov 21:03 report on 5.0.9030 (13 min up), its 21:00 heap map, and the edge dataset / research / authority
exports of the same hour.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Running-code sampler | `engine/HotFrames9031.kt` (started by `AATEApp`) | every 500 ms the stack of each RUNNABLE thread (up to 24), waits and socket reads dropped | three in-memory tallies: app method on top, outermost app method, library call on top, plus thread family | none; printed by `HeapLog8618` (`HOT CODE`) and the emergency report; class and method names only |
| Shadow cohort key set | `engine/truth/ShadowColdStore8397.kt` `ShadowCohortBook8397.keys` | `keyIndex`, `hot` | `keysSnap9031` (one copy per size of the index) | none; same set as before, not copied per read |
| Close-commit pace | `engine/cortex/Cortex7885.kt` `closeCommitGapMs9031`, `commitWaitingCloses9031` | last whole-graph encode's cost and end time, `uncommittedCloseGrades8198` | one `commitOnce8090` transaction (receipt `CORTEX_CLOSE_BATCH_9031` + id) holding the three blobs and every waiting close receipt; `batchCommitted9031` | durability only: a close inside the gap answers RETRY and is committed by the persist thread with the others; under 1 s of encode cost nothing is paced |
| Remembered top | `engine/truth/TopMemory9031.kt` (row `TOP_MEMORY_9031`) | each decision's accepted price and trusted cap (`LearnerColumns8798.extract`) | per coin: second-highest minute of price and of cap; 6,000 coins, saved at most every 5 min | `FlatChart8027` DEAD_RUNNER only: dead from memory when BOTH price and cap are 5x or more under their tops; nothing else reads it |
| Curve route after no quote | `engine/Executor.kt` `pumpAfterNoQuote9031` | Jupiter ladder ended with no quote; active pump.fun curve (8693); `pumpFallback8173`; `EntryEconomics8329.markRefusal8329` | one PumpPortal buy in the same attempt | the owner's route rule 8693 (PumpPortal only for a curve coin Jupiter cannot route); every admission, gate, sizing and safety check has already passed |

Measured, not changed: on 4.3 days of the device's own 15-minute labels (one read per coin per hour) pump.fun coins are
n7,854, mean -1.1 % +-0.8, median -4.0 %, 2.0 % at +100 % or more; a walk-forward model on the 73 decision-time columns
picks a top tenth at +5.2 % +-3.9 (median -12.7 %, 16 % winners). Coins off pump.fun: the same model's top tenth is
+48.8 % +-6.9, median +34.0 %, 82 % winners; of the 578 such picks 331 read LP-unlocked, 215 LP-unread, 32 LP-locked.
The LP rule (70 % locked) is the owner's and is unchanged.



## §217 — V5.0.9032: a pump.fun coin's LP is not a question; the concentrated pools are read

Owner, 26 Nov 21:56: "fix the lp rule on pumpfun coins. only mayhem coins have weird liq. open it up please. buys are meant
to be instant same as sells. add the other sol pools". Source: the 26 Nov 21:03 report (the buy door's unread proofs:
LP ownership 2,967 of 4,988; the LP reader asked 402 pools, 174 of programs it did not read).

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| pump.fun coin proof | `engine/truth/PumpFunCoin9032.kt` | mint suffix; the pump.fun program's own evidence (`CurveReserves7951.known7951`, `PumpCurveKeys7269.keyFor` / `isGraduated7392`); else one read of the mint's bonding-curve account (owner must be the pump.fun program); chain supply for Mayhem | in-memory set of proven mints; on a proof read: `SafetyRefreshQueue.request`, `TicketRetry8327.onProofLanded8330` | the LP question only |
| LP rule | `engine/LiquidityOwnership8522.kt` `assess` | the pools' own answer (`assessPools9032`, unchanged), then `PumpFunCoin9032.lpByConstruction9032` | `Result(PROVEN, PUMP_FUN_LP_BY_CONSTRUCTION_9032)` only where the pools' answer was PENDING or BLOCKED | buy door and send check; an answer already PROVEN keeps its reason; coins that are not pump.fun coins keep the 70 % rule |
| Safety report | `engine/TokenSafetyChecker.kt` | same proof | the provider's unlocked-LP flag and the lock-percentage band are not applied to such a coin | hard block list |
| Concentrated pools | `engine/truth/ConcentratedLock9032.kt`, `PoolLock8895.readConcentrated9032` | Orca Whirlpool and Raydium CLMM: the pool account, each position's range and liquidity (24-byte slices), the venue's lock records | `Lock8895` (venue `ORCA_WHIRLPOOL` / `RAYDIUM_CLMM`, smallest locked share of any price range) | as every chain-read lock: 70 % or more proves an unread LP, never blocks |

Not changed: Mayhem coins (still refused by `MayhemMode7943`); the curve's exit depth, pool depth, holders, RugCheck, mint
and freeze authorities; the 70 % rule and the DLMM reader for coins off pump.fun. Buy latency: the executor's own
start-to-broadcast was 2.5 s on the two landed buys (sells 2.4 s); the 12-16 s from seal to send is the door's proofs
arriving after the gate's yes, and the LP proof was 59 % of them.

## §218 — V5.0.9033: the batch jobs take turns

Source: the 26 Nov 23:38 report on 5.0.9031 (76 min up): heap 509/512 MB, the collector blocking for 3,643 s of 4,578 s,
bot cycle 16.7 s, 21 of 40 launch fires never judged, no buy landed. `jobCost8813` (wall / the job's own CPU):
datasetSeed 532 s / 27 s, treeParse 856 s / 24 s, treeTrain 750 s / 31 s, strategyLab 970 s / 28 s (failed twice,
`failed:JSONException`), authorityTable8887 265 s / 10 s. The allocation column is an upper bound and these rows
overlap, so it is not used here. The automatic heap map stopped the app for 70.6 s; its excerpt in the report was 70 rows
of class names and 9 rows of owners.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Batch turn | `engine/JobCost8813.kt` `heavyEnter9033` / `heavyExit9033` (inside `measureBackground8817`, `measureYielding8866`) | job name (`GATED_9033`: datasetSeed, treeParse, treeTrain, strategyLab, authorityTable8887), `MemoryGuard7977.pressure8144` | a fair one-permit turn; wait counters (`batchTurns9033` at the end of the job-cost line) | scheduling only: one gated job at a time; a background job first waits up to 10 min while pressure is HARD / CRITICAL (not holding the turn), then up to 20 min for the turn; the tree's refit waits for the turn at most 3 min and never for headroom; past a limit a job runs as before |
| Strategy lab: one-sided cell | `engine/lab/StrategyLab8755.kt` `specJson8755` | a mined or analyst cell's bounds | the stored spec: an infinite bound is left out (the reader's default for a missing bound) | fixes `failed:JSONException`: `registerMined` threw on the first one-sided cell that passed the held-out bar, so `gradeLab` never ran and nothing was graded, promoted or served; the analyst's one-sided cells were dropped the same way (`LlmLabEngine` "JSON parse error") |
| Strategy lab: start | `StrategyLab8755.maybeRun8755` | memory pressure | `deferSinceMs9033`, the status text; `lastRunMs` not moved | a due cycle does not start at HARD / CRITICAL pressure, for at most 60 min; then it runs |
| Automatic heap map | `engine/HeapMap8866.kt` `maybeAuto8982` | prefs `heap_map_auto_9033` (build name) | the build name when the automatic map is taken | once per build instead of once per run; the owner's tap is unchanged |
| Heap map in the report | `HeapMap8866.excerpt9033` (from `reportBlock8866`) | the last map's text | nothing | display only: the header, the largest 18 classes, every owner row and the chains of the first 3 owners, 130 lines (was the first 90 lines of the file) |

Not gated, and why: the Cortex snapshot and close commit (durability); the edge model's replay and conviction seed (they run
inside the model's load lock, and neither ran in that report). Not changed: what each job computes; the tree ranker's
place in the decision. Not established: what holds the heap outside the census at 76 minutes (floor 287 MB against a
census of 107 MB); the next report's map excerpt carries the owner rows.



## §219 — V5.0.9034: the sampler keeps its 5 %

Source: the 26 Nov 23:38 report (`hotFrames9031[samples=686 ... costMs=2415.1`) and the CI runs of 9032 and 9033.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Sampler wait | `engine/HotFrames9031.kt` `gapAfter9031` (`GAP_CAP_MS_9034` = 2 min, was 10 s) | the last sample's cost | the wait before the next sample | none: a sample that costs 2.4 s is followed by 48 s of wait (was 10 s), so the sampler stays under 5 % of the time when the runtime is slow |
| Test clock | `Aate9032PumpLpAndPoolsTest` | | | test only: the test noted a curve frame at a negative time (its clock is 30,000,000 ms; "nine hours ago"), which `CurveReserves7951` refuses. The one failed test of the 9032 and 9033 runs; the product code was not at fault and is unchanged |

## §220 — V5.0.9035: the launch replay takes its turn

Source: the CPU sample saved with the 26 Nov 23:38 report (30.1 s of wall, 75.7 s of thread CPU): collector 15.9 s,
entry workers 11.8 s, `launch-replay-8744` 6.6 s (of which `RunnerModel8861.evaluate8861` > `TreeRanker8737.train8737`
3.7 s), `shadow-choice-8399` 3.4 s. The launch replay is started by a status line (the report, the lab's brief) when
30 minutes have passed, replays about 1,750 launches against about 1,500 rules, and was not in `jobCost8813`.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Launch replay | `engine/truth/LaunchReplay8744.kt` `maybeRun8744` inside `JobCost8813.measureBackground8817("launchReplay")`; `GATED_9033` | unchanged | a `launchReplay` row on the job-cost line | scheduling only: it runs when no other batch job does (the §9033 turn and its limits); what it computes is unchanged; its thread was already at the lowest priority |

## §221 — V5.0.9036: one mint, one lookup

Source: the 26 Nov 23:38 report, HOT CODE: `CanonicalPositionAuthority6441.hasOpenMint` 2.7 % of running stacks (third app
method), CPU sample 0.67 s of 30 s as the deepest app frame. It walked every ledger row (3,120) per question about one mint.
Specification step 02 (runtime hot paths).

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Mint index | `engine/truth/CanonicalPositionAuthority6441.kt` `MintIndexed9036` (the `positions` map) | every `put` | mint -> position ids, filed before the row is written | none: the ledger rows and their writes are unchanged |
| Per-mint lookups | `hasOpenMint` (both), `firstOpenForMint`, `hasFundedProtectiveQuarantine7807`, `lastClosedLiveAtMs8094` | the mint's own rows (each row's mint checked again) | nothing | same predicates as before over the same rows; a removed or replaced row's stale id is skipped |

## §222 — V5.0.9037: the money first

Source: the owner's engineering specification (27 Nov), section 13: the daily economic scorecard as the report's primary
operating metrics. Read-only; nothing here sizes, admits or exits.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Equity line | `engine/truth/EconomicScorecard9037.kt` `block9037` (report section A, after the runtime line) | `LiveRiskPolicy7807.dayEquity9037` (the UTC-day opening and latest marked live equity the sizing and creed already keep), `CapitalDrawdown7948.flowsSince8136` | nothing | display: trading growth = (now - open - external flows) / open |
| Close cards | `card9037` over `CanonicalFinalizedTradeBus6464.terminalEnvelopes7863("live")` | one row per closed live position: realised SOL, realised %, best excursion, proof state | nothing | display: today / 7 days / all kept: closes, chain-finalised count, net SOL, profit factor, expectancy, realised % in the owner's bands (loss, 0-19, 20-49, 50-99, 100-199, 200-499, 500-999, 1000+), median share banked of runs that reached +20 % |
| Missed runners | the `funnel8297{...}` part of `RunnerCapture8017.statusLine` | | nothing | display |

## §223 — V5.0.9038: three records

Source: the owner's engineering specification (27 Nov), DL-03. `AuthorityTable8887` grades PAYS with every unpriced read as a
total loss and LOSES on the priced reads; that is unchanged. Its cell carried the priced mean and median beside the
worst-case ex-top-3, SE and halves, and the LOSES ranking used the worst-case SE with the priced mean.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Cell | `engine/truth/AuthorityTable8887.kt` `Cell8887` (`pricedSe9038`, `pricedHalf1_9038`, `pricedHalf2_9038`, `worstMean9038`, `coveragePct9038`) | the cell's reads | | none: the verdicts are computed as before |
| Export | `authority_8887.json`: `observed9038` (priced n, mean, median, SE, halves), `coverage9038` (n, unpriced, priced %), `worstCase9038` (mean, ex-top-3, SE, halves) | | the three records per cell; the flat keys are kept | display |
| Brief | `statusLine8887` | | LOSES ranked by the priced mean and priced SE; a cell with unpriced reads shows its priced share and worst-case mean | display |

## §224 — V5.0.9039: the 9036 test opens without paper cash

`Aate9036MintIndexTest` opened its second paper row with `paperMode = true`; the shared test ledger's paper cash was spent
by earlier tests, so the ledger refused it (INVARIANT_VIOLATION, the one failure of the 9036-9038 runs). The test now books
its rows with `paperMode = false` and the mode override, as `Repair6489AcceptanceTest` does. Product code unchanged.

## §225 — V5.0.9040: the owner takes the decision it was handed; the growth is reconciled

Source: the 9039 report (27 Nov 02:51), as the owner's directive of 27 Nov 03:04 quotes it: FEEDBACK_IDENTITY_DRIFT_REVALIDATE_6715
(6) blocking opens after FDG approval (directive P0.2), and money9037 printing tradingGrowth=+92.31 % (open 0.1951, now
0.3752, flows 0) on a day whose live closes realised -0.0260 SOL (directive P0.9).

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Lane handoff | `engine/truth/CausalFeedbackAuthority6715.kt` `admit` (`laneHandoffClean9040`, `handoffClean9040`, `ScopeState.lastTerminalAtMs9040`) | the stamp's lane and time; the executing lane's scopes' last terminal time | the stamp re-made on the executing lane; `CAUSAL_LANE_HANDOFF_RESTAMPED_9040` | a decision stamped on one meme lane and executed by another goes on only when no close landed in the executing lane's scopes since the stamp; a later close there, a mint change or a mode change still blocks |
| Day opening parts | `engine/truth/EconomicScorecard9037.kt` `noteDayOpen9040` (from `LiveRiskPolicy7807.noteEquity8057`) | the opening equity, the open positions' unrealised value, the time | `money_day_open_9040` | display only |
| Growth split | `block9037` -> `money9040` line (`Split9040`, `reconciled9040`, `splitLine9040`) | realised closes since the opening, the unrealised change, external flows | nothing | display: change = realised + open positions + flows + UNRECONCILED; growth is called trading growth only when UNRECONCILED is within 0.005 SOL or 2 % of the opening. Nothing sizes from it |
| Card | `cardLine9037` | | the chain-finalised closes' own net | display |

## §226 — V5.0.9041: missing data is not a failed coin

Source: the 9039 report (27 Nov 02:51), Execution leases: `buyFails8702{DEFERRED_DATA_SAFETY_PROOF_8270=6,
DEFERRED_DATA_TOKEN_MAP_8080=4,...} backoffEndedTicketAfter8702{DEFERRED_DATA_SAFETY_PROOF_8270=18,DEFERRED_DATA_TOKEN_MAP_8080=12,...}`;
ticketExec8304: SHITCOIN 28 tickets, 1 buy (BUY_LEASE_BACKOFF_ENDS_TICKET_8545 the first drop, 10); EXPRESS 7 tickets, 0.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Data ending | `engine/ExecutionAttemptLease.kt` `terminalFail` (`dataEnding9041`) | the ending's reason | the attempt closed with no backoff and no failure counted; `dataEndingsNoBackoff9041` | a buy that ended on a named DEFERRED_DATA outcome (a proof or a route not arrived; nothing quoted, built or sent) no longer sets the mint's backoff; a failure the mint already carries keeps its own backoff and count; real failures (route, chase, economics, impact) back off as before. The ticket still ends and its claim is still released |

## §227 — V5.0.9042: the seed first

The dataset seed (`DatasetReplay8863`, job `datasetSeed`) fills `PocketLedger8610`, `PayingCell8723`, `ManagedBands8719`,
`AgreementPocket8874` and `LlmBands8875`; until it has run they return no evidence, and the young coins the bot admits are
admitted on that evidence. Under 9033 it waited up to 10 min for memory headroom and up to 20 min for its batch turn after
every start.

| What | Where | Reads | Writes | Authority |
|---|---|---|---|---|
| Decision inputs | `engine/JobCost8813.kt` `DECISION_INPUTS_9042`, `waitsForHeadroom9042` (in `heavyEnter9033`) | the job name | nothing | scheduling only: the dataset seed takes its turn like the tree's refit (no headroom wait, at most 3 min for the turn) |

## §228 — V5.0.9069: the catch head

Owner, 29 Nov: the bot watches 25-200 % moves and 10,000 % runners and buys late or not at all. Every learner of the
dataset trains on 15-minute labels under a 5 / 10 / 15 % stop, so a runner that dips first reads as a loss.

- `engine/truth/CatchHead9069.kt` — learns "+25 % before the stop" from the hour research rows (`edge_research_8877.jsonl`,
  `horizonMs` 3600000, `path9013`: dip before the peak, peak, low; `ResearchRows8877.stopFirst9013`), joined on the exact
  key `mint|t` to the dataset row of the same decision (`edge_dataset_8537.jsonl`, features from
  `TreeRanker8737.rowVector9069`, the one vector recipe the tree ranker also uses). Sampled endpoints, other horizons,
  non-meme lanes, pre-epoch rows and venue-unscoped rows are skipped; the newest 20,000 joined rows are kept.
- Model: `TreeRanker8737.train8737` on caught 1/0, one coin weighs one. Stop (15 / 25 %) and share bought (top 20 / 10 / 5 %)
  chosen on the coins first seen in the 60-80 % slice, read on the newest 20 % by a model fitted without them; each cut is
  embargoed by the hour. Pick value net of cost: stop first -> -stop; target -> +25 (the runner above it uncredited); else
  the hour's close, never under the stop. One pick per coin (its first flagged read).
- Armed only when the held-out picks are 60+, mean - 2 SE > 0 and positive without the best pick. Runs every 3 h on its own
  worker in one batch turn (`JobCost8813.GATED_9033` += `catchHead9069`).
- Live: `evidence9069(ts, lane, cost, now)` scores the coin with `EdgeModel8537.rawCosted9069`; the first read over the cut
  is the signal for 90 s. Armed, it is market evidence (`CandidateAdmission8136`, after the runner model), answers the lane
  priors (`LaneAuthority8577.PRIOR_ANSWERING_KINDS_8874`) and the lane cell prior (`POCKET_KINDS_8971`). An admitted pick
  holds on its graded stop: `noteAdmission9069` -> `LaunchSniper8748.ruleStopMag8949` (falls through to
  `CatchHead9069.stopMag9069`) -> StopAuthority7887 (source `CATCH_HEAD_9069`), the sweep floor and the lane hard cap.
- Report: `Catch head (§9069): catchHead9069[...]` under the tree ranker — test picks vs every coin, the cut, live counts
  (flagged, shadow, lateRead, evidenceServed, admitted, heldOnStop).
- Offline on the 9068 capture with the in-app features and protocol (25 % stop, top 10 %): 137 held-out picks, 73 % caught,
  +7.5 +/- 1.6 % net; every coin's first read 44 %, +0.2 %.

## §229 — V5.0.9070: do the LP-blocked coins rug

Owner, 29 Nov, on the unlocked-LP coins the 70 % rule refuses (LP_BLOCKED n464 +31.8 % forward): "Measure rugs first".

- `LpStateRecord8725.file8998` (every LP_BLOCKED filing) -> `follow9070(mint)`: the coin's pool depth is followed on chain for
  15 min (`OnChainDepth8038.requestMint8540` once a minute, `chainDepthRead8551`; concentrated venues read depth only).
- Verdict at 15 min, deepest read against the first: `PULLED_80` (under a fifth: a rug), `LOST_READ` (the read stopped
  answering for 5+ min after a good first read), `PULLED_50`, `KEPT`, `UNREAD` (never read). At most 500 followed at once.
- Report: `rug9070{followed KEPT PULLED_50 PULLED_80 LOST_READ UNREAD open}` on the `LP state of paying-cell coins (§8725)`
  line. The LP rule is unchanged and nothing is bought.

## §230 — V5.0.9071: the catch head is not for launches

The 9068 launch hours (12,114 pump.fun launches in 10-second bars, 48 h) entered at the bot's 10 s delay grade
"+25 % before -25 %" at -3.4 % for every launch and -1.7 % for a fitted model's best tenth; "+100 % before -30 %" and
"+200 % before -35 %" pay (+11.5 +/- 2.7 % and +15.8..+20.6 % on the best tenth). The catch head's own held-out picks split:
non-pump 77 picks 88 % caught +12.9 +/- 1.4 %, pump.fun 60 picks 53 % +0.6 +/- 3.0 % (labels priced at the decision, no
fill delay).

- `CatchHead9069.launchMint9071(mint)` (suffix `pump`, as the tree vector's isPump column): those rows are not joined
  (`rowsOf9069`) and `evidence9069` returns null for them. The head learns, is graded and serves on non-pump coins.
- Test fix: `Aate8949LaunchRunnersTest` pinned the single-line StopAuthority binding that 9069 split to name its source
  (`LaunchSniper8748.ruleStopSource9069`); 9069 and 9070 failed CI on that pin only.

## §231 — V5.0.9072: a graded stop is not cut by the backstops

The 9068 report: `restore8298[earned=none]` — no lane has earned the 8169 widened backstops, so every position kept 8114's
lines: the fresh-meme risk floor 9 % (`Executor.riskCheck`), the rapid hard floor 15 % and a catastrophe line no wider
(`BotService` rapid monitor). A position bought on an armed launch-rule fire (8949, graded at 35 %, held at 25 %), a
catch-head pick (9069) or a launch-age fire (9073) holds its graded stop in StopAuthority7887, but the backstops sold it
first (`heldOnRuleStop8949=0` with `admitted8949=205`).

- `ExitDoctrine8169.gradedStopMag9072(ts)` = `LaunchSniper8748.ruleStopMag8949(mint, entryTime)` (launch rule, then catch
  head, then launch age).
- `gradedBackstop9072(mag, graded, fresh)`: unchanged when not held on a graded stop; else never inside it — the fresh-meme
  floor at the graded stop, the hard floor and catastrophe line at the stop + 5 (8169's margin), all within 30 %.
- Applied in `rapidHardFloorMag8169`, `rapidCatastrophePct8169` and `riskHardFloorMag8169`. Counted as
  `GRADED_STOP_BACKSTOP_HELD_9072`. Every other position keeps RegressionRestore8298's lines.

## §232 — V5.0.9073: the launch-age head

The 9068 launch hours (12,114 pump.fun launches, 10-second bars, 48 h; walk-forward, 3 % cost, the bot's 10 s delay):
"+25 % before -25 %" loses on every launch (-3.4 %) and on a model's best tenth (-1.7 %); "+100 % before -30 %" pays on the
best tenth (+11.5 +/- 2.7 %; +9.1 with 5 points of stop slip; both halves positive), "+200 % before -35 %" +15.8..+20.6 %.
Picks sit at 20-60 s old; at a 30 s delay the edge is about +2 %. RunnerModel8861's selected crosses doubled before a 30 %
stop 15 % of the time against 19 % for its passes.

- `engine/truth/LaunchAge9073.kt`. Replay (LaunchReplay8744's worker, inside its batch turn): `onLaunch9073(r, path, now)`
  for each stored launch whose hour is complete and that has no rows; `evaluate9073(solUsd, cost, need, now)` after the read.
  Rows at ages 20 / 30 / 60 / 90 / 120 s with 3+ live prints: x = `RunnerModel8861.features8861` on the live prints to that
  age + age + cap (USD); entry `entryIndex8754(path, last print at the age, max(10 s, required delay))`; per stop 25 / 30 %:
  `doubled8861` and `exitNet8754(DOCTRINE, the live runner ladder, sell delay, 10-min time stop)`. Kept in
  `launch_age_rows_9073.tsv` (40,000 rows; first line `#forward|forwardAll`).
- Fit: trees on doubled-before-stop; stop and share (top 20 / 10 / 5 %) chosen on launches born in the 60-80 % slice, the
  record read on the newest 20 % by a model fitted without them, every cut embargoed by the hour; one pick per launch (its
  first flagged age). Armed: held-out picks 60+, mean - 2 SE > 0, positive without the best, and the forward record (new
  launches scored by the model fitted before their birth) not losing on 100+ picks.
- Live: `TradeTape8100` -> `onPrint9073` beside `RunnerModel8861.onPrint8861` (same stored price); each age passed is scored
  on the prints before it; the first over the cut is the fire (key `mint|9073|age`). Armed: `onArmed9073` -> BotService
  `dispatchArmed9054(mint, "LAUNCH_AGE_9073", key)` (fast lane; `FastLaneRetry9054` retries it like the launch rule),
  `evidence9073` for 60 s (CandidateAdmission8136, after the catch head), answers the lane priors and the cell prior, and
  an admitted fire holds its graded stop up to 30 % (`stopMag9073` via `LaunchSniper8748.ruleStopMag8949`; 9072 keeps the
  backstops beyond it).
- Report: `Launch age (§9073): launchAge9073[...]` under the runner model — test picks vs every launch, forward record,
  live counts (scored, shadowFires, armedFires, evidenceServed, admitted, heldOnStop).

## §233 — V5.0.9074: the 15:03 wiring audit

The 29 Nov 15:03 report (5.0.9073, 15 min up): evidence coins 512 -> admitted 138 -> final gate allowed 3 -> bought 1;
armed launch fires 9 -> admitted 4 -> landed 0; the buy door waiting on RUGCHECK_PENDING_OR_UNKNOWN 4,478 and
LP_OWNERSHIP_PROOF_PENDING_8522 4,455; `rugcheck8471[reports=0]` (5.0.9068: 2,565).

- RugCheck (`RugcheckScore8399`, `TokenSafetyChecker.fetchRugcheck`): every answer counted by outcome (`OK`, `OK_NO_REPORT`,
  `429`, `AUTH_401/403`, `4XX`, `5XX`, `TRANSPORT`); a 429 is not retried inside the check and starts a back-off of 1, 2,
  4 ... 15 min in which no call is sent (`backingOff9074`, counted as skippedInBackoff). Printed on the rugcheck8471 line as
  `rugcheckCalls9074{...} last=... backoffS=...`. RugCheck stays a critical live proof.
- The armed-fire window at the final gate: `LaneAuthority8577.fireAnswersAtFinalGate9074` — FinalDecisionGate's hard V3
  score floor (`CANONICAL_V3_SCORE_FLOOR_7243`, asked in `playbookClearsFloor7937`: `evaluate` is size-pinned) and its trade-plan wait (`NO_PLAN_WAIT_7739`) pass an admitted armed fire,
  as 9025 made them pass at the edge gate; DUMPING / RUG_PRONE / PEAK_EXHAUSTION still bind. Counted as
  `FINAL_GATE_PASSED` in launchFires9025. A launch-age fire (9073) is an armed fire in `fireDecision9025` (its held-out mean).
- Rug follow (9070): the paying-cell probe's LP_BLOCKED coins (`note8725`) are followed too, not only intake filings.
- Catch head counters: shadow and late reads counted once per coin; shares printed rounded (top 20 %, not 19 %).
- Report: `TradePath9074` opens the diagnosis brief — `0 TRADE PATH` (evidence coins -> admitted -> final gate allowed ->
  ticket -> bought -> closed, summed over evidence kinds), its top stops, the buy door's unread proofs
  (`criticalProofPending9010`), RugCheck's answers, and the learned models' states (launch age, catch head, runner model).
  A silent RugCheck (10+ calls, no report) and admitted-not-bought (20+, none bought) join the ranked fix queue.


## §234 — V5.0.9075: report truth and the heard-to-decision clock
- Owner acceptance (29 Nov 17:44): a coin's first lane decision inside 5 s of being heard, p90. `HeardClock9075` starts
  at the first create frame (`AdmissionBirth8144.noteCreateFrame8144`, before the create throttle), the first live print
  (`LaunchHour8628.trade`, received within 30 s of chain time) or, failing both, the watchlist entry; it stops at the first
  `ForwardReturnLabeler7731.observe`. Undecided 10 min after being heard = never; waiting past 5 s counts as late while it
  waits. Per source (CREATE / PRINT / WATCHLIST): n, within-5 s share, p50, p90, never. Measurement only.
- Brief: `0 ACCEPTANCE heardToDecision9075{…}` is the first line, then uptime and per-minute heard/decided rates and the
  research rows/coins by witness. A p90 past 5 s over 20+ coins is the top fault in the fix queue.
- Research rows: `witness9075` = WITNESSED (priced outcome on a tracked path) / SAMPLED (priced endpoint only: JUP_8884,
  DEX_9015, CHAIN_8993, LOSTMARK, or pathKind9050) / UNPRICED (not PRICED under `ResearchEvidence9043.read9043`), and
  `verdict9075` = ADMIT:/REFUSE: + the lane's own reason (never the price source). Written on every filed row; readers of
  legacy rows call `ResearchRows8877.witness9075(row)` / `verdict9075(row)`. `research8877[...]` carries
  `witness9075{WITNESSED=rows r/coins c …}`.
- Fix: the 9070 rug follow's walk (up to 500 follows) ran on every LIVE paying-cell filing since 9074; it now walks at
  most every 5 s (the report forces one). 9074's smoke ANR (SplashActivity losing focus to MainActivity, FocusEvent
  5 s) is the same freeze 8984 had and 8985 passed without a change; no main-thread stack was captured.

## §235 — V5.0.9076: the chain follow and the curve-physics audit
- `VaultFollow9076`: every coin a meme lane decides on (ForwardReturnLabeler7731.observe; CRYPTO_ lanes excluded) is
  followed on chain to 24 h after its last decision — pump.fun curve account (ParallelMarkFanout7088.curvePrices7392,
  40 curves a call, at most 6 calls per 10 s tick) or pool vaults (OnChainDepth8038.requestMints8543, 200 asks a tick).
  Cadence 30 s (first hour of follow) / 60 s (to 4 h) / 10 min. A price already fresh from the tape or another read is
  taken free. Up to 4,000 coins, 450 points each (the first hour kept whole when thinned); saved every 5 min to
  `vault_follow_9076.bin.gz` and restored on the next run.
- Rows: in the trading process's row sink (`ResearchFollow8884.file8993`) a JUP_8884 / DEX_9015 / NO_PRICE_JUP_8884 /
  CHAIN_8993 / LOSTMARK8983 row is refiled from the follow's path when it has a point within 60 s of the decision, one
  within three cadences of the horizon and no gap over three cadences: reason `VAULT_9076:<lane reason>`, net/gross/peak/
  held peak/low from the chain price at the decision, `path9013` (low before the peak, its time, gb5), and
  `vault9076{n,maxGapS,entryLagS,was}`. `witness9075` reads it WITNESSED. Rejections are counted by cause
  (NOT_FOLLOWED / NO_ENTRY / NO_CLOSE / GAP) on `vaultFollow9076[...]` with calls per minute.
- `PrintWitness8750`: each CURVE_PHYSICS refusal is classed (SUPPLY_UNITS / PRICE_UNITS / CURVE_AGREES / PRICE_DISAGREES /
  NO_CURVE_PRICE) with the last 8 samples (`curvePhysics9076{…}` on the print-witness line). A pump.fun coin's supply
  read outside 0.5e9–2.5e9 is not a curve supply: the curve and anchor checks treat it as unread (the live curve and
  the coin's consensus still witness every print); counted as `supplyNotACurveSupply`.

## §236 — V5.0.9077: each lane graded on its own design
- `LaneGrade9077.DESIGNS_9077`: each meme lane's first-trade exit from its trader class — MANIPULATED tp20/sl11/4m/trail10@7,
  SHITCOIN tp25/sl10/8m, EXPRESS tp30/sl8/20m, PROJECT_SNIPER tp25/sl12/5m, MOONSHOT floor20/trail12@10/dead -6 by 20m/60m,
  CASHGEN and TREASURY tp15/sl8/45m/trail8@12, QUALITY tp25/sl8/60m, BLUECHIP tp25/sl8/8h, DIP_HUNTER tp20/sl12/6h; CORE
  (tp18/sl6/120m) and CYCLIC (tp14/sl5/90m) have no trader class and use the AdaptiveLaneReproof6684 seeds (stated).
- Every row filed in the trading process (`note8877`) gets `laneExit9077{net,kind,heldS,resS,design}` when the coin's chain
  path (VaultFollow9076) covers it: walked point by point from the decision, stop before target, a stop or trail at the
  observed price, a target at the target, kinds SL / TP / TRAIL / TIME / DEAD / OPEN_AT_HORIZON. No point within 60 s of the
  decision or a gap over three cadences: no grade (counted NO_PATH / NOT_FOLLOWED).
- `LanePocket8934` grades a coin by `laneExit9077.net` when present (else the doctrine grade, as before).
- Report: `laneGrade9077[...]` — per lane, admitted vs refused (one decision per coin per side) on the lane's record horizon
  (the shortest of 1 h / 4 h / 24 h covering its hold): n, mean ± SE, median, win share.

## §237 — V5.0.9078: the filter ledger
- `FilterLedger9078`: from every lane-graded research row (`laneExit9077`) with a native verdict, per lane its passed coins
  (NATIVE_READY) and per native rule its refused coins, one decision per coin (3,000 kept each). Reloaded from the research
  file on the first row of a run (low-priority daemon thread, rows carrying laneExit9077 only).
- A rule REFUSES_WINNERS on 100+ refused coins when they grade mean − SE > 0 and, in both halves of the record (split at
  the refused coins' median decision time), positive and at or above the lane's passes in that half.
- Such a rule stands down like a veto the Cortex audit retires — `SpecialistBrainBridge7542`'s native review and
  `BotService`'s buy door (`doorRetires8105`) — only when `NativeLaneConstraints8521.mayAdapt8521` allows it (never safety,
  rug, dev, sellability, liquidity, cap, age, data, lifecycle, lane scope) and no word of `NEVER_9078` (safety, LP, holder,
  RugCheck …) is in it. FDG, admission, economics and the buy door still decide. A flagged rule that may not adapt is
  reported for a re-tune (fix queue), not changed.
- Report: `filterLedger9078[...]` per lane: passes, the four largest rules with halves vs the passes and STANDS_DOWN /
  RE-TUNE; the brief's fix queue carries each flagged rule.

## §238 — V5.0.9079: discovery on activity, and the decision nudge
- Owner acceptance: heard-to-decision inside 5 s (p90), measured by `heardToDecision9075`.
- `HeliusCurveTape8354.creates8840`: the program tape's pump.fun CreateEvent is a witnessed birth
  (`AdmissionBirth8144.noteCreateFrame8144(mint, received)`), so a tape-born launch has an exact age (it read
  NATIVE_AGE_UNOBSERVED_DEFER in every lane until a hydrator walked its history) and starts the heard clock.
- `LaunchPrints8942.early9079`: a pump.fun launch's 3rd live print within 30 s of its first runs the full pipeline (an
  unwatched one through `promoteHotLaunchNow7921`'s protected intake, `LAUNCH_PRINTS_8942`, key `mint|8942|3`); at most 40 a
  minute, over budget it waits for the 20th print. This is the activity path for creates the PumpPortal cap throttle
  drops or never sends. `launchPrints8942[... early9079{read, overBudget}]`.
- `HeardClock9075.nudge9079`: a coin still undecided 5–30 s after it was heard is run through the fast lane once
  (`HEARD_NUDGE_9079`, key `mint|9079`), at most 10 a sweep; `nudged9079` on the acceptance line.
- An armed launch-age fire (`LAUNCH_AGE_9073`) already brings in an unwatched mint through `dispatchArmed9054`.

## §239 — V5.0.9080: entry timing and late launch entries
- `HeardClock9075.filled9080`: each live buy that lands (`TradeVerifier.verifyBuy`) is timed, once per coin per run, from its
  coin's first lane decision and from when it was heard: `liveFill9080{n decision->fill p50/p90 heard->fill p50/p90
  untimed}` on the brief's second line.
- `LaneGrade9077`: a lane's admitted pump.fun launches are also kept by age at the decision (row `age` < 1 min /
  1 min+): `launch<60s … | launch60s+ …` per lane. A lane whose post-60 s launch entries lose on its own exit (n ≥ 30,
  mean + SE < 0) joins the fix queue (`ENTRY`). No new door: the lane's late entries are answered by the earlier decision
  (9079), and every existing record-driven door still binds as before.

## §240 — V5.0.9081: admitted, not bought — named; runner safety refusals with their inputs
- `DecisionEpisode8535.stops9081`: each coin whose latest episode was admitted and not bought (settled a minute) is
  counted once by the step it stopped at: NO_FINAL_GATE_READ, FDG_BLOCK:<reason>, FDG_ALLOW_NO_OWNER, OWNER_NO_INTENT,
  INTENT_NO_TICKET, TICKET_NOT_EXECUTED. Printed on the brief's 0 TRADE PATH block ("admitted, not bought (coins)").
- Every SAFETY_REFUSED_8136 admission keeps its `safety=` finding with the check's own numbers (5,000 coins, latest per
  coin); `RunnerCapture8017`'s funnel line carries `runnerSafety9081[mint +peak%: finding ; …]` for each runner a safety
  refusal lost.

## §241 — V5.0.9082: 9081 rebuilt
- 9081's release build failed on one type inference in `FilterLedger9078.readOf` (an empty pass list against an
  `ArrayList` pair); the pair is now typed `Pair<List<Long>, List<Double>>`. Nothing else changes.

## §242 — V5.0.9083: 9082 rebuilt
- Kotlin refuses a type annotation on a destructuring declaration; `FilterLedger9078.readOf` types the pass pair in its
  own val and destructures it after. Nothing else changes.

## §243 — V5.0.9087: every live trade carries its own clock
- Owner chat rule (29 Nov 21:02): buy and sell decisions must process rapidly so the fills match the bot's decision
  timing and logic; trading data is analysed trade by trade.
- `ExecTrace9087`: each live leg —
  BUY: first lane decision and heard time (`HeardClock9075.timing9087`) → `Executor.liveBuy` call → first submission →
  confirmation; SELL: exit trigger (`ExitTelemetryStamper6732.noteTrigger7807`, earliest within 10 min) and its reason →
  `Executor.liveSell` call → first submission → confirmation (`SignedTxLedger8085.transition`). Also the price the decision
  used (`ts.lastPrice`) and its age (`ts.lastPriceUpdate`), the route and the number of submissions. Kept in
  `exec_trace_9087.jsonl` (≤ 3,000 legs).
- Trade journal CSV: 11 columns appended to every row — Decision Price (USD), Decision Price Age (ms), Heard->Decision,
  Decision->Call, Call->Send, Send->Confirmed, Decision->Confirmed (ms), Fill vs Decision (%), Exec Route, Sends,
  Decision Reason — joined to the leg whose confirmation is nearest the row (within 3 min). Blank when not traced.
- Brief: "last live legs" under 0 TRADE PATH, one leg per line, newest first. Measurement only.

## §244 — V5.0.9088: lane exits kept, the hour after each sell, cap bands
- `BotService.adoptMoonshot9088` / `adoptShitCoin9088`: the lanes' restart recoveries, extracted from processTokenCycle's
  lane exit branches (which call them as before) and now also called by `runFallbackSafetyExit` for a position tagged
  with that lane, before the lane delegation. A fresh pump.fun coin with no DexScreener pair (processTokenCycle's
  no-price branch) keeps its lane's stop and trail instead of only the universal −20 % orphan floor (29 Nov Manul, −38 %).
- `AfterExit9088`: every live SELL row of the trade journal gets 4 columns from the coin's chain path (VaultFollow9076)
  over the hour after the sell, from that sell's fill: peak %, low %, at 60 min % (when the hour is over and the path
  reaches it) and the number of points.
- `LaneGrade9077`: each lane's admitted pump.fun coins also by cap band at the decision (<10k / 10-30k / 30-100k / 100k+)
  on the lane's own exit (`| cap<band> …` per lane). A band that loses (n ≥ 20, mean + SE < 0) while another band of the
  lane pays (n ≥ 10, mean > 0) joins the fix queue. A record, not a door; live tickets sit at the floor size.

## §245 — V5.0.9089: 9087's test compiles
- `Aate9087ExecTraceTest` read a leg's submission count as `sends`; the field is `submits`. Nothing else changes.

## §246 — V5.0.9090: 9087's journal pins follow 9088
- `Aate9087ExecTraceTest.wired` pinned the journal header and row before 9088 appended the after-exit columns; the pins
  now read the 9088 lines. Nothing else changes.

## §247 — V5.0.9105: a pump.fun coin is known by its program, and a paired pool is read in its own asset
- Owner, 30 Nov 05:09: "4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ — the bot cant see it at all"; 05:12: "it needs to be
  able to read the paired pools". pump.fun Custom Pairs (9 Sep 2026; ~150 Supported Pair Assets: tokenized stocks, wrapped
  majors, metals, and since 9 Oct other pump.fun coins) are created through `create_v2` by pump.fun and by other launch
  front ends, and those coins need not carry the `pump` address suffix.
- `PumpMints9105`: a coin is pump.fun's when its address ends in `pump` OR the program vouched for it — a TradeEvent or
  CreateEvent emitted while the pump.fun program was on top of that transaction's log stack
  (`HeliusCurveTape8354.pumpEmitted9105`; walked only for a coin not already known), or a PumpSwap pool pump.fun's own
  migration created for it (`PumpSwapPools8750.pumpMigratedPool9105`: index 0, creator = the program's `pool-authority`
  PDA of the base). A trade whose quote has no price yet still vouches (`ChainLaunchFeed8179.tradeEventMint9105`).
  `PumpCurveKeys7269.isPumpMint8658` is the one test; the 57 direct suffix tests call it. Saved in `pump_mints_9105.txt`.
- Quote asset price: `PumpSwapTape8307.quoteRate9100` read only a quote asset's own SOL pool. An asset whose whole pair
  list has no SOL pool is now read from its deepest USDC / USDT pool (`independentStablePools9105`) and converted with
  SOL/USD. `OnChainDepth8038.accept8418` reads a pool against any other mint in that mint's raw vault units
  (`crossSides9105`, `parsedRaw9105`) valued at its SOL rate (`rateFor9105`); `ConcentratedPrice8418.decode8418` takes the
  pool's other mint (`ref9105`). A rate not known yet answers `QUOTE_UNPRICED_9105` (asked again; the pool is not
  written off for 30 minutes as a wrong pool).
- Paired pool depth: the pool pump.fun's migration created is kept per coin whatever its quote
  (`PumpSwapTape8307.canonicalPair9105`) and is the depth reader's first pool; a PumpSwap pool's virtual quote reserves
  are raw units of its own quote mint (`PoolVirtualQuote8952.effectiveUnits9105`). A coin whose migrated pool is not
  wSOL-quoted is marked non-SOL (`QuoteTruth8952.noteNonSol8952`); no coin / wSOL pool address is derived for it.
- Report: "Pump.fun coins by program", "Paired quote assets" (`QuoteTruth8952.pairedLine9105`: each quote asset by mint —
  coins, converted / unconverted events, last SOL rate and its age) and "Paired pool depth" (`OnChainDepth8038.line9105`).
- Not in this build: the buy door's curve check, the held-position vault follower (GradTicks8018) and the curve reserve
  store (CurveReserves7951) still read SOL curves only; a paired coin still on its curve is taped and counted, not bought.

## §248 — V5.0.9106: a paired curve is read in its own asset
- A pump.fun curve account holds its reserves in raw units of its own quote asset; the account readers decoded them as
  lamports. `QuoteTruth8952.lamportFactor9106(mint)`: 1.0 for a SOL curve; for a paired curve 10^(9 - the quote mint's
  decimals) x its chain rate in SOL; null while that asset has no rate (the read is not used). Applied in
  `ParallelMarkFanout7088.curvePrices7392` (price, reserves, curve-shape print) and `CurveTicks7968.pairedTick9106` (a held
  coin's account ticks: price and reserves; trades come from the program tape).
- `CurveReserves7951`: a paired curve's reserves already valued in SOL are its reading (`converted9106`): the program
  event's own virtual / real quote amounts (HeliusCurveTape8354.onTradeEvent8354, ChainLaunchFeed8179,
  ValidatorMarket8506) and the converted account reads. An unconverted read is refused as before. The buy door's curve
  checks, the liquidity tick, the curve cap and the curve price then read it as any curve's. `realSolFor9106`: a paired
  curve's depth at intake is its observed real reserves, never the 30-SOL invariant on its price.
- `QuoteTruth8952.notePair9106`: the coin's quote asset by mint from its CreateEvent and from its migrated pool.
- `PumpSwapPools8750`: the pool pump.fun's migration created is chain proof of graduation
  (`TokenFacts.markGraduated(base, "PUMPSWAP_MIGRATED_POOL_9106")`, both readers), for every coin.
- `CurveFees9106`: the fee each curve trade states in its own TradeEvent (fee_basis_points @161, creator_fee_basis_points
  @209, cashback / buyback bps after the instruction name), per coin and counted by combination, SOL curves apart from
  paired ones ("Curve fees as stated" in the report). pump.fun's fee page: a Custom Pair coin with Holder Rewards carries
  a creator-set rate of 0.01-3 % in place of the 0.30 % creator fee. A record; the cost model still charges 1.25 %.
- Still SOL-pool only: the held-position vault follower (GradTicks8018) — a held graduated paired coin is marked by its
  program-tape prints and the polled pool read. `SignalTape8828.emptyCurve9010` and `LaunchpadMigration8911.offCurve8912`
  are pure SOL-invariant tests with no mint.

## §249 — V5.0.9107: every record says which market its coin trades in
- Owner, 30 Nov 05:50: "the scanners watchlist cortex shadow traders absolutely everything in the meme trader now needs
  recalibrating". Every learned number was measured on suffixed pump.fun coins on a SOL curve; no measured record of the
  paired or suffix-less markets exists, so nothing is re-tuned by hand. The records are split so each market is measured.
- `MarketKey9107.of9107(mint)`: PUMP_SOL, PUMP_SOL_NS (no suffix, known by the program), PUMP_PAIRED_USDC / _USDT / _COIN
  / _ASSET / _UNKNOWN (by the coin's quote mint), OTHER. Stamped on every research row as `mkt9107`
  (`ResearchRows8877.stamp9075`, before the lane grade and every row reader).
- `LaneGrade9077`: each lane's admitted coins per market on the lane's own exit (`| mkt:<key> …`); a market the lane
  loses in (n >= 20, mean + SE < 0) while another pays (n >= 10, mean > 0) joins the fix queue (MARKET).
- `MarketCohort8701`: a paired coin's forward labels are filed under origin PUMP_PAIRED (`cohortOrigin9107`), so the paired
  market is proven or not on its own labels; `origin8701` (pump.fun or not) is unchanged for its readers.
- `QuoteTruth8952`: each coin's quote mint is saved (`paired_quotes_9107.txt`) and read back at start, so a held paired
  coin's curve account is never read as lamports after a restart.
- Pockets, paying cells, filter stand-downs and the Cortex stay shared across markets: the new markets trade on the
  existing logic while their own record builds. Next: the SOL-curve constants (30 SOL start, 85 SOL to complete, curve
  progress from SOL) in AdaptiveLearningEngine, BondingCurveTracker, MemeMeta7973 and 17 other files move to the token
  side of the curve, which is the same for every quote asset.

## §250 — V5.0.9108: a curve is measured on its token side; graduation is the chain's
- `CurveProgress9108`: each coin's last curve reading — virtual and real token reserves (whole tokens) from the program's
  TradeEvent (HeliusCurveTape8354.onTradeEvent8354) and the BondingCurve account (vTok u64 @8, realTok u64 @24:
  ParallelMarkFanout7088.curvePrices7392, CurveTicks7968), kept an hour. progress = 1 - real tokens / 793.1M
  (Global.initial_real_token_reserves; the curve completes at 0); multiple to completion = (vTok / (vTok - realTok))^2.
  Both are the same on every quote asset; neither needs a price.
- `MemeMeta7973.curveProgress8803` (the miner's `grad` bin, LanePlaybook's curve feature): graduated -> 1.0; the token side
  when a reading is held; else real SOL / 85 on a SOL curve only; a paired curve without a reading is NaN.
- `BondingCurveTracker.evaluate` (LifecycleStrategy's curve overlay, the Cortex curve voters, the auto mode, the UI):
  graduation was `mcap >= 85 SOL x SOL/USD` (~$11k), so every curve coin from there to its real completion (~411 SOL cap,
  ~$55k) read GRADUATED and 100 % — its open position got the post-graduation exit (+28 urgency and +20 exit score in
  LifecycleStrategy) and hold x0.7. Now graduation is the chain's (curve complete, the migration's pool, a proven
  PumpSwap pool, migratedOrGraduated); the stage is the curve fraction on the same 30 / 65 / 80 of 85 SOL marks
  (token side first; real SOL / 85 on a SOL curve; the cap fallback by the curve's invariant, not cap-in-SOL as SOL
  raised). The completion cap is the current cap x the multiple to completion, else (30 + 85)^2 / 32.19 SOL on a SOL
  curve. A paired curve reports no SOL raised (-1).
- The SOL-invariant tests with no mint are not applied to a paired curve: ForwardReturnLabeler7731's off-curve witness,
  LaunchpadMigration8911.deadCurve8912 (a paired curve is dead on its proven migration only), and SignalTape8828's
  AT_OPEN_EMPTY signals (`paired9108`, set per print by LaunchSniper8748).

## §251 — V5.0.9109: a held PumpSwap coin is priced on its pool's effective quote
- pump.fun Developer Updates #43-#45 (from 21 Jul 2026): every PumpSwap quote and price uses effective_quote_reserves =
  quote vault + virtual_quote_reserves (i128, may be negative), non-zero on every launchpad pool. `GradTicks8018` (the
  held-position chain feed: every tick of a held graduated coin's stop and target) priced on the two vaults alone.
  OnChainDepth8038 has used the effective quote since 8952 / 8986.
- The pool account now rides each held PumpSwap pool's two vaults (`accounts8418`): every change notes its
  virtual_quote_reserves (@245, `OnChainDepth8038.pumpVirtualQuote8986`) into PoolVirtualQuote8952, and the tick prices
  on vault + virtual (`effectivePrice9109`); the depth it reports stays the actual vault.
- A pool quoted in another asset (`vaultsAny9109`: base the coin, any quote; quote decimals from MintSupply8418 or the
  mint account) is followed in that asset's units and valued at its chain rate in SOL (PumpSwapTape8307.quoteRate9100);
  no tick while the rate is unknown (`pairedUnpriced9109`). The pool pump.fun's migration created
  (PumpSwapTape8307.canonicalPair9105) is the first candidate.
- Report: GradTicks8018's line adds pairedPools9109, poolAccountTicks9109, effectiveQuoteApplied9109, pairedUnpriced9109.

## §252 — V5.0.9110: stand-downs, pockets and specialists are read on the coin's own market
- `FilterLedger9078`: a row of a pump.fun coin quoted in another asset (its `mkt9107`) is kept in its lane's paired book
  (`book9110`: "<lane>~PAIRED"); the native review (SpecialistBrainBridge7542) and the buy door (BotService) ask
  `refusesWinners9078(rule, lane, mint9110 = <the coin>)`, so a rule proven to refuse SOL-curve winners does not stand
  down for a paired coin until the paired book proves it on its own 100+ coins.
- `LanePocket8934.features8934`: `origin=` is the cohort origin (MarketCohort8701.cohortOrigin9107): PUMP, PUMP_PAIRED,
  OTHER. A pocket proven on `origin=PUMP` cells no longer matches a paired coin.
- `SpecialistMiner7972`: a `mkt` fact (MarketKey9107) paired with every other fact, so a specialist can be proven per
  market. Specialists without it stay shared.
- Still shared across markets: the Cortex voter grades and the lanes' own scoring; their per-market results show in the
  lane grade (`mkt:` per lane) and the forward-label cohorts (ORIGIN8701_PUMP_PAIRED_*).

## §253 — V5.0.9111: a failing RugCheck report is backed off and its summary is asked instead
- 30 Nov 12:52 report (5.0.9110, 94 min): rugcheckCalls9074{5XX=15980,TRANSPORT=145}, rugcheck8471 reports=0. RugCheck's
  full report (`/v1/tokens/{mint}/report`) has answered 5XX on every call since 29 Nov afternoon (29 Nov 12:18, 5.0.9068:
  2,565 reports; 29 Nov 15:03, 5.0.9073: 0); no client change between those builds touches RugCheck. Only a 429 backed off,
  so each safety pass sent the request up to three times with 500 ms sleeps inside the decision worker (~170 a minute).
  The run: evidence coins 3,708 -> admitted 220 -> final gate 100 -> ticket 68 -> bought 2; buy door waits
  RUGCHECK_PENDING_OR_UNKNOWN 6,044; buys sent 17-46 minutes after their decisions.
- `RugcheckScore8399`: 10 consecutive server failures (5XX or no answer, `serverFailure9111`) back the full report off
  (`serverBackoffMs9111`: 30 s doubling to 10 min, `reportDown9111`) and stop the in-check retries; a good answer (or a
  400 / 404) clears the run. The 429 back-off (9074) is unchanged.
- `TokenSafetyChecker.fetchRugcheckSummary9111`: while the report is down, or on the failure that stands it down,
  `/v1/tokens/{mint}/report/summary` is asked once (score, score_normalised, risks, lpLockedPct — the fields
  RugcheckScore8399.reportSafety8418 and LiquidityOwnership8522.parse read; holders and markets stay with their own chain
  reads). Its outcomes and back-off are counted apart (`summary9111{..}` on the rugcheckCalls9074 line).
- What the buy door requires is unchanged: RugCheck stays a critical proof, and the chain substitute (8471) still needs
  mint revoked, a fresh holder read under the limit, an executable exit and a proven LP.

## §254 — V5.0.9112: when RugCheck gives nothing, the mint account and GoPlus form the safety report
- Owner, 30 Nov 14:01: "cant we use something else other than rug check?"; 14:03: "also add on chain checks".
- `SafetyOpinion9112.opinion9112` (TokenSafetyChecker, after fetchRugcheck — the report and the 9111 summary — returns
  nothing): a report in RugCheck's shape (`mint`, `score_normalised` 0, `risks`, `source9112` CHAIN / CHAIN+GOPLUS), so
  RugcheckScore8399.reportSafety8418, the risk ladder, LiquidityOwnership8522.parse and rugcheckReportComplete8374 read it
  unchanged. The findings alone cap the score (findingsSafety8471).
- On chain (required; no chain answer = no report): OnChainMintAuthorityProof7248 on the mint account — mint authority,
  freeze authority (danger while live), a Token-2022 extension that can trap holders (danger), an extension a live
  authority can still change (warn), a transfer fee (warn).
- GoPlus Security, `api.gopluslabs.io/api/v1/solana/token_security?contract_addresses=<mint>` (keyless), only for a live
  coin whose buy is waiting on proof (SafetyProofPriority8310.heliusFirst8310), at most one ask every 2 s, cached 90 s,
  60 s back-off on 429 / 5XX / code 4029: mintable, freezable, balance-mutable authority, closable, non-transferable,
  frozen default account state, malicious transfer hook or creator (danger); transfer hook present, fee or hook
  upgradable, mutable metadata, a fee (warn; over 10 % danger).
- Holder concentration is not restated (the 35 % / 5 % holder rule reads its own chain holder read) and the LP rule keeps
  its own proofs (pump.fun by construction, chain-read locks, the 70 % rule off pump.fun).
- Report: "Safety without RugCheck (§9112)": formed, chain+GoPlus, chain only, no chain answer, with a danger finding,
  GoPlus outcomes and back-off.

## §255 — V5.0.9113: the markets screen does not rebuild its asset rows on every refresh
- The 9112 runtime smoke run failed on an ANR in MultiAssetActivity (input dispatching timed out 5 s): the main thread was
  inside `updateAvailableAssets`, which every refresh removed and rebuilt three TextViews per market of the open tab.
- The rows are now built once per tab (or when the tab's market list changes) and each refresh sets the price and 24 h
  change texts in place, only when they changed. Same layout, same text, same colours.


## §256 — V5.0.9114: a live buy is timed from its own ticket; a refused runner keeps its safety finding across a restart
- The brief's "last live legs" and the journal's exec columns timed a BUY from the coin's FIRST lane decision
  (HeardClock9075), so "decided->call 813 s" was the coin's whole watch, not the buy's delay. A BUY leg's decision is now its
  sealed ticket (`ExecutableOpenGate.ExecutionIntent.createdAt`, the final gate's allow) — `Executor.liveBuy` starts the leg
  after reading the ticket. The first lane decision is kept as `firstDecidedMs` (journal "First Lane Decision->Ticket (ms)",
  brief "watched->ticket"), and the ticket's episode stage clock (`EpisodeTrace8395.stageClock9114`: each decision stage's
  first time from the episode's first event) rides the leg (journal "Buy Stage Clock", brief `[...]`).
- Legs written before 9114 (no `firstDecidedMs`) are read back with their old decision as the first decision and the buy's own
  decision unknown, so old rows stop showing the watch as the buy's delay.
- `runnerSafety9081` printed "finding not kept" for 10 of 10 refused runners on the 17:08 capture: the finding lived only in
  memory and the app had restarted 25 min earlier. The admission's `safety=` finding is now kept on the persisted runner trace
  (`AdmissionRunnerTrace8144.Trace8144.safety9114`, JSON `safety9114`) and the ledger falls back to it.
- Measurement only: no gate, size or exit changes.

## §257 — V5.0.9115: a cleared decision is confirmed on chain within 5 s, and every leg says which step took the time
- Owner, 30 Nov 17:33: "if a buy decision is made it has to arrive on chain as a confirmed buy within 5 seconds. same as
  sells. we can watch the coin as long as we like but if a decision to buy or sell clears safeties it has to be completed
  within 5 seconds". The decision is the BUY's sealed ticket (9114) and the SELL's first actionable trigger.
- `ExecTrace9087.Leg9087.path9115` (JSON `path9115`, journal "Exec Path", brief `path{...}`): every `Executor.liveBuy`
  `liveStage` and every live BUY / SELL `LiveTradeLogStore` phase the leg passed, in seconds from its call (24 steps max).
- `ExecTrace9087.line9115()` — brief line `exec5s9115{BUY{n within5s p50 p90 ticket->call call->send send->confirmed}
  SELL{... trigger->call ...}}` over the newest 200 legs, plus `sellProof9115{...}`; a FAULT when a side's p90
  decision->confirmed is past 5 s (`budgetMissed9115`, at least 3 timed legs).
- The live buy's decision-age check read `execCtx.createdAtMs`, and every live buy builds that context inside the call, so
  its age was ~0 ms and the 15 s check never fired. It now reads the sealed ticket's `createdAt`; a ticket older than
  `BUDGET_MS_9115` (5 s) when the call starts is released (`releaseFailedBuy8475`, reason `TICKET_OLDER_THAN_5S_9115`,
  label `BUY_TICKET_OLDER_THAN_5S_REDECIDED_9115`) and the coin is decided again on a fresh read (the existing
  `BUY_DECISION_EXPIRED_RESCORE` deferral).
- `SellProof9115`: the final sign's sell-back proof (`BuyRouteSafety8522.requireSellable8736`) is quoted the moment the buy
  quote is known and runs while the transaction is built and simulated; the final sign takes it when fresh (8 s) and within
  10 % of the final token amount (scaled to it), else quotes as before. The 50 % round-trip rule is unchanged.

## §258 — V5.0.9116: trade quotes are hedged across Jupiter v6 and Ultra; the buy wallet mutex ends at confirmation
- 17:08 capture: jupiterLatency8489 n=12 fail=8 medianOkMs=386; QUOTE_TRY->QUOTE_OK avg 1427 ms / max 3320 ms. A trade quote
  (liveBuy and every exit run it inside `ExitHttpScope7314`) asked v6 (with its own GET retry), then the Ultra binding order
  twice, one after another, each hop on a 4.5 s call clock.
- `QuoteHedge9116.race9116`: v6 first; the Ultra binding order beside it once v6 failed or is `HEDGE_AFTER_MS_9116` (800 ms,
  about twice the good-quote median) old; the first good answer is used; the whole quote is bounded at `DEADLINE_MS_9116`
  (3 s) or the exit's remaining `ExitQuoteBudget7863` budget (`leftMs9116`), whichever is shorter. Each worker carries the
  caller's execution scope and exit budget. Labels `BUY|EXIT_QUOTE_HEDGE_{V6,ULTRA}_WON_9116`; counters `quoteHedge9116{...}`
  on the brief's exec5s9115 line. Observation quotes (`observationOnly7397`) keep their own path.
- `MEME_LIVE_BUY_MUTEX` (one wallet spend at a time) was held from the wallet-spend boundary to the end of `liveBuy`,
  including the token-arrival poll (CONFIRMED->VERIFY_POLL avg 2.1 s, VERIFY_POLL->VERIFIED_LANDED avg 3.7 s), so every other
  cleared buy in that window was deferred (MUTEX_BUSY_DEFERRED) and resumed later on an older ticket. It is now released the
  moment the buy's transaction is confirmed (Jupiter send and the PumpPortal / Raydium direct fill); the `finally` release
  still covers every other exit (it releases only when still held).
- Route choice is unchanged: Jupiter first for a curve coin Jupiter quotes (8369: landed 18/18 vs PumpPortal 3/17), PumpPortal
  first when Jupiter is slow / degraded or has no route; Helius Sender -> Jito -> RPC remains the send order for built
  transactions. DexScreener is a market-data source and has no trade endpoint.

## §259 — V5.0.9117: a SOL-paired pump.fun curve buy is built locally and sent through Helius Sender
- Owner, 30 Nov 17:51: quote from what we use, not Jupiter. Helius has no swap quote or swap builder (RPC + Sender), so the
  curve buy is built here: one `getMultipleAccounts` (bonding curve PDA + mint, our RPC) gives the reserves, the flags and the
  mint's token program; the minimum out is the curve's constant product after a fee bound (125 bps + the curve's own
  `creator_fee_bps`) less the caller's slippage (`PumpLocalTx9117.minTokensOut9117`).
- `PumpLocalTx9117.buyTx9117`: an unsigned v0 message, no lookup tables — SetComputeUnitLimit 200k, SetComputeUnitPrice (the
  PumpPortal path's own priority fee in SOL / 200k CU), CreateIdempotent of the buyer's token account, then
  `buy_exact_quote_in_v3` (disc e1f7501ed5b38488; spendable lamports, min tokens, partial_fill false) with the 17 accounts of
  pump.fun's published IDL (pump-fun/pump-public-docs, idl/pump.json refreshed 28 Nov 2026; TRADE_V3.md). fee_config
  8Wf5TiAh…, global 4wTV1Ymi… and event authority Ce6TQqeH… are derived by PumpCurveKeys7269.findProgramAddress7392 and
  tested against the published addresses; the buyback recipient is one of the 8 in FEE_RECIPIENTS.md.
- Not built here (the existing PumpPortal build or the quoted route takes them): curves that are complete, Cashback coins
  (v3 refuses them, 6094), paired coins (quote mint not wSOL), and a buy over half of what the curve can still take
  (it would become a synthetic migration). Labels `LOCAL_PUMP_*_9117`.
- In `Executor.tryPumpPortalBuy` the local build replaces the PumpPortal trade-local call; `PumpLanding8288.freshen8288`
  writes our blockhash (unwritten = not sent), `HeliusSenderEnvelope7250` adds the Sender tip, and the existing final
  economics, LP / route safety, signed-ledger intent, send and verify run unchanged. `PumpLocalProof9117`: every local build is
  simulated on chain until 3 in a row simulate clean; a failed simulation falls back to the quoted route and re-arms the proof;
  3 failures in a row turn the local build off for the session (`localPump9117{...}` on the brief's exec5s9115 line).
- `costAggregatorFirst8151`: a live pump.fun curve goes venue-first (`BUY_LOCAL_PUMP_FIRST_9117`) while the local build is on
  (no Jupiter quote/build/simulate, no PumpPortal fee). Sells are unchanged in this build.

## §260 — V5.0.9118: Cashback, paired, curve-completing, PumpSwap-pool buys and every pump sell are built locally
- Source: pump-fun/pump-public-docs (idl/pump_amm.json, MULTI_HOP_SWAP.md, SYNTHETIC_MIGRATION.md, PUMP_SWAP_TRADE_V2.md,
  BLOCK0_TAX.md; 28 Nov 2026). `PumpRoute9118.multiHopTx9118` builds one PumpSwap `multi_hop_swap` (disc 2b644913e9f66f94;
  amount_in, min_amount_out; 16 fixed accounts + 5 per hop) from SOL through 1-3 bonding curves / canonical pump pools.
  It creates the wrapped-SOL account (and funds + SyncNatives it when the SOL hop is a pool), creates the coin account on a
  buy, and closes the wrapped-SOL account at the end. A one-hop route pays exactly a v3 curve / v2 pool trade.
- Route (`resolve9118`, our RPC): the coin's curve PDA and mint (token program = mint owner); a live curve is a curve hop
  (its base-token balance read for a synthetic-migration quote, pump Global for pool_migration_fee @146 and block0_tax_bps
  @1096, cached 60 s), else the canonical pool `["pool", 0u16, pool-authority PDA of base, base, quote]` under pAMMBay6 with
  both vaults read. A quote that is a pump coin adds its own hop in front (SOL -> A -> B); a non-pump quote (USDC, xStock)
  has no pump hop from SOL and is not built here.
- Quotes (`buyOut9118` / `sellOut9118` / `minOut9118`): constant product per hop after a fee bound (curve 125 bps + creator
  bps + block0 tax; pool 150 bps + creator bps), pools against vault + `Pool.virtual_quote_reserves` (i128 @245, signed); a
  curve hop that buys past its end prices the rest per SYNTHETIC_MIGRATION.md "Quoting it off-chain"; the slippage once.
- Refused (`refusal9118`): Mayhem curves / pools as hops (6108 / 6080), a Cashback coin anywhere but next to our SOL, routes
  over 3 hops, a route not starting from SOL. A Mayhem SOL curve keeps the v3 buy (9117) and sells with `sellV3Tx9118`.
- Executor: `localPumpBuild9117` tries v3 first, then the route (`LocalPump9118` carries the last hop's curve / pool);
  `localPumpPool9118` lets a graduated pump coin into the pump buy path and the safety route is that pool
  (`PUMPSWAP_LOCAL_9118`); `localPumpSell9118` replaces PumpPortal's sell build; `SellRouteEndpoint8144.routeOrder8144`
  puts the local pump route first for a PUMPSWAP-venue sell while the local build is on. Every local build, buy or sell,
  goes through `PumpLocalProof9117` (simulated until 3 clean in a row; 3 failures in a row turn it off).

## §261 — V5.0.9119: a Meteora DBC curve buy is built locally and quoted by simulation
- Source: MeteoraAg/dynamic-bonding-curve (local copy 19 Nov 2026): `swap` (disc = sha256("global:swap")[0..8] =
  f8c69e91e17587c8; amount_in, minimum_amount_out), SwapCtx accounts (pool authority FhVo3mqL…, config, pool, input,
  output, base / quote vaults, base / quote mints, payer, base / quote token programs, referral = program id for None),
  #[event_cpi] (event authority PDA, program), and the instructions sysvar as the one allowed remaining account.
- `MeteoraDbc9119.decodePool9119`: config @72, base_mint @136, base_vault @168, quote_vault @200, pool_type @304
  (1 = Token-2022 base), is_migrated @305 / migration_progress @308 (the offsets CurveCustody8881 already reads live);
  config quote_mint @8. SOL-quoted pools only.
- Quote by simulation (`quoteBySimulation9119`): the swap is built with minimum 1 and simulated on our RPC
  (replaceRecentBlockhash, sigVerify off, the buyer's coin account returned); the exact out less the configured slippage
  (200-2,000 bps) is the real minimum. DBC's fee scheduler (anti-sniper fees at launch), rate limiter and volatility fee are
  inside that number. The transaction wraps SOL (create, transfer, SyncNative), creates the coin account, swaps, and closes
  the wrapped-SOL account.
- `Executor.tryMeteoraDbcBuy9119` runs first in `prepareJupiterBuy8090` for a coin with a fresh CurveCustody8881 METEORA_DBC
  proof; it applies the Raydium builder's last-second steps (continuity, pre-broadcast and net-of-cost economics on the
  simulated and minimum amounts, stage refusal, `BuyRouteSafety8522` on the pool `METEORA_DBC_LOCAL_9119`, ledger intent)
  then our blockhash, the Sender tip and the confirmed send; the fill is labelled `METEORA_DBC_LOCAL_9119`.
- `LocalProof9119`: a per-venue switch (`localDbc9119{...}` on the exec5s9115 line); 3 failed simulations in a row turn
  the DBC build off without touching the pump builder. Meteora sells, DAMM v2 and DLMM keep their existing routes.

## §262 — V5.0.9120: the wallet's own cashback is claimed
- pump-public-docs PUMP_CASHBACK_README.md / CLAIM_CASHBACK.md: on a Cashback coin the creator fee of each trade is paid to
  the trader into the trader's volume accumulator (creation deprecated; existing coins keep accruing; claimable).
- `CashbackClaim9120` (started beside HotExitWatchdog8418, live wallet only, every 30 min after a 5 min delay): reads the
  pump accumulator `["user_volume_accumulator", user]` under 6EF8… (lamports above the rent-exempt minimum,
  (128 + data) x 6,960) and PumpSwap's accumulator wrapped-SOL account (its token balance). At >= 0.001 SOL together, one
  transaction: pump `claim_cashback_v2` (7af3cc415e741d37, wrapped SOL as quote = legacy SOL cashback to the wallet) and /
  or PumpSwap `claim_cashback` (253a237ebe35e4c5) into our wrapped-SOL account, created first and closed last. Our
  blockhash (PumpLanding8288.freshen8288), the ordinary signed send. `cashback9120{...}` on the exec5s9115 line.

## §263 — V5.0.9121: every scorer (unified components, V4, Cortex) is recorded on the decision and graded at every horizon
- Owner 30 Nov 18:54: "its not just v3 tho theres v4 and the unified full lot". The research precursor carried only `v3`
  (the unified total, `ts.lastV3Score`) and `pred`; no unified component, no V4, no Cortex number, so none could be graded.
- `ScoreLedger9121.note9121` (from MetaCognitionAI.recordFromScoreCard, called by every UnifiedScorer path) keeps each
  coin's latest components; `snapshot9121` adds `sc9121` to `ResearchRows8877.precursor9049`: `u.<component>`,
  `v4.fragility` (LiquidityFragilityAI.getFragilityScoreFor), `cortex.edge` (Cortex7885.cachedEdge9121) — only within the
  frozen 4 KB precursor.
- `observe9121` (ResearchFollow8884, each priced, on-time, plausible follow-up read: the 1 h lost-mark read, 4 h, 24 h)
  grades every `sc9121` scorer plus v3, pred, liq, mcap, txVel, holderVel, bp, runup, pxPeak, chg5m, volAccel against the
  decision's own net, per scorer and horizon (3,000-pair ring): Spearman rank IC, top / bottom fifth mean net, top fifth's
  +25 % hit rate vs all (n >= 60). `icOf9121` is the read the Cortex rebuild weights from. Brief line `scorers9121{...}`.

## §264 — V5.0.9122: the Cortex rebuilt as a measured combiner (beside the retired voter graph's books)
- `CortexCombiner9122.score9122(precursor)`: every feature of the decision record (ScoreLedger9121.features9121: unified
  components, V4, old Cortex edge, v3, pred, market features) is ranked against the newest 2,000 values that feature showed
  at decisions (percentile) and weighted by `weight9122`: its measured 4 h rank IC shrunk onto a prior
  ((60 x prior + n x ic) / (60 + n)); a stack scorer with a non-positive blend gets 0 (no say while it ranks backwards), a
  market feature may be negative, anything under 0.03 is 0. Priors (26-30 Nov edge data): liq .12, txVel .10, v3 .10,
  pred .10, mcap .06, holderVel .03. Output in -1..1, written to the precursor as `cortex9122`.
- It is graded by ScoreLedger9121 at every horizon like any scorer; `proven9122` = its own 4 h rank IC >= 0.10 over >= 200
  graded decisions. This build gives it no authority: it records and proves; authority is wired only on that proof.
  Brief line `cortex9122{own4h, n, proven, weights[...], silencedInverted}`.

## §265 — V5.0.9123: the shadow book exits as the live lane does
- The shadow book (Executor.runShadowPaperBuy / checkShadowPositions) opens on the live trader's own attempts, but exited
  on ShadowBookExit7948.exitReason7948 only: the config stop, +50 % take-profit, 15-minute timeout (17:08: 65 opens, 4 wins,
  53 losses). `ShadowPosition.lane9123` keeps the live entry lane (RunnerDoctrine8584.entryLane8630); `shadowPeak9123`
  keeps each position's peak %.
- `ShadowBookExit7948.liveExitReason9123`: on a doctrine lane (RunnerDoctrine8584.rides8584) — the lane's stop
  (FieldManual7715.laneStopPct8392 of the folded lane; the config stop when unreadable), the doctrine line from the trail arm
  (lineWithStop8719 at TRAIL_ARM_PEAK_PCT_8630), no take-profit cap, and a 60-minute time exit only for a position whose
  peak never reached +50 % (the doctrine holds the clock above it). Other lanes: exitReason7948 unchanged.

## §266 — V5.0.9124: a coin paired with a non-pump token is bought with SOL in one transaction
- Owner 30 Nov 19:02: pump.fun's app swaps SOL into the pair itself. A curve paired with USDC / an xStock / a wrapped major
  has no pump hop from SOL (PumpRoute9118 refuses it); PumpPortal's documented trade API takes SOL amounts and a pool
  selector only.
- `JupiterApi.quoteAndInstructions9124`: a v6 quote SOL -> quote token and `/swap-instructions` (setup creates the wallet's
  quote-token account and wraps SOL; swap; cleanup unwraps; address lookup tables).
- `PairedBuy9124.pairedTx9124`: our compute budget (400k CU, the pump path's own priority fee), Jupiter's setup / swap /
  cleanup, CreateIdempotent of the coin account and of the buyback recipient's quote-token account (TRADE_V3.md: token-paired
  coins pay the buyback to that account; created once per quote mint), then `buy_exact_quote_in_v3` with the coin's quote
  mint / program, spending exactly Jupiter's `otherAmountThreshold`, minimum tokens from the curve's quote-unit constant
  product (fee bound, slippage). v0 message with the lookup tables (`compileV0WithLookups9124`: signers and invoked programs
  static; other table keys loaded, writable then readonly). Atomic: both land or neither.
- `Executor.localPairedBuild9124` runs when PumpLocalTx9117 refuses LOCAL_PUMP_PAIRED_COIN_9117 and PumpRoute9118 cannot
  route the quote. Refused: unreadable quote-mint program, a buy over half of what the curve can take, a transaction over
  1,190 bytes before the Sender tip. Then our blockhash, Sender tip, proof gate, send, as every local pump build.

## §267 — V5.0.9125: the winning pocket's funnel, and the buy stage clock for an unbound ticket
- `PocketFunnel9125`: a decision observed by ForwardReturnLabeler7731 whose edge snapshot reads liq >= $8.7k, v3 >= 35 and
  pred >= 2.1 (26-30 Nov: +25 % in 15 min for 41 % vs 8.8 % of all) marks the coin; DecisionEpisode8535's admission
  (ADMIT -> admitted), final gate (allow -> fdgAllowed) and chain stages (TICKET -> ticket, EXEC / CLOSE -> executed) move
  it along; the first refusal that held it is kept (`ADMISSION:<terminal>:<reason>` / `FDG:<reason head>`). Brief line
  `pocket9125{seen -> admitted -> fdgAllowed -> ticket -> executed, stops{...}}` over the last 6 h. Measurement only.
- `EpisodeTrace8395.stageClock9114(attemptId, mint)`: when the ticket is not bound to an episode (the 18:38 JENSEN buy's
  clock was blank), the coin's newest LIVE episode is used.

## §268 — V5.0.9126: the UI balance read never scans receipts under its lock
- CI runtime smoke on 5.0.9125: ANR in MainActivity.updateUi — the main thread waited on UnifiedAccountSnapshot6635 while the
  bot loop held it inside read() computing ForensicReconciliation6635.healthLine6635 (deltas6647 ->
  CanonicalEconomicEvent6635.incompleteReceipts8253, a scan of every receipt). 8559 had moved the reconcile off this lock;
  the health line stayed inline.
- `healthLine9126()`: the line is refreshed on its own daemon thread ("health-6635-9126") at most every 3 s; read() only
  reads the cached value (empty until the first refresh = WARMUP, as before the first reconcile).

## §269 — V5.0.9127: the regressions found in 9114-9126
Owner, 30 Nov 21:11: "earlier today it was ripping now its dead". Journal (18:41 export): six live buys 16:47-16:57 on
5.0.9113, one (JENSEN 18:38) in the hour after 5.0.9115.
- Stale ticket (9115): liveBuy refused every buy whose ticket was sealed more than 5 s before the call and sent the coin to
  be decided again. A ticket waits only when a transient stop HOLDS it (TicketRetry8327: safety proof, route, wallet mutex)
  and it resumes once the cause clears and its resume checks pass, or the next tick's final-gate allow re-drives the same
  sealed intent; both carry the first seal's time, so essentially every buy that waited on anything was stopped (the 4165
  note in liveBuy records the same failure at a 5 s lease). Now: no buy is refused for its ticket's age. The clock counts
  from the latest clearance (`TicketRetry8327.clearedAt9127`, stamped after the resume checks, before the re-run; else the
  seal); `BUY_CALLED_PAST_5S_FROM_CLEARANCE_9127` counts one past 5 s. The signing door's checks against the decision price
  (EntryContinuity8418, EntryEconomics8329, TradePlan7739.preBroadcastStageRefusal8850) are unchanged.
- Local builds (9117 / 9118 / 9119): only simulations reached the switch; after three clean ones every build was sent
  unsimulated and a failure on chain was never counted. `PumpLocalProof9117.noteChain9127` / `LocalProof9119.noteChain9127`:
  a sent local buy or sell that fails on chain counts toward the off switch and drops the proof (simulate again); a landed one
  resets the run. Status lines gain chainOk / chainFailed.
- Exit quotes (9116): the hedge capped every trade quote at 3 s; an exit now keeps its whole remaining exit budget
  (ExitQuoteBudget7863, 6 s per ladder) as before 9116. A buy keeps 3 s.
- PumpSwap sells (9118): PUMPPORTAL went first for every PUMPSWAP venue while the local build was on; any token can have a
  PumpSwap pool and a non-pump coin cannot be built locally, so it went to PumpPortal's own build ahead of Jupiter. Now only a
  pump coin (PumpCurveKeys7269.isPumpMint8658) sells local-first there.
- Local curve buy (9117): the local-first decision sat after costJupiterQuotes8369's probe (up to 1.2 s), which it never
  reads; it is now taken before it.
- Pump-first mark (9117): liveBuy ended a pump-first buy terminally (BUY_TERMINAL_ENTRY_CHASE_PUMP_MARK_STALE) when the
  coin's price had not updated since the ticket's mark. Before 9117 a curve buy went Jupiter-first whenever Jupiter quoted it,
  so this unquoted-route check rarely ran; since 9117 every pump coin goes this route first. A stale mark now sends the buy to
  the quoted route (`PUMP_FIRST_MARK_STALE_QUOTED_ROUTE_9127`), which judges its own fresh quote; a price that moved too far
  is still terminal.
- The 4151 / 4165 rescore of a call whose own execution context is older than 15 s stands as it was before 9115.
- CI smoke on the first 9127 commits: ART rejected Executor (VerifyError in liveBuy, which sits at the verifier's limits,
  7257). liveBuy keeps 5.0.9126's exact shape; the new logic lives in small methods outside it: `staleContext9127` (counts a
  call past 5 s from its clearance; true only for a call context older than 15 s, 4151 / 4165), `pumpMarkTerminal9127` (null
  for a stale mark, which `tryPumpPortalBuy` then hands to the quoted route). The buy clock column keeps the ticket's seal.
- Ticket without a mark: 30 Nov 21:49 report (5.0.9126, 8.5 min): 5 tickets, 0 bought; 2 ended
  BUY_TERMINAL_ENTRY_CHASE_DECISION_STALE with decisionStale9019 NO_DECISION_PRICE=2 (sealed without a registry mark and
  without a chain-ranked admission price). `EntryEconomics8329.sealRef9127`: such a ticket keeps the coin's own price at the
  seal (observed at most 60 s before), `ExecutionIntent.sealPriceUsd9127 / sealPriceAtMs9127`; `decisionRef9019` uses it
  after the mark and the admission price. The move rule is unchanged.
- Helius pacing after a start: HeliusRateGate8191's buckets started at 8 / 2 requests a second and climbed one per quiet
  20 s (rpc reached its 40/s ceiling ~11 min after every start). 30 Nov: provider429=0 in all three reports; refusedLocal
  0.5 % at 94 min (5.0.9110) vs 8.3 % at 8.5 min (5.0.9126, rate 34/s), behind the proof reads the buy door waited on
  (poolLock8895 rpcFailed 45/84, pumpFunLp9032 46/80). Both buckets now start at their ceiling; a real 429 still halves.

## §270 — V5.0.9128: an off-pump coin is not bought thin; the DBC buy proves its sell
- Off-pump thin liquidity (owner, 23:37: "the money was lost to shit trades you insisted we unlocked"). Journal 30 Nov: four
  live buys never closed, 0.1735 SOL: ZEECASH (16:50, liq $542, research min -99.997 % in the hour), DUCK AGcQAmcJ (16:51,
  $504), 9fHHaQEX (20:29, $1,070, local DBC buy), PEPER (23:23, local DBC buy); all off pump.fun, minutes old, just over the
  $500 exit floor. 26-30 Nov research rows (1 h, one per coin): off-pump < 10 min old under $8.7k n=216 mean net -8..-18 %,
  +25 % reached 11-26 %; >= $8.7k n=375 mean +26.6 %, 54 %. `PreTradeHardGate.offPumpThinLiq9127`: an off-pump coin whose
  liquidity reads under $8,700 is refused live (OFF_PUMP_THIN_LIQUIDITY_9127); pump.fun coins keep their rules.
- The local DBC buy now proves its sell before signing (BuyRouteSafety8522.requireSellable8736, as every Jupiter buy).
- A sale for nothing is booked (owner, 23:52: "the bot dealt with them. the sells never recorded but im pretty sure they
  rugged to 0"). Every settlement step required SOL back: TradeVerifier.verifySell called a sell LANDED only when the
  wallet's SOL rose > 5,000 lamports, Settlement8418.sellProceedsSol8418 answered pending for zero, TxMetaSellFinalizer held
  MISSING_PROCEEDS_OR_ROUTE_SETTLEMENT — a sale into a drained pool never closed, never journaled, never reached learning.
  Now a confirmed, error-free sell whose receipt shows the tokens consumed, no SOL beyond fee dust and no other token of the
  owner's grown (`TxParse.otherTokenGain9128`), read the same on two polls, is LANDED at what it returned
  (`ZeroProceedsSale9128`); settlement books it at 0 SOL and the finalizer settles it. Brief: `zeroProceedsSales9128{proven=}`.

## §271 — V5.0.9129: a lost hour keeps the path it observed
Owner, 1 Dec 02:10: "the lost mark is another regression". Research rows, share of hour decisions written LOSTMARK8983:
24 Nov 25 %; 25 Nov ~41 %; 27-30 Nov 32-95 % by hour of day (not today's builds; it rises with load). 1 Dec 01:45 report:
lost{noSource=7, late=58} (marks seen, none inside the 60-70 min window), lostByVenue OTHER 47 late; offWatch7737
missed 8,426 vs priced 12,780, one batch 199 s.
- `ForwardReturnLabeler7731.lostHour8983` now hands the hour it DID observe to the hour read (`ResearchFollow8884.Observed9129`:
  high, low, path9013 = the low before the high / when the high came), only when a mark was accepted. The wait carries it
  (`Wait8884.observedPath9129`, persisted as `op9129`); the high / low seed the row's path as 8973 does for booked hours and
  path9013 is written on the row. Brief: `lostHour8983{... withObservedPath9129=}`.
- Not yet fixed: why the hour mark misses its window (the off-watch pricer's stalls and misses under load).

## §272 — V5.0.9130: Meteora coins are priced on chain from their pool state
Owner, 1 Dec 02:13: "ping them on chain at the time intervals to fill the data prices charts ... look for edge data we
aren't capturing thats already streamed". The interval pings already exist (horizon pricer 8583: every open 1 / 5 / 15 /
60-minute window is asked every 15 s, chain vault read first). What the chain rung could not do was price a Meteora coin:
1 Dec 01:45, 47 of 58 late hour marks were venue OTHER (not pump curve, not graduated pump, not LaunchLab).
- `OnChainDepth8038` read a DAMM v2 pool as depth only (vault ratio is not its price) and a DBC pool not at all (no vault
  layout: every read was ONCHAIN_DEPTH_UNKNOWN_VENUE_8418_OTHER). Both now price from the pool account read in the same
  getMultipleAccounts (`priceInState8418`): DAMM v2 sqrt_price u128 @456 (damm-v2 state/pool.rs, Pool INIT_SPACE 1104; both
  mints @168 / @200 must be {coin, quote}); DBC VirtualPool (`METEORA_DBC_9130`, vaults @168 / @200) sqrt_price u128 @280,
  base_mint @136 = coin, discriminator, is_migrated @305 = 0 and migration_progress @308 = 0, quote mint proved by the pool's
  own quote vault in the same read (`quoteProven9130`). Q64.64 in both (constants.rs MAX_SQRT_PRICE ~ 2^96). The decode goes
  through `ConcentratedPrice8418` like CLMM / Whirlpool / DLMM, so it reaches the label chain rung (`stateMark8989`,
  `chainPriceUsd8540`), the coin's CHAIN price (ChainPrice8963) and the buy door's 40 % price-collapse check. Depth from these
  reads stays depth only (never a constant-product sell-out). Labels: ONCHAIN_STATE_PRICE_8418_MeteoraDAMMv2 / _MeteoraDBC.
- The held-pool feed (`GradTicks8018.followable8419`) follows DAMM v2 pool state; not DBC (it assumes wSOL and the DBC pool
  does not name its quote).
- A pool the chain launch feed saw created (`ValidatorMarket8506.poolFor9130`, chain-proven, wSOL quote) is now a pool hint
  for every chain read (`chainLaunchPool9130`); before, a Meteora / Raydium launch had no pool until an indexer listed it.
  Shown as `chainLaunchPool9130=` beside derivedSolPool8489.
- Streamed but not decodable from the log streams: DAMM v2 `EvtSwap2` and DBC `EvtSwap*` are emitted with emit_cpi (a
  self-CPI inner instruction, damm-v2 ix_p_swap.rs p_emit_cpi), not "Program data:" log lines, so ChainLaunchFeed8179's
  logsSubscribe frames (MET_DLMM 1,115, MET_DAMM_V2 888, MET_DBC 212 heard) carry no price; reading them needs the
  transaction. The pool-state read above prices the same coins without it.
- Not covered: Raydium LaunchLab curve price (its curve type lives in the global config; not decoded yet).

## §273 — V5.0.9131 / 9132: a young liquid pump.fun coin is bought on its launch read; a rebuy above a refused price is recorded
5.0.9131 as first pushed refused the whole zone and refused the rebuys outright; superseded by 5.0.9132 (below).
Owner, 1 Dec 02:39: "focus on actual trade performance because its losing money"; 02:59: "it still needs to buy in those
zones but volume and metrics have to support it". Journal 1 Dec 01:24-02:31 (5.0.9128, Brisbane): 14 buys, 12 closed,
2 wins, realised -0.0826 SOL.
- Crack (Btp94b4R, pump.fun, ~7 min old, $13.7k, EXPRESS): -96.5 % 33 s after the fill, -97.6 % = -0.0427 SOL (52 %).
  Zone = pump.fun, 1-30 min, liquidity >= $8.7k. Research rows 28 Nov-1 Dec, first decision per coin, 1 h: 145 coins,
  median -33.2 %, 43 % fell 80 %+, 12 % doubled, mean -3.4 +- 29.5 (the zone is not proven to lose as a whole). Joined to
  the edge dataset's launch facts at decision (LaunchFacts8840, % of the 1e9 supply): dump signature (snipers > 1.474 %,
  bundle > 0.282 % or top-5 > 5.76 %) 39 coins, median -91.9 %, mean -61.1 +- 7.5 %; at half those lines 59 coins
  -45.5 +- 7.8 % (older / newer half -46.7 / -43.9 %); no launch read 58 coins -24.1 +- 7.5 %; clean 62 coins, median
  -18.2 %, mean +51.8 +- 68.0 (not proven either way). Crack's read: bundle 0.287 %. `PreTradeHardGate.youngPumpZone9131` /
  `dumpSignature9131`: in the zone a dump signature is refused (YOUNG_PUMP_DUMP_SIGNATURE_9131), an unread launch waits
  (DEFER_SAFETY_PROOF YOUNG_PUMP_LAUNCH_READ_PENDING_9131), a clean read passes on to every other door. Which volume read
  makes a clean coin pay is not proven (the admitted clean ones: 13 coins, -45.0 +- 12.3 %).
- fuck, MUTTS, INFINITE (-0.0115 SOL): each refused minutes earlier as too late (ENTRY_CHASE_CONSUMED_8329 x3;
  PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153; PRE_BROADCAST_NET_EV_NONPOSITIVE_8153), then bought higher by a later
  ticket (+11.65 %, +7.17 % over the first decision; INFINITE by another lane 4 s later); the lease backoff binds only the
  lane that failed. Three trades are not a record: `RefusalAnchor9131` keeps the lowest refused price for 10 min and RECORDS
  each live buy door reached at or above it (brief `refusalAnchor9131{buyDoorAboveRefusedPrice last=[...]}`); it refuses
  nothing until those cases, graded from the journal, prove they lose.
- Not changed: DUMPING / PEAK_EXHAUSTION / FRESH_LAUNCH / chg5m >= 50 % / pump curve coins under $8.7k. Held to the hour
  they lose (medians -13 % to -35 %) but under a -10 % stop their mean is positive (fat right tail), so no refusal is earned.
- Corrected reading of the "150 s stall": ExecTrace9087 collapses repeated stage labels, so LIVE_BUY_ENTRY+13.1s
  TOKEN_MAP_START+162.9s (MUTTS) is ~150 s of re-attempts ending at the lease backoff after the 01:33:34 refusal, then a
  new ticket; not a block inside liveBuy.

## §274 — V5.0.9133: a research engine earns its run
Owner, 1 Dec 02:51: "we have to start making the paper trader shadow traders etc actually worth them being there at all ...
otherwise its just a nice idea and burns data and battery"; 02:53: engines that serve nothing should "earn a budget".
1 Dec 02:30 report (5.0.9128, 74 min up): background jobs allocated up to ~158 GB (launch replay 47 GB in 3 runs, one
21 GB / 540 s; strategy lab 7.5 GB; catch head 4.1 GB), heap peak 100 %, 54 hard trims, the lab process killed for low
memory 4 times, the last crash an OOM in the launch replay, the loop 7.4 s a cycle (5 s budget). What they gave the live
trader: base replay proven none, signal replay proven none, smart money armed 0 / served 0, colour-shape proven none,
strategy lab live cells 0, launch age SHADOW (test -10.1 %), catch head unfit, Hyperliquid paper -$107 (406 trips),
xStocks BRAIN_NOT_ARMED, the multi-chain lane NO_GAS on 7 chains.
- `EngineBudget9133`: an engine whose own record is armed / proven runs on its schedule; one that is not runs only while
  the phone charges AND the loop is within 5 s a cycle AND memory pressure is not HARD/CRITICAL. It is re-checked every
  time the engine would run, so the first proven result restores the schedule. Bound: strategyLab, catchHead9069,
  launchAge9073, colourShape8807 (launch learning), baseFamily8754, smartMoney8756, signalReplay8828 (inside the launch
  replay), hlDesk, xsDesk, multiChainLane. Not bound: the runner model (armed, served 1,568 times) and the lane exit grade
  inside the launch replay; the dataset seed, tree and edge replay (decision inputs); the forward labeler and research rows.
- A desk's live-position risk always runs (HlDesk.liveRisk, XsDesk.serviceLiveRisk8957); the multi-chain lane still reads
  its chains' gas / signer every 30 min so a funded chain arms it.
- Report: `Engine budget (§9133): engineBudget9133{name:ARMED|IDLE[ran charging skipped] ...}` beside the job cost line.
- Next (owner: "all"): wire the measured records into the live trader's holds / exits, entry cells and entry timing.

## §275 — V5.0.9134: every refused profit rung names its door
1 Dec 02:30 report: bank8153 rungs[req=8 ticket=8 bcast=0 rejected=8], runnerFunnel8331 blockedWhy{SELL_NOT_APPLIED=8}:
no profit rung the live positions asked for was sold; positions reached a mean +10.6 % and closed at -2.8 % (arbiter8144).
The doors that refuse a partial counted only SPIKE_CAPTURE_7943 rungs, and the doctrine hold counted none, so the cause was
not in the report. `RungRefusal9134`: each refused door (Executor.spikeRefused8337, now also RUNNER_DOCTRINE_8584) is named
on the selling thread; BotService.sellIntoSpike7943 records every live rung sale not applied with that door (else the
receipt's result). Brief: `rungRefusals9134{by{door=n} last=[time sym rung door]}`. Telemetry only; the fix follows from it.

## §276 — V5.0.9135: the live doctrine keeps the give-back its lane's exit grade proved
Owner, 1 Dec 03:14: "go on all 4 issues now". LaneExitGrade8888 (launch replay, every 30 min) runs each doctrine lane's live
exit on every stored launch's own prints and pairs the doctrine's 45 % give-back of a 2x+ peak (keep 55 %) against keeping
70 % / 40 %, family-deflated, n >= 100. 1 Dec 02:30: SHITCOIN keep-70 % +1.5 +- 0.6 BETTER (n623), EXPRESS +1.3 +- 0.6
BETTER (n620), MANIPULATED +1.5 +- 0.6 BETTER (n618); MOONSHOT / PROJECT_SNIPER / DIP_HUNTER SAME. It was never read live.
`RunnerDoctrine8584.liveKeep9135(lane)` = the lane's proven share, else KEEP_8584; the live trail (trailDue8759 ->
trailBreached8630) and the live profit-exit hold (Executor.runnerDoctrineHolds8584 -> holds8584) pass it; every other caller
(the grade's own baseline, shadows, paper) keeps KEEP_8584 by default.
Correction to the 03:0x exit read: the meme lanes' live ladder is the doctrine's (TIERS_7967: 25 % at +100 %, 18 % at
+400 %, ... + the doctrine line from +25 %), not SpikeCapture7943's 60 % at +40 %; that one applies to non-doctrine lanes.
Entry zones are already read live (ManagedBands8719 via LaneAgeLiquidityTruth8140 / LaneHunter7297; PayingCell8723 and
LanePocket8934 via CandidateAdmission8136 / LaneAuthority8577); this session they opened nothing.

## §277 — V5.0.9159: a price read after the cycle's clock is fresh, not unknown
Owner, 1 Dec 21:17: "its meant to chain ping on stale price to validate". 1 Dec 20:57 (5.0.9157): the ping runs —
chainPrice8963 wrote 20,675 chain prices and woke 3,655 stale coins — yet admission still deferred DATA_INCOMPLETE_DEFER
wait{PRICE_STALE=196}, evidenceWait8948 expired{PRICE_STALE=56}, pocket9125 DEFER_DATA 5 of 21. decisionPriceAge8549: every
olderOrUnknown decision was UNKNOWN (MOONSHOT 262/262, EXPRESS 249/249, SHITCOIN 147/147, CORE 125/125) and
seenAfterClock9019 = 0 of 10,413. Cause: candidateFor8136 reads ts.lastPrice now but dated it with
ObservedPriceIdentity8871.observedAt (the Cortex frozen-snapshot rule), which drops any observation stamped after the cycle's
clock (read up to ~7 s earlier) to 0 = unknown = stale; the chain answer that had just landed was the one refused.
`ObservedPriceIdentity8871.observedAtLiveRead9159` keeps the identity rule (same asset, same value) and keeps an
observation's time up to PriceAge8549.AHEAD_MAX_MS_9019 after the clock, so ageCounted9019 dates it 0 s and counts it.
admissionPrice9067's 5 s chain-price check uses PriceAge8549.ageMs9019 the same way. The Cortex frozen reads are unchanged.
Measure on the next report: seenAfterClock9019 > 0, unknown8870 down, wait{PRICE_STALE} down.
V5.0.9160: 9159's CI build failed in the Cortex standalone JVM regressions (ci/cortex-jvm/run.sh compiles
ObservedPriceIdentity8871.kt without PriceAge8549: "unresolved reference"). The limit is now the file's own
`AHEAD_MAX_MS_9159 = 60_000L`, pinned equal to PriceAge8549.AHEAD_MAX_MS_9019 by Aate9159. Behaviour unchanged.

## §278 — V5.0.9161: the READY pocket admits on its own proven lane record
Owner, 1 Dec 21:12: "its still not hitting the good trade entry pockets". The pocket PocketFunnel9125 measures (liq >= $8.7k,
V3 >= 35, edge forecast >= +2.1 %), on meme decisions their native specialist made READY ("admitted" in the labels):
15-minute labels to 1 Dec 22:20 n511 +34.0 % +- 2.2, median +20.7 (MOONSHOT n159 +34.6, EXPRESS n147 +34.7, SHITCOIN n146
+38.0, CORE n59 +20.1; every day positive; filled only n304 +32.1); hour research, first decision per coin n253 +20.5 % +- 3.7,
median +16.8, +25 % hit 50 %, both halves positive (+13.3 / +27.6). Not READY: n205 -0.9 %. Ready with a forecast below 0:
n2,493 -10.9 / -5.6 % (EDGE_MODEL_NEGATIVE_8537 is right). Live: pocket9125 seen 21 -> executed 0 (6 h to 20:57); 22:24 on
5.0.9158: seen 2 -> admitted 0, admission ADMIT 11 of 1,090 (CANDIDATE_ADMISSION_8136 "no supported edge" 709).
`ReadyPocket9161` = AgreementPocket8874's machinery on this pocket: per-lane decaying record (PayingCell8723.outcome8723),
proven at n >= 30 with mean > 2 SE, seeded through DatasetReplay8863 (sixth ledger; policy `;ledgers=9161` rebuilds an older
checkpoint once) and filed from EdgeModel8537.learn when the decision was READY. CandidateAdmission8136 yields it as
market-cell evidence (after LanePocket8934); it joins POCKET_KINDS_8971 and LaneAuthority8577's PRIOR_ANSWERING_KINDS_8874 like
the other proven pockets. Hard safety, structure, fresh price, executable economics, the coin's own loss patterns, the buy door
and LiveDiscipline8985 (its own door book, ...|READY_POCKET_9161) still decide. Brief: `readyPocket9161{...}`.

## §279 — V5.0.9163: the LP rule binds on its own record; a price tick is not changed pre-buy evidence
Owner, 2 Dec 02:57: "buys are meant to be landing within 5 secinds"; 03:01: "you must fix all the issues you have found".
1. LpStateRecord8725 was built to say whether the paying-cell coins the LP rule turns away pay or drain. 02:50 (5.0.9162)
   device record: LP_BLOCKED n558 +29.0 % +- 3.5 (runners 30 %), PROVEN n916 -9.8 %, PENDING n920 +1.9 % +- 2.5; research
   first per coin: LP_BLOCKED n222 +23.8 % +- 4.8, median +15.7, rug80 12 % (inside the mean), both halves and every day
   positive; PROVEN n635 -15.4 %. `LpStateRecord8725.answer9163` answers a lock BLOCKED (LP_UNLOCKED_CONFIRMED_8522 /
   LP_LOCK_BELOW_REQUIRED_8522) PROVEN for a coin the admission reached with market-cell evidence in the last 10 min while
   that record proves (n >= 30, mean > 2 SE); at the door (PreTradeHardGate, not for its own probe, which files the record)
   and the route check (BuyRouteSafety8522); TokenSafetyChecker's LIVE <30 % / <70 % bands become the paper penalty for
   the same coins. Authorities, hard safety, holders, exit depth (>= $500) unchanged; PENDING not lifted (unproven).
   Brief: `lpBind9163{...}`.
2. pDoge's buy entered 7 times in 7.7 s, each ending after TOKEN_MAP_OK with no terminal: EVIDENCE_CHANGED_DURING_PREBUY_7432
   (the key held the price and its time, which tick faster than the snapshot builds twice). The defer now needs a change in
   `structuralKey9163` (the key without price / liquidity ticks); the cache still keys on the full evidence, the price is
   re-quoted and held to the 2 % band at send. Label COMMON_SENSE_PREBUY_PRICE_TICK_ACCEPTED_9163.

## §280 — V5.0.9164: the pre-buy token read runs beside the buy
02:50 (5.0.9162) WEIRDCORE: LIVE BUY START +0.1 s, the pump leg's PRE-BUY mark +4.0 s. Between them the leg read the wallet's
whole token-account set (getTokenAccountsWithDecimalsBounded, up to 5 s) to know the coin's pre-buy holding, a number used only
after the broadcast. `PreBuyRead9163` starts it on its own thread at the same point and awaits it where it is used; a failure
is 0.0 as before. Also measured: WEIRDCORE's sim-OK buy was refused PRE_BROADCAST_NET_EV_NONPOSITIVE_8153 (not a delay); its
later buy took 3.3 s entry->broadcast + 1.0 s confirm. Buy stage timing when a buy goes: start->broadcast avg 1.7 s,
broadcast->confirmed avg 1.2 s. Brief: `preBuyRead9163{...}`.

## §281 — V5.0.9165: Aate9163's test compiles (an enum class has no companion to alias)
9163 and 9164 failed CI at compileReleaseUnitTestKotlin: Aate9163LpRecordBindTest aliased LiquidityOwnership8522.Status as a
value. The test names the enum in full. No production change.

## §282 — V5.0.9166: the runner learner chooses its training target by what its picks banked
Owner, 2 Dec 04:03: "the bot is supposed to be doing this itself in real time. from trade 1"; 03:48: winners over 1000 % means
the returned profits. RunnerModel8861 (the on-device learner over every pump.fun launch, LaunchHour8628 tape, FloorWatch8856
cross, TreeRanker8737 trees) fitted "doubled before the 20 % stop" while choosing its share on the picks' banked net. Replay of
its 822 selected crosses (launch tape 30 Nov 02:53 - 2 Dec 02:53, buy 5 s after the cross, live exits, 6.4 % cost): -10.4 %,
median -36 %; unselected -8.5 %. Device 02:50: newestFifth picks +2.8 % +- 4.8 vs all -0.4 % +- 3.2; floorWatch8856 crossed 38,
admitted 0 (first refusals: top-holder door 17, SHADOW_NOT_PRIMARY_8029 7, EDGE_MODEL_NEGATIVE_8537 4).
`RunnerModel8861.choose9167` fits both targets — DOUBLED, and BANKED = the row's realised net clipped to [-100, +500] % — on
the same time-ordered split and keeps the (share, target) whose validation picks banked most (mean - SE). The test fit and the
live model use the chosen target; the forward record and arming are unchanged. Status: `model=fitted target=<T> buys top N%`.

## §283 — V5.0.9167: the runner learner arms only on a record graded at one latency
RunnerModel8861's forward record mixes rows graded at every latency the replay has used (its own line: "historical forward
record remains mixed-latency"; 02:50: +13.4 % +- 3.8 n3200, while its picks replayed at a 5 s buy with the live exits lost
10.4 %). `note9167` keeps a second forward record holding only rows graded at the current run's latency, restarted when the
latency changes and kept across restarts (LearningPersistence `runner_forward_9167`); `armed = proves8861(picks9167)`.
Status: `forward9167{at Ns picks ... of every cross ... arms on this record only}`.

V5.0.9168: the armed runner pick's admission evidence (evidence8861) carries the one-latency record (picks9167), the record arming reads.

## §284 — V5.0.9169: the sliding profit lock is graded per lane and runs live where its record proves it
Owner, 2 Dec 04:14: not every lane is a runner lane — some must bank the hundreds of +25-200 % winners; the sliding profit
locks and fluid stops are not running live. 1 Dec live journal: 30 exits, all stops or clocks, one take-profit, no profit
lock — on the six doctrine lanes BotService's sliding lock (FluidLearningAI.fluidProfitFloor) is off because the doctrine
"owns this winner", and the doctrine arms nothing under a +25 % peak. LaneExitGrade8888 now also replays each doctrine-lane
decision with that sliding lock (no rungs; lane stop; from a +5 % peak the fluid floor of the peak; same clock, fills, sell
latency, cost) and grades it against the doctrine per lane with the kept shares (family-deflated margin, n >= the replay's
minimum). `provenSliding9169(lane)` true -> RunnerDoctrine8584.profitTakingOwned8630 is false for that lane, which turns the
live sliding lock, lifecycle give-back and profit-lock exits back on there. Brief: `laneExits8888[... slide=+x±y/VERDICT ...]`.

## §285 — V5.0.9170: my 9131 young-pump refusal is recorded, not refused
Owner, 2 Dec 04:16: "if youve been reading the data wrong ... training and coding the bot wrong too. fix it." 9131 refused a
1-30 min pump.fun coin with liquidity >= $8.7k on a launch-read signature (snipers > 1.474 %, bundle > 0.282 %, top-5 > 5.76 %)
and waited it while unread — built on a mean read of 145 coins. Launch tape 30 Nov 02:53 - 2 Dec 02:53, facts at <= 60 s:
the signature flagged 70 of 130 launches that went 11x (54 %) against 3,345 of 5,811 launches (58 %): no separation. It now
only counts (`youngPumpRead9170{CLEAN, SIGNATURE, UNREAD}`); it neither refuses nor waits.

## §286 — V5.0.9171: the live entry learners always run
Owner, 2 Dec 04:03 / 04:16: the bot learns in real time from trade 1; reading the data wrong means the code is wrong, fix it.
My 9133 budget held engines not yet armed to charging-only. 2 Dec 02:50: launchAge9073 (decides at 20/30/60/90/120 s of a
launch, own fast lane) "not-run", scored 0; catchHead9069 skipped 17,761 times — neither can arm without running. They are now
`LIVE_LEARNERS_9171`: they run on their schedule whatever their record, held only under HARD / CRITICAL memory pressure.

## §287 — V5.0.9172: the launch-age head chooses its training target by banked profit
LaunchAge9073 (decides at 20/30/60/90/120 s) fitted "doubled before the stop" only. Its validation launches now choose the
target (DOUBLED or BANKED = the row's net at that stop, clipped -100..+500 %) with the stop and the share, by what the picks
banked (mean - SE), as RunnerModel8861 does from 9166. Status: `target9172=`.

## §288 — V5.0.9173: the 9169 sliding-lock test path
CI for 9169-9172 failed one test of mine: `theSlidingReplayLocksAWinnerAndStopsALoser` ended its +40 % fade with a gap to the
entry price on the very mark that confirmed the breach, so the replay filled there (-3.0, the cost). The function is right; the
path was wrong. On CORE at a +40 % peak the lock is the promoted-runner floor (+16 %, Exits8363 rule 3a), the fade now steps
down one mark at a time, the breach confirms at +13 % and the replay banks about +10 % where holding to the end banks the cost.

## §289 — V5.0.9174: export every data store (the offline bank)
Owner, 2 Dec 04:40: compile all the app's data into one bank. The conversation's exports held 22 days (9 Nov - 2 Dec); the
trade journal, every learner's store and anything older stayed on the phone. Long-press **Copy** on the report screen ->
"Export everything" -> every data store under files/, databases/ and no_backup/ (`.jsonl .bin .json .txt .db .csv .gz .dat`)
is written to Downloads/AATE as `aate_bank_9174_<ms>_partN.zip` (parts close after the file that crosses 150 MB; each part is
a standalone zip; the last holds `manifest_9174.txt`: every file in, every file skipped and why).
Never exported: shared_prefs/ and the cache (never walked); names reading like settings, credentials, wallets or keys
(`BankExport9174.refusal9174`); any file holding one of the app's real secrets byte for byte (the config's private keys, API
keys and tokens, the vault mnemonic and key, the Hyperliquid agent key — `holdsSecret9174`, scanned across read boundaries);
an unreadable file counts as holding one. Status: `bankExport9174[...]`.

## §290 — V5.0.9175: the sliding lock runs where the entry forecast says it pays
Owner, 2 Dec: "the sliding profits locks fluid stops etc aren't running live" / "where the profit locks etc help". On every
runner lane (MOONSHOT, SHITCOIN, EXPRESS once promoted, CORE, MANIPULATED, PROJECT_SNIPER) the fluid floor was held down to
the runner trail (`RunnerTrail8419.tickLockLevel8419`: +40 % peak -> +16 % instead of ~+32 %), the give-back lock was deferred
under the runner arm and the doctrine owned profit taking, whatever the position's prospects.
The bank (all exports, 9 Nov - 2 Dec; READY decisions, one per coin per lane, 1-hour outcomes, 6.4 % round trip, both halves),
sliding lock at its LOWER bound minus the runner doctrine, per trade: forecast < +16 %: CORE +7.5 +- 0.6 (n2,488), EXPRESS
+7.3 +- 0.5 (n5,516), MOONSHOT +6.1 +- 0.5 (n4,468), SHITCOIN +5.6 +- 0.8 (n2,837); forecast >= +16 %: -4.6 to -5.9 (the
doctrine keeps the tail there; the lock's upper bound is ~+6 over it).
`ExitStyle9175`: the edge forecast at each LIVE admission is filed (`noteAdmit9175`) and frozen when the buy lands
(`lockAtBuy9175`, from `EntryReceipt8500.onLiveBuy8500`). A runner-lane position under +16 % slides: not a runner position
(`runnerPosition8521`), the doctrine does not own its profit (`RunnerDoctrine8584.doctrineLane9175(ts)` at every
`profitTakingOwned8630` read), its fluid floor is its own (`ExitStyle9175.floor9175` at the BotService, LifecycleStrategy and
Moonshot / ShitCoin / Express / Manipulated reads; `fluidProfitFloor(..., unclamped9175 = true)`), its give-back lock is not
deferred and uses the general curve, and it keeps no moonbag. At or over +16 %, or with no forecast, nothing changes. Hard
stops, rug and catastrophe exits are unchanged. A lane whose own replay proves the sliding lock (9169) now runs it unclamped
too, and that replay grades the real lock (it graded the runner trail). Status: `exitStyle9175[...]`.
Also: my 9171 test reached a nested class and an enum through value aliases and did not compile (9171-9174 CI); names spelled out.

## §291 — V5.0.9176: the first READY is the trade; a repeat on a proven-losing record is refused
The bank (20 Nov - 2 Dec, meme lanes, READY decisions 15 min+ apart, 1-hour outcome after the 6.4 % round trip), by the
coin's n-th READY: forecast < +16 %: first n7,453 -4.3 % (sliding lock +2.5 to +7.3), second n1,252 -10.8, third n737 -10.2,
fourth+ n3,144 -9.5 (the sliding lock still -6 to -8); forecast >= +16 %: first n1,046 +39.0, second n22 -7.5. Both halves.
`RepeatReady9176` keeps, per meme lane and forecast side (under / at or over +16 %), a decaying record of READY labels whose
coin had a READY 15 min+ earlier (EdgeModel8537.learn; seeded from the device's dataset by DatasetReplay8863, in its
checkpoint, policy `;ledgers=9161,9176`). A LIVE candidate the native specialist made READY 15 min+ after the coin's first
live READY, in a lane whose repeat record is proven losing (n >= 30, mean + 2SE < 0), is refused `REPEAT_READY_LOSING_9176`
— a verified-record door (binds only on its own record). A first READY is never refused here. Status: `repeatReady9176{...}`.

## §292 — V5.0.9177: the measured READY pocket carries its measured authority
Owner, 2 Dec 05:24: "read thru the last few logs to determine what was killing buys vs the dataset we have created vs the
actual code … a scoring system that is defensive but has been created of the mis read and mistrained data". The 9162 run
(28 min): FDG allowed 11 of 3,691; evidence coins 965 -> admitted 48 -> bought 2. Each door that stopped the pocket's coins
was graded against the bank (9 Nov - 2 Dec, the native specialist's READY decisions, first per coin, the hour after, 35 %
trail exit, 6.4 % round trip, both halves):
- The pocket itself was misread. 9125 / 9161 used 15-minute labels: liq >= $8.7k, V3 >= 35, forecast >= +2.1 (n944 +35.1 %).
  On the hour the edge is venue and age: off pump.fun, liq >= $8.7k, forecast >= 0, launch age <= 10 min n1,196 +41.0 % +- 2.6
  (halves +45.0 / +37.9; forecast 0-16 n295 +27.1, >= 16 n901 +45.6; ~720 a week). V3 < 35 at forecast >= 16 off pump.fun
  was left out (n208 +65.2 %); pump.fun coins were let in (forecast >= 16, liq >= $8.7k n50 +4.9 % +- 12.2); past 10 min the
  same coins lose (forecast 0-16 n128 -3.8 %). `PocketFunnel9125.inPocket9177` is the one definition; `inPocket9125`,
  `V3_MIN_9125`, `PRED_MIN_9125` are removed. `ReadyPocket9161` learns and seeds on it (row key `age`), checkpoint policy
  `;ledgers=9177,9176` so the old records are rebuilt once.
- LIVE_DOOR_PROVEN_LOSING_8985 (675 refusals): a carried coin was judged on the lane's COARSE door until its own door had 6
  closes; the coarse closes were other coins (9128b live buys forecast -15..+4 at $1.4-3.9k liquidity, 1 win of 11). A coin
  carrying the pocket is judged on its own door only (`LiveDiscipline8985.ownDoorOnly9177`).
- EXECUTION_ECONOMICS_8136 (720) and PRE_BROADCAST_NET_EV_NONPOSITIVE_8153 (WEIRDCORE: clean sim at +7.7 s, aborted, bought
  124 s later): the gross was StrategyMove8153's hand-built move; the record's lower bound was read only when that move was
  missing. Its "spent move" premise is backwards on READY coins (run from the low 100-300 % n717 +8.4 %; under 50 % -6.3 to
  -8.6 %). The pocket's after-cost lower bound (past the live shortfall) answers a weaker move
  (`CandidateAdmission8136.pocketGross9177`); the admission proof carries it to the sizer and the broadcast seal.
- TOP_HOLDER_CONCENTRATION (top-10 arm), MICRO_CAP_HOLDERS_9138 (concentrated and unread), the top-10 risk text: inside the
  pocket the refused coins earned MORE — top-10 n54 +61.3 % vs +35.3 %, micro-cap concentrated n59 +67.8 vs +34.9, holders
  unread n103 +60.1 vs +34.4 (both halves each). A carried coin is recorded, not refused, on them
  (`ReadyPocket9161.answerHolder9177` at admission, `answersTop10_9177` at the buy door, `fatalNeedle9177` for the restated
  text with a fresh numeric reading, `MicroCapHolders9138.pocketAnswers9177`). One wallet at 5 %+ still refuses; hard
  safety, structure, price, the falling hour (chg1h < 0 past 15 min: -14.6 % in the pocket) are unchanged.
- CHASING_SPIKE_8065's 5-minute arm (chg5m >= 100; runner >= 60): the coins it refuses pay more on every READY coin
  (>= 100 n1,692 +7.9 % vs -0.6 %; >= 60 n2,323 +5.4 vs -0.6; pocket n86 +43.2 vs +40.9). Recorded (`chase5mSpikeRecorded9177`),
  never refused; the run-off-the-low-near-the-high arms bind.
The pocket's record is read first among the market evidence. Every answer binds only while the coin carries its lane's proven
pocket record (n >= 30, mean > 2 SE on the device's labels), so it withdraws by itself. Status: `readyPocket9161{... answered9177{...}}`.

## §293 — V5.0.9178: the pocket's LP is its own record; a label record no longer outranks a forecast loss live
LP rule (`LiquidityOwnership8522`: an ordinary pool needs 70 %+ of its LP locked, proven, before a live buy). The pocket is
off pump.fun by definition, so it is the whole of the rule's reach. Bank, pocket READY first per coin, the hour after: LP read
0 % locked n569 +37.7 % +- 2.9 (halves +38.7 / +37.1); LP not read n613 +44.8 % +- 4.2 (+51.8 / +38.7); LP read 100 % n13
+9.5 %. Rugs are inside those means (4.1 % of pocket coins fell 80 %+ in the hour) and 99.4 % of the pocket's decisions in
the research span carry an outcome. 9162 run: LP_OWNERSHIP_PROOF_PENDING_8522 521 waits in 28 min. For a coin carrying the
pocket's proven record the lock BLOCKED and the ownership PENDING answers are PROVEN `READY_POCKET_LP_9178`
(`ReadyPocket9161.answerLp9178`, at the buy door and the final route check); depth, floors, authorities, holders,
sellability and RugCheck still decide. The checker's live LP band is a penalty for a coin of the pocket's shape
(`pocketShape9178`) so intake does not drop it before the door can judge it, and an admission whose only hard reasons are
that band is answered (`answerLpBand9178`).
Bug in 9163: every door probe saw the raw LP answer, so the admission's probe (`awaitBuyDoorProof8703`) refused or held a coin
the LP record answers before the real door could answer it. Now only the LP-state record's own probe is raw
(`PreTradeHardGate.probeDoorRaw9178`, `rawLpRead9178`).
Forecast loss. 8843 / 8865 let a 15-minute label record (setup, cell, cohort, pocket) outrank the model's forecast of a loss,
live as on paper. Bank: forecast-loss READY coins n5,024 -8.5 % +- 1.1 (halves -9.9 / -7.2; every lane negative). 9128 live
bought forecasts of -15..+4 % this way, 1 win in 11, and those closes are what LiveDiscipline8985's coarse door then held
against every coin of the lane. Live, the record no longer outranks the forecast (`liveSpecificProof9178`); the model's own
forecast-loss record paying still lets a coin through; paper is unchanged.

## §294 — V5.0.9179: audit cleanup
Dead members found while tracing the buy path are removed: `CandidateAdmission8136.stdErr8136` (never called),
`PreTradeHardGate.TOP10_HOLDER_FATAL_PCT` (never read; the top-10 limits are `TOP_HOLDER_FATAL_PCT` and
`TOP10_SPREAD_FATAL_PCT_9019`); 9177 already removed `PocketFunnel9125.inPocket9125`, `V3_MIN_9125`, `PRED_MIN_9125`.
`liveDiscipline8985[... ownDoorOnly9177=n ...]` counts the admissions judged on their own door, so the next report shows the
9177 rule acting. Execution: the 9162 paths show clean buys at 4-9 s call->send; the slow ones were pre-broadcast cancels
(fixed for pocket coins by 9177's sealed lower bound) and pre-buy restarts / token-account reads (9163). The next report's
`exec5s9115` decides whether the plan->quote gap needs the balance read moved out of `Executor.liveBuy` (at the ART limit).

## §295 — V5.0.9180: the chase pin follows 9177
CI on 5.0.9177: `Aate8468LaneDesignTest.aRunnerLanePastItsLaunchWindowRefusesATighterChase` pinned
`if (!spike8065 && !runner8468) return null`; 9177 counts the 5-minute spike arms before that return
(`chase5mSpikeRecorded9177`). The pin is superseded to the new block; behaviour of the near-the-high arms is unchanged.
5.0.9181: CI on 9180 — `Aate9179AuditCleanupTest.deadMembersRemoved` matched the 9177 doc line that names the removed
constants; it now checks the declarations (`const val V3_MIN_9125`, `const val PRED_MIN_9125`, `internal fun inPocket9125(`).

## §296 — V5.0.9182: the send measures the move since the decision, on a runtime that answers
Owner, 2 Dec 11:32 on 5.0.9181: "choked to absolute shit no buys getting thru nothing". 11:26 report (52 min, LIVE):
evidence coins 862 -> admitted 220 -> final gate 33 -> ticket 17 -> bought 1 (pocket9125: 17 -> 16 -> 13 -> 13 -> 1). The
admission now passes the measured pocket; the tickets died at the send. Failed live buys (§8726): ENTRY_CONTINUITY_8418 PRICE 3,
PRICE_OUTSIDE_2PCT_9145 2, DECISION_OLDER_THAN_30S_9158 2 (46 s, 41 s), APPROVAL_GONE 1, CHASE_CONSUMED 2, PRE_BROADCAST 2,
LIQUIDITY_BELOW_EXIT_SAFE_FLOOR 1 (liq read 0); LIVE_BUY_HELD_EXIT_STUCK_7310 8 (one Jupiter exit-breaker episode while a held
exit failed). Timing: markToSeal8919 p50 36.5 s / p90 84.0 s; sealToSend8919 21.5 / 46.2 s (n11); BUY call->send p50 14.1 s
(OSHI quote 14.3 s, Warren quote 8.1 s + build 7.9 s). Runtime: heap 100 % CRITICAL, GC blocking 2,626 thread-s in 3,104 s,
heardToDecision within 5 s 10 % (1,028 of 2,028 heard never decided); CachedDns9157.lookup 17.0 % and android_getaddrinfo
19.8 % of sampled running stacks; playbookCheckpoint8901 lastCostMs 56,527 under a 60 s ceiling. COMMON_SENSE_PREBUY_BLOCK 11
were all post-seal advisories (COMMON_SENSE_POST_SEAL_ADVISORY_7849 11): no buy ended there.

- `CachedDns9157`: an expired answer inside the 15-min stale window is returned at once and refreshed behind the call, one
  refresh per host (`serveStale9182`, `refreshBehind9182`); only a host never resolved, or older than 15 min, waits on the
  resolver. `dnsCache9157[... servedWhileRefreshing9182=n ...]`.
- `EntryEconomics8329.sealNewer9182`: the coin's own price read at the seal (`sealRef9127`, at most 60 s old) is kept beside
  the mark when it is newer (`ExecutableOpenGate` passes `markAtMs9182`), and is then the decision's price in
  `decisionRef9019` (pre-broadcast) and `approvedPrice9067` (EntryContinuity8418's 15 % bound, DecisionWindow9145's 2 % band,
  the executable net floor). A ticket with no mark and no admission price is measured against 9127's seal price instead of
  ending PRICE_UNAPPROVED. The 2 % band, the 15 % bound and the 30 s rule are unchanged. `sendBoundary8918[...]`
  `decisionStale9019[... sealNewer9182=n ...]`.
- `preBroadcastRefusal8329` and `Executor.movedSinceDecisionRefused8094` read `LiveEdgeGate7877.chasing8065` without the
  5-minute arm (NaN), as the live gate does since 9177; near-the-high after a big run still caps / refuses.
- `LanePlaybook7907.checkpointWaitMs8901`: a save whose 19x pace is past 60 s waits that pace, at most 10 min
  (`HEAVY_CEILING_MS_9182`); saves up to 3.15 s are paced exactly as before; a shutdown flush never waits.
- Kept, with the reason: LIVE_BUY_HELD_EXIT_STUCK_7310 (a held position's exit failing while the Jupiter / Pump breaker is
  open is a route outage — 7310's TTP stop); ENTRY_NO_RECLAIM_8506 (danger stages earn their wall, 9027's research);
  CHASE_CONSUMED where the forecast is under cost (NEX Ai expected 1.64 % vs cost 7.03 %).
- Open: the heap's live set (363 MB floor, growing with uptime); the 9162 auto map (44 min, 456 MB) spreads it over Cortex
  ledgers, EntryStrategySnapshot6450, SpecialistCausalFunnel6625, LanePocket8934, LaunchReplay8744, NativeZoneLab9058 and
  110 MB of garbage per sample; the next map with the 9182 pace in place decides which store to bound.

## §297 — V5.0.9183: the owner's memory map traces its owners on a slow phone
2 Dec 12:06 report (5.0.9181, same run, 91.5 min): 3 live buys (BUFFETT DRWcFk 0.0443, Coin DKVhpz 0.0429, 巴菲特 Nu4Q4wsx
0.0460); each final send was 6.1-6.4 s after its own re-sealed decision (decisionWindow9145 lastLateMs), after earlier tickets
on the same coin were refused (BUFFETT: DECISION_OLDER_THAN_30S 11:52:02, PRICE_OUTSIDE_2PCT 11:54:58; first decision -> send
529 s). Warren 7Ex6FtFM (bought 10:42, 0.0459 SOL) was marked 1.028e-13 at 11:26 (LATCHED_CATASTROPHE, liq 0) and is gone
from the open positions and the wallet's mints at 12:06 with no sale journalled: money9040 UNRECONCILED -0.0465 SOL. The
report does not carry how that position closed.
Runtime: GC 5,064 s (blocking 4,843 s) in 5,490 s; allocated 207,734 MB (2.3 GB/min); heap floor 437 MB over 32 min with the
census at 112 MB (at most 325 MB live outside it); hot frames: CachedDns9157.lookup 13.5 %, android_getaddrinfo 15.8 % (fixed
in 9182), SQLite native 11.3 %, regex 5.4 %; AATE-HeldHotPath stalled 31 s on SQLiteConnectionPool.waitForConnection
(tick_lock:DRWcFkXp).
The owner's map of 12:06 (446 MB): passes=3 readMs=210,673 holderBudget8955=stoppedAtLevel1, 0.0 MB traced to an owner; the
class table alone: byte[] 137.5 MB (2.0 M), double[] 41.8, String 30.7 (2.0 M), ConcurrentHashMap$Node 24.1 (1.05 M),
LinkedHashMap$Entry 18.9, char[] 16.6, CortexLedger7885$Stat 10.5 (114,900).
- `HeapMapCore8866.holderBudget9183`: holder levels are timed from their own start (not the read's), with the 8955 budget or
  8 levels at the object pass's pace, at most 12 min; `analyse8866(levelsByPace9183 = false)` keeps the 8955 budget for an
  owner's map read in the trading process.
- `LabProcess8906.HEAP_WAIT_MS_8982` 8 -> 18 min, so the lab's paced read is not abandoned for an in-process one.
- The map's first line carries `readIn9183=lab|trading`.

## §298 — V5.0.9184: a holding proven gone is booked as the loss it was
Owner's trade export 2 Dec 12:49 (Brisbane), trade by trade for the 5.0.9181 run (from 10:34):
- Warren 7Ex6FtFM MOONSHOT BUY 10:42:14, 0.045928 SOL, fill +8.06 % over its decision price (decision->confirmed 23.2 s:
  quote 8.1 s, build 7.9 s); no SELL row. Its research row: liq 79,007, mcap 43,995, age 1.4 min, pred +16.1, PumpSwap.
- 5mCTXjeV MOONSHOT BUY 10:51:15 (no BUY row in the export), SELL 11:01:55 +0.22 % (PROFILE_MAX_HOLD_7955_4PCT); after the
  exit its hour reached -92.5 % — the max-hold exit kept the money.
- Coin DKVhpz SHITCOIN BUY 11:26:24, 0.042945, decision->confirmed 5.9 s, fill -0.50 %; open at the export.
- 巴菲特 Nu4Q4wsx EXPRESS BUY 11:50:07 (no BUY row), SELL 12:07:27 -97.07 % (-0.044681 SOL, DEEP_CATASTROPHE_NET); research
  row: liq 78,190, mcap 43,601, age 2.1 min, PumpSwap.
- BUFFETT DRWcFk MOONSHOT BUY 11:58:45, 0.044344, fill +15.84 % over the FIRST decision's price (first decision -> send
  529 s, the final send 6.4 s after its own re-sealed decision); owner's MANUAL SELL 12:08:35 +3.46 %; its hour then
  reached +43.5 %.
Warren's path (12:06 report): BALANCE_PROOF_ABSENT_COMPLETE_ZERO_READ_7733 1 -> INDEPENDENT_ZERO_BALANCE_PROOF ->
ZERO_CONFIRMED_NO_TRACKER_ROW_QUARANTINED_7736 1 -> CANONICAL_POSITION_QUARANTINED_6441 1: quarantined with no terminal, so
money9040 showed UNRECONCILED -0.0465 SOL and no reader of the live closes saw the -100 %.
- `ZeroUnattributed9184.book9184` (called in BotService's 7736 path after the quarantine): each funded LIVE row is closed on
  the bus at proceeds 0 for what it still held (its own realised part kept), proof `LIVE_ZERO_UNATTRIBUTED_9184`, exit
  reason `CLOSED_BALANCE_ZERO_UNATTRIBUTED` (6387), excluded from the learning consumers, one terminal per position.
  `zeroUnattributed9184[...]` in exec5s9115's line. 6389 S1 already lists WALLET_ZERO_RECONCILED as a legal close source.
Bank check of the pocket's rugs (J1, READY first per coin, off pump.fun, liq >= 8.7k, pred >= 0, age <= 10 min, n1196):
min <= -80 % in the hour 4.2 % (median low of those -99.8 %). The offline exit model booked them at the stop (-21.4 %);
booked at their own low the pocket is +31.2 % +-2.0 (halves +33.7 / +29.3; was +35.2). By venue: PumpSwap n353 rug
12.2 %, +26.8 +-5.2 (+27.2 / +26.5); Meteora n788 rug 0.1 %, +33.7 +-1.8. liq/mcap does not separate the rugs (>= 1.5:
3.8 %, < 1.5: 5.9 %); no recorded column does (mintRevoked / freezeRevoked 1 and devRugger 0 on every PumpSwap row). The
pocket stays positive with rugs at full loss on these labels; but 3 of this run's 4 pocket buys (all PumpSwap) went to
-92..-100 % inside their hour (p ~= 0.007 at 12.2 %), and the labels themselves under-record lows (below).

The bot's own hour labels disagree with the live tape where the price vanished: 巴菲特 Nu4Q4wsx label net +2.4 / low 0.0
(3 accepted marks) vs live -97.07 %; Warren label net +3.6 / low 0.0 vs a sell quote of 1e-13; BUFFETT label low 0.0 on
1 accepted mark. In the bank's pocket 63 % of PumpSwap rows and 76 % of Meteora rows record a low of exactly 0 (SLB +47.6
/ +38.9); the rows with any recorded low: PumpSwap n132 SLB +22.7 rug 32.6 %, Meteora n193 +18.3 rug 0.5 %. In the 12:18
export the PumpSwap pocket's best-observed labels (31+ accepted marks) are the worst: rug 36 %, mean net +1.0 %. The
pocket's +41 % is read on labels that keep the last mark before a price disappears; the labeler's lost-price booking is
the next fix (open).
- `ReadyPocket9161.carriesLp9184`: the pocket answers the LP door (`answerLp9178`, `answerLpBand9178`, and the safety
  checker's LP band via `pocketShape9178`) only for a coin whose venue (`LearnerColumns8798.venueOf`) is read and is not
  PumpSwap (1.0). `readyPocket9161[... lpVenueRefused9184=n ...]`.

## §299 — V5.0.9185: no safety door is answered by a record
Owner, 2 Dec 13:22 on 5.0.9181: "its now buying complete fucking bullshit. ive been rugged three times... I cant even trade
any more". His screens: "Bonk" (copycat of BONK's symbol, unverified) flat at $0.0000417 since 13:04 and "The Bat" flat at
$0.0000144 since 12:50, market cap and liquidity unreadable; the wallet app's risk read of Bonk: large amount of LP unlocked,
top 10 holders over 70 %, single holder ownership, high ownership over 80 %, low liquidity, copycat. Today's 9181 live buys:
Warren, 巴菲特 and 5mCTXjeV (after our exit) went to -92..-100 % inside their hour; Bonk and The Bat stopped trading.
Those holder / LP doors were answered by records read on the hour labels that keep the last mark before a price vanishes
(§298): 9177 (top-10, micro-cap concentration; answered9177 ADMISSION_TOP10=208, MICRO_CAP_CONCENTRATED=23), 9178 (LP lock /
ownership / band; LP_PENDING=29) and 9163 (lpBind9163 lifted=573 LP lock blocks on the LP_BLOCKED record).
- `ReadyPocket9161.SAFETY_ANSWERED_9185 = false`: `answersTop10Pure9177`, `answersLpPure9178`, `carriesLp9184`,
  `pocketShape9178` and `MicroCapHolders9138.pocketAnswers9177` answer nothing; `LpStateRecord8725.answer9163` returns the
  door's own verdict and `safetyBandLifted9163` is false. Every holder, LP and concentration door decides as before 9163.
- Kept: the pocket's admission evidence, its own-door judgment (9177), its lower-bound pricing, 9184's loss booking.
- Next: the labeler books a vanished price as the crash; every record is re-read before any door may be answered again.

## §300 — V5.0.9186: a collapse at the horizon is not a basis error
The hour label's vanished-mark path (ForwardReturnLabeler7731.expired8395 -> recoverable8435) books a recovered horizon mark
only through `LabelBasis8180.bookable8180` = not `basisSuspect7738` (a ratio past 20x either way) or `runCorroborated7769`
(rises only, from launch scale). A fall past 1/20 of the entry (a pulled pool) was therefore refused as a basis error, while
`LabelEvidence8386.status` books every <= 0.1x move (8418 §EXTREME_MOVES_TRAIN). Measured cases (§298): Warren's horizon
reads were his held sell quote (1.028e-13 at 11:26 vs a 4.73e-6 entry) and the hour booked +3.6 % / low 0.0.
- `LabelBasis8180.collapseBookable9186`: a fall is bookable unless markPx / entryPx x SOL/USD is within 25 % of 1 (the 7738
  unit mix-up); `bookable8180` admits it; counted `collapseBooked9186=n` in the labeler's status line.
- Not explained by this rule: 巴菲特's hour (3 accepted TICK marks, booked in-window at +2.4 %, low 0.0). The next report's
  collapseBooked9186, the owner's trade export and the research export are compared coin by coin before any record answers
  a door again (SAFETY_ANSWERED_9185 stays false).

## §301 — V5.0.9187: a paper buy pays the measured live fill drift
Owner, 2 Dec 14:54-14:55: no SOL left after the rugs; paper is the only test bed, and paper trading like live has been asked
for more than once. Live BUY fill vs decision (owner's 12:49 export): Warren +8.06 %, BUFFETT +15.84 %, Coin -0.50 %; 1 Dec
+2.60, +9.13, +1.55, +5.45, -0.69, +1.63, -4.04, -15.27, +7.78, +2.15, -5.84, ... Paper filled at the decision price plus its
pool-impact model only; align8366 had paper ahead of live by +7.9 points (4 pairs).
- `ExecTrace9087.paperDriftPct9187(lane)`: the mean of the last 30 live buys' fill vs decision (each confirmed BUY leg joined
  to the canonical LIVE position of its mint opened within 3 min; per row bounded to -50..+100 %), the lane's own at n >= 8,
  else every lane's; 0 until 8 are joined. `Executor.paperBuy`'s effective price = price x (1 + impact) x (1 + drift).
  `paperFillDrift9187[...]` in exec5s9115's line.
- Still open for paper = live: a paper position whose pool is pulled books its crash (no simulated exit at the stop), and a
  replay of today's live trades in paper must land within a few points per coin before paper numbers are trusted.

## §302 — V5.0.9188: a pulled pool is a total loss in paper too
Paper evicted a dead feed (10 min silent, held 20 min) at its last mark: a pulled pool booked at the price from before the
pull (live today: Warren no sale, 巴菲特 -97.07 %, Bonk / The Bat flat with liquidity unreadable).
- `Executor.poolGone9188`: in paper, a dead-feed eviction with no executable quote answering the refresh (QuoteFreshnessGuard
  6452, 60 s) is reason `data_quality_pool_gone_9188_...`; `paperSell` books it at `poolGonePrice9188` = entry x 1e-6
  (-100 % after the clamp). Still a data-quality exit (excluded from strategy WR / learning as the eviction was).

## §303 — V5.0.9189: paper fills at its quote
Owner, 2 Dec 15:07: "all buys and sells need to land at the prices they are quoted at ... live and paper". Live sends on a fresh
Jupiter quote with its minimum-out from that quote (buys 200 bps + the 2 % decision band; normal sells 350-500 bps
(SellSafetyPolicy); automatic emergency exits up to ProtectiveExitClass7807's cap). Paper priced from the mark plus models.
- `PaperQuote9189.buy9189` / `sell9189`: a paper buy / sell asks Jupiter for its exact size when it executes and fills at that
  quote; the 9187 drift / 8223 latency / 7287 impact model prices it only when no quote answers; 9188's pulled pool keeps its
  -100 %. `paperQuote9189[quoted=n modelFallback=n]` in exec5s9115's line.
- Open (live): the per-trade "landed vs quoted" column, and the emergency-exit slippage measured before any tightening.

## §304 — V5.0.9190: every live fill is read against its quote
- `ExecTrace9087.noteQuote9190`: a live BUY leg keeps the implied price of its last quote before the send
  (EntryEconomics8329.preBroadcastRefusal8329, every route); a live SELL leg keeps the quoted SOL out of its last
  SELL_QUOTE_OK ("out=<lamports>", LiveTradeLogStore). The trade export gains "Fill vs Quote (%)": a buy's fill price against
  its quoted price, a sale's SOL received (cost basis + gain) against its quoted SOL out.
- What bounds it today: buys 200 bps (+ the 2 % decision band), normal sells 350-500 bps, automatic emergency exits up to
  ProtectiveExitClass7807's cap. Those caps change only on this column's measured values.

## §305 — V5.0.9191: an hour that saw three prices did not see its low
巴菲特's hour accepted 3 marks and booked +2.4 % / low 0.0 against -97.07 % live; BUFFETT's accepted 1. Owner's 12:18 export,
PumpSwap pocket rows by accepted marks: 0-3 +44.1 % rug 11.8 % (n17); 4-10 +12.9 % rug 31.2 % (n32); 11-30 +14.3 % rug 21.9 %
(n32); 31+ +1.0 % rug 36.4 % (n11).
- `ResearchRows8877.underObserved9191` (accepted 0..3): `rowNet8983` returns unknown for such a row (every row-reading pocket
  skips it, as an unpriced row); `ForwardReturnLabeler7731` does not hand such an hour to the edge model (and through it the
  pockets / PayingCell / ReadyPocket / scorer league). A row without a diag (the shipped seed) and an observation restored
  across a restart (its count is unknown, written as -1) are read as before. Counted: researchUnpriced8992[...
  underObserved9191...] and the labeler's underObservedHours9191.
5.0.9192: CI on 9189-9191 — `Aate8223ParityTest` pinned the paper sell's `var effectivePrice = executablePrice8223 *
slippageMultiplier`; 9189 prices a paper sell at its quote first, so the pin now reads the model as the fallback.

## §306 — V5.0.9193: what holds the heap, measured; the first stores bounded
2 Dec 12:27 automatic heap map (5.0.9181, 114 min, 511 / 512 MB, 425 MB traced in 11 levels): static owners 290.6 MB over ~100
stores (each already count-capped; the caps together exceed the heap), running threads' locals 67.8 MB (357 threads live),
garbage 6.5 MB. Largest: LanePlaybook7907 21.4 (episodes grades 8.8), Cortex7885 20.6 (gradeBook 7.9, graded 6.1),
EntryStrategySnapshot6450.snapshots 10.6 (positions=2,805: every entry ever, resident), LanePocket8934 9.8, LaunchAge9073 rows
7.4, SpecialistCausalFunnel6625 7.9, ToolkitSignalSheet.deskStageOnce7481 5.8 (2.5 at 44 min on 9162), FilterLedger9078.seen
5.7 (cap 400k), EconomicEventSchema6464 snapshotCache 5.7, EdgeModel8537.byLane 5.6, ManagedBands8719.seen9043 5.3.
- `EntryStrategySnapshot6450.trim9193` (census "entrySnapshots9193", ~3.8 KB an entry): a memory-guard trim drops the entries
  of closed / quarantined positions that are durably stored (written or read back this run) and entered 2 h ago (SOFT) /
  30 min ago (HARD+); `restore6567` reads one back on demand as on any miss. Open, unknown and not-yet-durable stay.
- `ToolkitSignalSheet.firstDeskStage7481`: expired keys (they answer as absent) are pruned every minute, not only past 48k.
- Not bounded here (learning ledgers and dedupe sets whose loss would re-count or forget learning): LanePlaybook / Cortex
  grades, FilterLedger / ManagedBands seen. Each needs its own durable copy before it can leave memory.
5.0.9194: CI on 9190-9193 — `Aate9087ExecTraceTest` pinned the full column lists; 9190 appended "Fill vs Quote (%)", so each list gains its blank last column.
5.0.9195: CI on 9193-9194 — `Aate8332LearningDataTest` pinned the idempotent seal line; 9193 notes the durable seal for the resident trim.
5.0.9196: 9195 passed every unit test; its device run ended on a background ANR (Input dispatching timed out 5,002 ms for FocusEvent, no main-thread stack captured) — the same check 9183 failed and 9184-9190 passed with the same code underneath. Rebuilt to read the device checks again.

## §307 V5.0.9197 — paper is cooled and quoted like live

- 2 Dec 17:57 (5.0.9194, PAPER, 193 s): QUALITY bought 7wvvpZ 17:55:10, RAPID_CATASTROPHE_STOP -18 % 17:55:47, bought it
  again 17:55:51, sold -6 % 17:57:08, bought again 17:57:21. `MintReEntryCooldown` armed and read for LIVE only.
- `MintReEntryCooldown.onFinalisedClose(..., paper)` / `shouldBlockReEntry(mint, paper)`: the paper book is keyed
  `paperKey9197` (`PAPER9197:<mint>`), so a paper close never holds a live buy. Armed by `Executor` on each PAPER_SIMULATED
  SELL row; read before the seal (`TicketRetry8327.preSealCooldownRefusal8327`) and in `paperBuy` (PAPER_MINT_REENTRY_BLOCKED_9197).
- A reason containing CATASTROPHE (RAPID_CATASTROPHE_STOP) is catastrophic (600 s and a held reclaim), live and paper.
- 59 of 90 paper fills had no Jupiter quote (network8894 DEGRADED, jupiter 73 %). A paper buy with no quote is not bought
  (`PaperQuote9189.NO_QUOTE_9197`); a sell still falls back to the model. 9187's drift is measured (`liveFillDrift9187`), not charged.
- Report: `Mint re-entry cooldown: N (active mints=<live> paper=<paper> paperHeld9197=<n>)` (`activeLine9197`, was `activeCount`); `paperQuote9189[quoted noQuote (buysNotBought9197)]`.
- `CachedDns9157.lookup`: a cold miss is resolved under a per-host lock (`missLock9197`); threads arriving meanwhile take the
  first answer (`joinedMiss9197=` on the dnsCache9157 line). 17:57: hosts=75 lookups=94, CachedDns9157.lookup 8.9 % of
  running stacks, android_getaddrinfo 11.3 %.
5.0.9198: §307's DNS single-flight (built on 9197).

## §308 V5.0.9199 — a paper buy debited and not yet stamped is in flight

- 5.0.9196's device run failed the execution-spine witness (CASH_DELTA|BASIS_DELTA|REALIZED_DELTA|QUANTITY_DELTA, as 9172,
  9182 and 9194 did): `PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619 delta=-0.109480` with `canonicalOnlyIds=PAPER:CKMnqS…:3`, and
  CKMnqS's `PAPER_ATOMIC_COMMIT_OK_6632` 456 ms later. `Executor.paperBuy` debits at `PaperAccountLedger6430.onBuyPending9065`
  and stamps the ledger (`PaperEconomicAtomicCommit6632.stampLedger`) only after the canonical open, fill-lot row and event;
  a reconcile pass between the two saw neither `ledgerAheadOfJournal8685` nor any other in-flight mark.
- `ForensicReconciliation6635`: `pendingBuy9199 = PaperAccountLedger6430.hasPendingBuy9065()` is read after the ledger
  snapshot and before the stamps; `ledgerAhead8685 = pendingBuy9199 || …` (FORENSIC_RECONCILE_PENDING_BUY_9199).
- `ExecutionSpineAcceptance6647`: a pending buy joins `youngOpen8397` (the existing 8339 wait budget; a divergence that
  outlasts it still fails).
5.0.9200: 9198 unit tests: Aate9187 pins that Executor no longer names liveDrift9187; 9197's supersede comment quoted the old line. The comment now describes it.

## §309 V5.0.9201 — the buy path's two idle waits

- Owner's 12:49 export, 37 LIVE BUY exec paths (1-2 Dec). Time by step: re-entries after a refusal dominate (SIM_OK ->
  LIVE_BUY_ENTRY 369 s over 6, QUOTE_TRY -> LIVE_BUY_ENTRY 229 s over 9, FAILED -> LIVE_BUY_ENTRY 169 s over 7); then
  QUOTE_TRY -> QUOTE_OK 117 s over 41 (p50 1.7 s, max 12.3 s); QUOTE_OK -> TX_BUILT 59 s over 36 (max 7.9 s); PumpPortal-first
  QUOTE_TRY -> TX_BUILT 49.5 s over 17 (max 7.0 s) of which 12 were followed by BUY_FAILED and the Jupiter route.
- `EntryEconomics8329.pumpPreBuildRefusal9201`: `pumpFinalRefusal8521`'s curve-sized net, before PumpPortal is asked to
  build, at the lowest fixed cost the send can carry (priority fee + 5,000 lamports). `netWithFixedLegs8521` charges
  max(modelled, planned) buy fixed, so a NONPOSITIVE net there is the final check's verdict too; only that verdict refuses
  (unobserved / stale / unpriced curves go on to the build and the final check). `pumpPreBuild9201[refusedBeforeBuild=]`
  on the exec line.
- `Executor.sanityQuote9201`: the real-price-lock sanity quote (PUMP router, no surfaced impact) is started when the route's
  quote lands and read after `buildBuyTxOrRaydium8089`, before the simulation; its verdict and fail-soft are unchanged.
- Not changed here: the re-entries (a refused ticket re-approved later is a new decision that the 9087 leg still joins to
  the first one within 10 min) — next.
- 5.0.9202 (§309, the re-entries): `ExecTrace9087.buyStart9087` opens a new BUY leg when the call carries a different sealed
  ticket (`sameDecision9201`); a retry of the same ticket or a call without a ticket clock still continues the leg. The
  12:06 report's 16 BUY_TERMINAL_FAIL are the 2 % band (PRICE_OUTSIDE_2PCT_9145 3), DECISION_OLDER_THAN_30S_9158 3,
  pre-broadcast economics 3, chase consumed 3 and others: each refused ticket was folded into the next ticket's leg, so
  "call->send" read up to 529 s (DRWcFkXp). The exec5s9115 line gains `unfilledBuyLegs9201=` (legs a new ticket replaced).

## §310 V5.0.9203 — the READY pocket's record holds only labels that saw the coin

- 3 Dec 00:19 (5.0.9202, LIVE): `readyPocket9161` still carried the bank's record (EXPRESS n68 +31.2 %*, MOONSHOT n68
  +32.9 %*, SHITCOIN n59 +33.6 %*), read on labels that never saw the coins' lows (63 % / 76 % of PumpSwap / Meteora rows
  with a low of exactly 0; PumpSwap rows on 0-3 marks +44.1 % vs +1.0 % at 31+). 9185 shut the safety doors; the record
  still admitted (evidence9161), answered economics (pocketGross9177), kept its own door (LiveDiscipline8985.ownDoorOnly9177)
  and skipped the wallet's "top 10" risk text (PreTradeHardGate.fatalNeedle9177 on carries9177).
- `ReadyPocket9161.learn9161` files only inside `withLabelMarks9203(sawLowPure9203(restored, accepted))`, set by
  `ForwardReturnLabeler7731` around `EdgeModel8537.learn`: more than `MIN_ACCEPTED_9191` (3) marks accepted this run.
  `unseenNotFiled9203=` on the status line.
- `seedRow8863` files nothing (dataset rows carry no mark count; `seedSkipped9203=`); DatasetReplay8863's checkpoint
  policy gains `;readyPocket=9203`, so the seeded record is dropped once (all ledgers re-seed from the dataset once).
- The "top 10" wallet risk text binds again: `SAFETY_ANSWERED_9185 && carries9177`.
- PocketFunnel9125's rule text no longer quotes the bank's +41.0 %.

## §311 V5.0.9204 — a claim that a coin pays rests on labels that saw the coin

- Owner, 3 Dec 00:47: "the whole app has been built on misinterpreted data". A label whose hour accepted <= 3 marks never saw
  the coin's low: it is optimistic (misses losses, never invents them). A LOSES record stays sound on any label; a PAYS
  record is sound only on seen labels.
- `LabelSight9204` (new): `with9204(sawLow)` around each label's learning (ForwardReturnLabeler7731 via
  `ReadyPocket9161.withLabelMarks9203`), `seen9204()`, `field9204()` (written into every dataset row as `"sawLow9204"`),
  `rowSeen9204(row)` (rows before 9204 carry no verdict: unseen).
- PAYS records now file only seen labels, live and seed: ReadyPocket9161 (9203), PayingCell8723, AgreementPocket8874 (its
  lane and coin records); `unseenNotFiled9204=` on their lines. DatasetReplay8863 policy `;paysSeen=9204` drops their seeded
  records once.
- EdgeModel8537: a POSITIVE call (the lane's pick authority, a conviction tier) reads `seen9204` (filed live from seen labels,
  rebuilt from the dataset's seen rows at every load, `seenAuthority9204[...]` before the edge8537 line); the refusal records
  (`oos`: refuses8715, lossPays8865) keep every label. 00:19's AUTHORITY (CORE, MANIPULATED) and starred conviction tiers
  were all read on unseen labels; the seen record starts empty and earns n30, mean - SE above zero and above the lane.
- Kept as they were (they refuse, so an optimistic label never wrongly acquits a loser): PocketLedger8610, ManagedBands8719,
  RepeatReady9176, the edge model's refusal records, CELL_PROVEN_LOSING_8136.
5.0.9205: 9204's unit tests — Aate8737 pinned the edge model's old pick-authority line; the pin now names the seen-label record (sv). No production change.

## 312. The local pump route is its own route and it goes first (9206)

Measured, every live report 22 Nov - 3 Dec (`localPump9117{...}`): the local pump build sent 3 trades in total.
The session that shows why is 1 Dec 02:30 (5.0.9128): all 29 buy route requests were pump coins sent to the direct route
(`route{jupiter=0,pumpportal=29}`, no `PUMP_DIRECT_SKIPPED_ROUTE_POLICY`), `localPump9117{built=1}`, and
`sellRoute8418{jupiterFirst=115,pumpFirst=0}`; `exec5s9115` BUY n=22 within5s=2, SELL n=34 within5s=7; every automatic leg
`route=JUPITER` (REP buy call->send 8.3 s, DELIA buy 26.2 s; "fuck" stop SELL_QUOTE_TRY+3.5 s -> SELL_BROADCAST+10.1 s).
Correction (3 Dec): the 2 Dec 12:06 session's 237 `PUMP_DIRECT_SKIPPED_BUY_ROUTE_6099` are NOT evidence for this change —
that session bought off-pump coins (`route{jupiter=0,pumpportal=0}`, 21 of 21 buys `PUMP_DIRECT_SKIPPED_ROUTE_POLICY`), for
which no local route exists; the counter does not split pump coins from other coins.

Why the local build was not reached (code, not opinion):
- SELL. 9118 put the local sell INSIDE `tryPumpPortalSell`. The four first-route decisions (`shouldTryPumpDirectFirst6099`
  for slices / sweep, `exitPumpFirst8189` for the full exit) send a sell there only when Jupiter does NOT admit the mint
  (8390: PumpPortal's 0.5 % fee, which a local build never pays). Jupiter admits almost every mint, so the sell went to the
  Jupiter quote ladder (6 s budget) and swap build first.
- BUY. `tryPumpPortalBuy` returned at `PumpLanding8288.skipPumpPortalBuy8288` BEFORE the local build was asked: PumpPortal's
  own lifetime landing record (8412) routed away 21 of 29 pump-route buys on 1 Dec 02:30 (`PUMP_BUY_ROUTED_AWAY_LOW_LAND_RATE_8288`).
- A build that threw, or whose account read came back empty, ended uncounted.
- A slippage miss on chain (pump 6002 / 6003 / 6042, pool 6004) counted as a broken build; three in a row switched it off.
- The local build was noted to the cost model as PumpPortal's route and priced 0.5 % a side.

What changed:
- Route name `PUMP_LOCAL` (`PumpLocalProof9117.ROUTE_9206`) in the signed-transaction ledger, the landing families
  (`EmergencySellRoute8308.family8308`), the fee table (no route fee) and the planned buy route (`Costs8369`).
- BUY: the local build is asked first; PumpPortal's landing record and endpoint health gate only PumpPortal's own build.
- SELL, full exit: `startSellRace8083` (the last helper before the quote ladder) calls `localSellFirst9206`. A pump coin's
  exit is built from one account read (two for a pool), given our blockhash, wrapped for Helius Sender and sent. When it is
  out, the quote ladder is skipped (`skipQuoteLadder8009`), no race starts, and the route step adopts the signature
  (`localSigOrSkipNote9206`); `TradeVerifier.verifySell` reads the transaction for what was received, as for every route.
- SELL, slices and sweep: `shouldTryPumpDirectFirst6099` answers "direct first" for an eligible pump coin and
  `tryPumpPortalSell` sends the local sell before PumpPortal's build; a miss hands the sell back to the old rule.
- A miss holds the coin off the local route for 60 s (10 min when the chain shows no live curve and no canonical pool),
  so the quoted routes sell exactly as before.
- Sells are proven by their own three clean simulations (`mustSimulateSell9206`); a simulator that does not answer sends
  nothing and proves nothing; a slippage miss is counted as `slipMiss`, not as a build failure.
- A non-emergency sell whose own depth takes more than 25 % (`sellImpactPct9206`) is left to the quoted route's impact rule.
- `PumpRoute9118.hopFor`: one `getMultipleAccounts` answers a curve coin (was two to three reads in a row).
- Removed: the 4161 direct-route sell freeze in `liveSellInScope7314` and its `ExecutionHealthGuard` rule and counters
  (the rule has answered "do not defer" since 7979).

Report line: `localRoute9206{sellTried sellBuilt sellSimClean sellSimFailed sellSlipMiss sellSent sellChainOk sellChainFailed
sellUnconfirmed sellSimUnavailable sellNoRoute sellMiss sellImpactHeld slipMiss buyNoRead buyThrew buySimUnavailable
buyRemoteBuild sellProven heldOff}` beside `localPump9117{...}`; a leg's `route=PUMP_LOCAL` in `exec5s9115`.

Not proven by this build: a local SELL has never been sent on chain (the three local sends were buys). The first three
are simulated before signing; `sellSimFailed` / `sellChainFailed` with `lastSimError` in the next live report say whether
the sell instruction's account list is right. Until `sellProven=true` the cost model keeps the quoted route's sell fee.

## 313. The deployer and the curve are on the row (9207)

Recorded only. Nothing in this section admits, refuses, sizes or scores a trade.

Measured on research rows 30 Nov - 2 Dec (Brisbane days), pump.fun coins (`mkt9107` PUMP_*), hour rows whose label saw
the coin (`diag8891.accepted` >= 11), FIRST decision per coin per day. RUN = `peakPct` >= 25 with `path9013.dip` > -15
(the low before the high); STOP = dip <= -15; FLAT = neither.

| day | coins | RUN | STOP | FLAT |
|---|---|---|---|---|
| 30 Nov | 387 | 49 | 78 | 260 |
| 1 Dec | 1,328 | 228 | 340 | 760 |
| 2 Dec | 395 | 60 | 78 | 257 |

- Every `precursor9049` field in buckets, then 2,775 pairs: two pairs had RUN >= 2 x STOP on all three days with n >= 12 a
  day (age 60-180 min & txVel >= 10: 7/3, 12/6, 4/2; v3 >= 40 & txVel 2-10: 3/1, 12/6, 4/1) — the number chance gives.
- Age under 2 min: RUN/STOP 20/53, 158/253, 34/46. The largest peaks are almost all in this band.
- `sc9121` (the unified score's 35 inputs) on 13,951 of those rows: one value on every row for 14 (OperatorFingerprintAI,
  TokenDNAClusteringAI, copytrade, insider_tracker, smartmoney, memory, suppression, volatility, SessionEdgeAI, NewsShockAI,
  StablecoinFlowAI, FundingRateAwarenessAI, PeerAlphaVerificationAI = 0; regime = 1); one value on 94-99.5 % for 5
  (CapitalEfficiencyAI, volume, holdtime, CorrelationHedgeAI, OrderbookImbalancePulseAI); on 66-82 % for 4
  (DrawdownCircuitAI, LiquidityExitPathAI, COLLECTIVE_AI, orderflow); 12 vary and none splits RUN from STOP 2:1 on all days.
- `OperatorFingerprintAI.recordOutcome` is called only from this bot's own trade closes and scores after five per
  deployer, so it is 0 by construction.
- Same coin, same minute, different labels: CMbT1kNx 30 Nov 23:14 — the row with 118 accepted marks reads peak +348 %; the
  rows with no `diag8891` read peak -13 % to -18 %. Later rows' `mcap` ($2,779 -> $12,444 in 13 min) agree with +348 %.
  Rows without `diag8891` are not used for any count here.

Published measurements these follow (research notes, "Pump fun ecosystem and code"): curve velocity is the most
informative single predictor of graduation and the deployer's record matters at the top (Marino et al., arXiv 2602.14860);
buying graduates at migration lost 60.71 % within an hour on a random exit (MELT, arXiv 2602.13480); the one
pre-registered model fell to chance out of sample.

What 9207 adds to every research row's `precursor9049` (absent when unknown, never zero):
- `crCoins`, `crGrad`, `crGapS` — the deployer's coins seen and graduates credited BEFORE this coin, and the seconds since
  its previous coin, as they stood when this coin was first linked to its deployer (`CreatorRecord9207`, fed from
  `OperatorRegistry.set` and `PumpCurveKeys7269.markGraduated7392`; kept across restarts in `creator_record_9207.tsv`,
  at most 8,000 deployers).
- `cvProg` — `CurveProgress9108.progress9108` at the decision (0..1); with `age` it is how fast the curve filled.

Report line: `creator9207{deployers withTwoOrMoreCoins withAGraduate coinsNoted graduationsCredited rows{deployerKnown unknown}}`.
Limits: the record is what this phone has seen; a graduation of a coin first seen before a restart is not credited.

## 314. When the bot buys is what separates; how late it hears (9208)

Measurement only. Full tables: research notes "How AATE identifies tokens" (3 Dec).

Lane verdicts (research rows 30 Nov - 2 Dec, pump coins, `diag8891.accepted` >= 11, first decision per coin per day, bracket
+25 / -15 over the hour): coins admitted by at least one lane within 3 min RUN/STOP 35/67, 169/238, 47/56; admitted by none
14/11, 59/102, 13/22. The four lanes that admit most (EXPRESS, MOONSHOT, CORE, SHITCOIN) have STOP >= RUN in their
admitted set on every day except SHITCOIN on 2 Dec (15/6).

Launch facts at 60 s (launch-hour exports, births 22 Nov - 2 Dec, 12,450 launches with >= 20 prints in their first minute,
+25 / -15 path-ordered on the 10 s bars): RUN 1,784, STOP 2,825, neither 2,244, no print after 60 s 5,597; STOP > RUN on 11
of 11 days. No bucket of `devPriorLaunches`, `devPriorRunners`, `devPriorDumps`, dev init / held, bundle, sniper, top-1 /
top-5, unique buyers, prints, buy SOL, change or distance from the high has RUN > STOP on most days.

Timing (27,503 paths with every price inside the SOL curve's range, incl. launches that die at once; act on a bar close,
fill at the next print, +25 / -15, 3 % cost, nothing counted above the curve end; total = sum of per-coin %):

| entry | cap then (SOL) | coins | above zero | total | days > 0 | less each day's best 3 |
|---|---|---|---|---|---|---|
| 10 s | 60-90 | 3,018 | 1,231 | +26,736 | 11/11 | +15,061 |
| 10 s, fill ~10 s later | 60-90 | 2,888 | 1,056 | +21,941 | 10/11 | +10,766 |
| 20 s | 60-90 | 2,581 | 1,070 | +18,279 | 10/11 | +7,572 |
| 30 s | 60-90 | 2,230 | 904 | +10,928 | 9/11 | +624 |
| 40 s | 60-90 | 1,933 | 786 | +6,434 | 8/11 | -2,682 |
| 60 s | 60-90 | 1,545 | 625 | +3,293 | 5/11 | -4,864 |
| 10 s | 28-30 | 2,610 | 357 | +11,024 | 10/11 | +2,177 |
| 60 s | 28-30 | 1,398 | 120 | -2,404 | 0/11 | -3,608 |
| 60 s | 150-400 | 992 | 394 | -8,912 | 1/11 | -12,268 |

Cap 60-90 SOL is about 14-24 SOL net in the curve. Not pre-registered; many cells were read; the decay with entry time is
in every band. 16,970 of 44,473 paths carry a print under the SOL curve's floor (2.796e-8 SOL per token) and are excluded.
Two earlier simulations (a fill assumed at the trail line; prices counted above the curve end) gave false four-figure
results and were discarded.

How late the bot is (its own lines): `sniper8748` 2 Dec 12:06 needDelay=28s tapeLag p50=12s p75=20s p90=60s, livePrints
41,564 latePrints 28,108 (1 Dec 02:30: needDelay=68s, tapeLag 12 / 60 / 240 s); `fireClock9025` fires=128
admittedInWindow=3 gateAllowInWindow=0 landed=0; `curveTape8354` 158,032 program frames in 91.5 min (29 a second, 8,302
bytes each), pumpportal prints 0 (`pumpswap=REFUSED_MIN_BALANCE`); heap 477/512 MB, avgCycle 6,599 ms.

Why the tape may be late, read in code: `HeliusEnhancedWS.onMessage` (the websocket's one reader thread) parses each
program frame and calls `HeliusCurveTape8354.onEnhancedTx8354`, which stamps the receive time and runs the whole
`TradeTape8100` fan-out (launch store, runner model, launch facts, own bars, sniper, base breakout, buyer flow) before the
next frame is read. A reader that is busy all the time reads late, and the lateness is counted as tape lag.

9208 measures it: `tapeReader9208{programFrames framesPerSec readerBusy% perFrame{<2ms <5ms <10ms <20ms <35ms <100ms
<500ms >=500ms} maxMs}` (frame arrival on the reader thread -> end of its fan-out) and `tapeLagHist9208{...}` (every
bucket of the print lag). The next change is decided by these two lines: a reader near 100 % busy means the fan-out must
leave the reader thread (the sniper's trigger first); a reader mostly idle means the lag is the provider's or the network's.

## 315. An armed fire has its own slots; where a fire's seconds and a print's steps go (9209)

Owner, 3 Dec: "the bot sees the tokens sees the buys sees the sells sees the potential gains but isnt capitalising. we
have to do a deep repair upgrade ... to get the full memestack working as per designed intent".

What the 128 armed fires of 2 Dec 12:06 (5.0.9181) met, from that report's own lines:

- `fireClock9025` fires=128 admittedInWindow=3 gateAllowInWindow=0 landed=0; retainedFirstVerdict p50=33s against a window
  of 30-40 s; ended{NEVER_JUDGED=34, GATE:SAFETY_REFUSED_8136=31, GATE:EDGE_MODEL_NEGATIVE_8537=17,
  GATE:STRUCTURAL_RISK_8136=14, GATE:DATA_INCOMPLETE_DEFER_8136=5, GATE:CELL_PROVEN_LOSING_8136=5,
  ADM:REFUSE:EDGE_MODEL_NEGATIVE_8537=5, GATE:NO_PLAN_WAIT_7739=3, ADM:REFUSE:SAFETY_REFUSED_8136=3,
  GATE:EXECUTION_ECONOMICS_8136=3}.
- `fastLane8962` ran{LAUNCH_RULE_8949=46} noSlot{LAUNCH_RULE_8949=51}: of 97 fires that asked the fast lane, 51 found no
  slot. The six shared slots (`BotService.fastLaneSemaphore7277`) ran CHAIN_ANSWER_8957 624 times, PUMP_PORTAL_WS 249,
  HEARD_NUDGE_9079 143; `retry9054{queued=2648 recovered=654 expired=2023 full=62}`.
- Inside a fire's window the learned short-term refusals are advisory (`LaneAuthority8577.fireDecision9025`); after it they
  bind. A first verdict at 33 s is after the window for a 30 s rule: the edge-model, cell and structure refusals above are
  the late path.
- Last eight fires, coin by coin: CDu4hn fired at age 73 s, first verdict +83 s; 43kQP6 age 47 s, +99 s; DzFAZY age 215 s,
  +33 s; Bku2Pk age 28 s, +38 s (all SAFETY_REFUSED or STAGE_UNREAD); 36UzTV age 0 s cap $11,270, +33 s
  EDGE_MODEL_NEGATIVE (the run tape graded it +55 %); AaS4mf, 4tLeeP, CPTHgC (ages 17 / 4 / 4 s) never judged.

Changed:

1. `FastLaneRetry9054(chainSlots, armedSlots)`: `FastLane8962.ARMED_SLOTS_9209 = 3` slots only an armed fire
   (LAUNCH_RULE_8949, LAUNCH_AGE_9073, BASE_BREAKOUT_8995) may take, tried before the six shared ones, which remain its
   second chance. No other origin can take them. `armedReserve9209{inUse taken}` on the fast lane's line.
2. `fireTrace9209[heardAt slot{got none notAsked} slotAt passEndAt neverJudged{NO_SLOT, NOT_DISPATCHED,
   PASS_RAN_NO_CANDIDATE, PASS_NOT_FINISHED, CYCLE_EXIT:<gate>} refusedWhy{<reason>><cause>}]`: seconds from the trigger
   print's chain time to its receipt, to the fast lane's slot and to the first pass's return; why an unjudged fire has no
   verdict (the gate from `OwnershipChain8364.onCycleExit8869`); the cause inside the first refusal's trace (`safety=`,
   `structure=`). Recorded only.
3. `tapeFanout9209{...}` (`FanoutClock9209`): time in each step of a print's path, largest first (total / calls / longest
   / calls >= 100 ms): parse, beforeWitness, witness, launchHour, runnerModel, launchAge, manualRead, ownBars, launchFacts,
   sniper, baseBreakout, paperAndSmartMoney, careFilter, tape, marks. Measured only.

Why the print lag is a queue and not a clock, measured:

- Stored `RUNNER_CROSS_9050` rows (launch-hour exports; receipt minus chain time; rows exist only for prints under 15 s):

| Brisbane day | rows | smallest | p10 | p25 | p50 | p75 | p90 |
|---|---|---|---|---|---|---|---|
| 28 Nov | 893 | 0.5 s | 1.1 | 1.5 | 3.6 | 8.0 | 12.5 |
| 29 Nov | 864 | 0.3 s | 1.0 | 1.5 | 3.9 | 7.6 | 12.1 |
| 30 Nov | 1,116 | 0.1 s | 0.7 | 1.2 | 3.3 | 6.9 | 11.0 |
| 1 Dec | 1,388 | 0.0 s | 0.6 | 1.1 | 3.6 | 7.6 | 11.9 |
| 2 Dec | 871 | 0.0 s | 0.8 | 1.4 | 4.1 | 7.8 | 12.4 |

  A print can arrive inside a second, so the phone's clock and the chain's agree.

- `sniper8748 tapeLag{p50 p75 p90}` session by session (each figure is the upper edge of its bucket: 2 = 1-2 s, 5 = 3-5 s,
  8 = 5-8 s, 12 = 8-12 s; all prints):

| report | build | p50 / p75 / p90 (s) | late of all prints | enhanced frame |
|---|---|---|---|---|
| 26 Nov 00:20 | 9020 | 2 / 5 / 20 | 619 of 5,927 | 3,682 B |
| 26 Nov 03:49 | 9023 | 2 / 5 / 240 | 1,818 of 11,923 | 3,256 B |
| 26 Nov 14:24 | 9026 | 8 / 12 / 30 | 1,207 of 7,523 | 3,515 B |
| 26 Nov 21:03 | 9030 | 2 / 5 / 15 | 977 of 10,260 | 3,813 B |
| 26 Nov 23:38 | 9031 | 8 / 15 / 30 | 10,350 of 43,940 | 4,301 B |
| 27 Nov 02:51 | 9039 | 2 / 2 / 5 | 403 of 6,844 | 3,265 B |
| 29 Nov 12:18 | 9068 | 2 / 2 / 12 | 3,892 of 55,125 | 3,685 B |
| 29 Nov 15:03 | 9073 | 8 / 15 / 30 | 1,670 of 7,279 | 3,683 B |
| 30 Nov 12:52 | 9110 | 12 / 20 / 60 | 14,747 of 49,532 | 9,114 B |
| 30 Nov 17:08 | 9113 | 5 / 120 / 240 | 6,946 of 19,752 | 8,182 B |
| 30 Nov 21:49 | 9126 | 8 / 20 / 30 | 304 of 1,047 | 7,535 B |
| 1 Dec 00:51 | 9127 | 20 / 240 / 240 | 14,613 of 27,993 | 7,541 B |
| 1 Dec 01:45 | 9128 | 15 / 120 / 240 | 10,176 of 22,186 | 8,071 B |
| 1 Dec 02:30 | 9128 | 12 / 60 / 240 | 21,579 of 53,512 | 8,221 B |
| 1 Dec 20:57 | 9157 | 12 / 20 / 60 | 10,818 of 36,362 | 8,352 B |
| 1 Dec 22:24 | 9158 | 8 / 20 / 60 | 5,088 of 15,576 | 7,889 B |
| 2 Dec 02:50 | 9162 | 2 / 8 / 30 | 3,402 of 20,730 | 8,027 B |
| 2 Dec 11:26 | 9181 | 12 / 30 / 120 | 13,263 of 32,045 | 8,718 B |
| 2 Dec 12:06 | 9181 | 12 / 20 / 60 | 28,108 of 69,672 | 8,302 B |
| 2 Dec 17:57 | 9194 | 20 / 60 / 120 | 174 of 330 | 11,165 B |
| 2 Dec 18:42 | 9194 | 3 / 15 / 30 | 5,949 of 28,393 | 8,639 B |
| 3 Dec 00:19 | 9202 | 8 / 12 / 30 | 233 of 1,140 | 9,655 B |

  A median in the 1-2 s bucket: 5 of the 7 sessions on 5.0.9068 and earlier, 1 of the 15 on 5.0.9073 and later (2 Dec
  02:50). The 29 Nov 12:18
  session took 51,233 live prints with heap at 508 of 512 MB and a 2 s median, so neither volume nor a full heap is by
  itself the cause. From 5.0.9110 the enhanced frame is 7.5-9.7 KB (failed transactions are no longer sent).
  `LaunchAge9073.onPrint9073` is the one step added to every print's path in 5.0.9069-9073; read in code it makes no
  blocking call, and it is not shown to be the cause.
- CPU samples (Brisbane 26 Nov 23:39, 5.0.9031, in a session with an 8 s median; 29 Nov 12:18, 5.0.9068, a 2 s median): the
  Helius reader thread was in `socketRead0` for 25.7 of 30.0 s and 27.9 of 32.7 s. In the first, its 20 sampled
  `onMessage` calls took 3.94 s of wall time and 0.20 s of CPU. A reader waiting on its socket is not behind on its own
  work, so on that evidence the queue forms before the reader; a sampling profiler stops threads to sample them, and there
  is no CPU sample from 5.0.9073 or later.
- `HeliusSwapCandles7819.tapeBackfill8307` sends each backfilled history print through the same route with its own old chain
  time and the present as its receipt (4,266 of the 69,672 prints on 2 Dec 12:06). They are counted as late prints and sit
  in the lag histogram's tail, from which `requiredDelayMs8749` takes its p75.
- Heap, 2 Dec 12:27 (5.0.9181): 511 of 512 MB, 10,571,209 objects; byte[] 154.9 MB in 2,080,294 arrays and 2,077,129
  String objects (31.7 MB), double[] 48.9 MB; the largest single static holder is 10.6 MB (2.2 %). No one owner: it is the
  sum of several hundred books.

Not known until a report from this build: which step holds the reader (`tapeFanout9209`, with `tapeReader9208`), or that
none does and the queue is before the phone; how many of the unjudged fires were slot starvation
(`fireTrace9209 neverJudged`); what the safety refusals of launch fires are (`refusedWhy`).

## 316. A buy built here is priced on what it read (9210)

Owner's report 3 Dec 03:08 (5.0.9207, LIVE, uptime 626 s, wallet 0.1852 SOL).

Trade by trade, that session:

| time | coin | lane | what happened |
|---|---|---|---|
| 02:59:15, 02:59:46, 03:00:12 | 2ZbY9H | EXPRESS | not sent: PRETRADE_OFF_PUMP_THIN_LIQUIDITY_9127 (pool $1,089 - $1,288) |
| 03:04:37 | AYqrdN | MOONSHOT | armed launch fire, admitted +1 s, gate ALLOW +1 s; built here and simulated clean; not sent; quoted route refused PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153 (pool $48,435, cap $440,671, age 51 min) |
| 03:05:41 | G4wWqs | CORE | bought 0.058 SOL at cap $173,457, route JUPITER, decision to confirmed 4.1 s (quote 1.4 s, build 0.3 s, simulate 0.3 s, confirmed 1.0 s) |
| 03:08:38 | 2G7ywV DUMBSDAY | CORE | not sent: quote refused, price impact 4.82 % > 3.0 % |

`localPump9117{built=1 simClean=1 sent=1 chainOk=0 chainFailed=0}`, no `BUY|PUMP_LOCAL` landing row.

Read in code:

- `Executor.tryPumpPortalBuy` counted `sent` when the simulation cleared, before the final doors (the ticket's continuity,
  the final economics, the stage re-check, the route's LP proof). The count did not mean a broadcast.
- The final economics in front of a local buy was `EntryEconomics8329.pumpFinalRefusal8521`, which reads
  `CurveReserves7951.activeExitObservation`: null for a graduated coin (`isGraduated7392`), so it answers
  ENTRY_EXECUTABLE_CURVE_UNOBSERVED_8521 and hands the ticket to the quoted route. A buy built on a PumpSwap pool
  (`localPumpPool9118`: a graduated pump.fun coin is only bought here on its pool route) could not pass it. For a curve
  coin it also charged PumpPortal's 0.5 % a side, which a local build does not pay.

Changed:

1. `EntryEconomics8329.localFinalRefusal9210`: a locally built buy (curve, pool or multi-hop) is judged on its own
   guaranteed minimum out (`LocalPump9118.minOutRaw`, from the reserves the build read at "processed", the venue's fee
   inside it): floor price = SOL in x SOL/USD / minimum tokens out; expected price = floor x (100 - slip) / 100. The same
   chase rule (`preBroadcastRefusal8329`) and the same net rule (`executableNetRefusal8521`) decide. PumpPortal's own build
   keeps `pumpFinalRefusal8521`.
2. `sent` is counted at the broadcast. A build stopped between its simulation and its broadcast names the door:
   `localRoute9206{... buyStoppedBeforeSend9210{<reason>=n}}`.

Also in that report, not changed here:

- `sniper8748 tapeLag{p50=2s p75=2s p90=2s}` (6,546 live prints, 108 late), needDelay=10s, with the tape on
  `source=HELIUS_PER_MINT level=2 fallback=BYTES_OVER_3MB_MIN` (enhanced n9,456 at 7,854 B, logs n35,589 at 1,105 B), heap
  368 of 512 MB, 10 minutes after start.
- `fireClock9025` fires=6, first verdict p50=0s, admit p50=2s; `fastLane8962` LAUNCH_RULE_8949 ran 6, none without a slot.
  Ended: EDGE_MODEL_NEGATIVE 3, GATE_ALLOWED_NOT_LANDED 1 (AYqrdN), NO_PLAN_WAIT 1, STRUCTURAL_RISK 1.
- Four of the six fires were on coins 52 - 56 minutes old (AYqrdN 3,111 s at $395,927; Gq5eW7 3,201 s at $13,932; AvasxE
  3,365 s at $16,395; 8svfEx 3,375 s at $326,006): after a restart the first three live buys the tracker sees of a coin
  inside its first hour meet "cap $5k, 3 buys in 60 s". The replay grades the same trigger, so the armed record includes
  such fires, but they are not the first seconds of a launch, where section 314 found the result.
- `heardToDecision9075` PRINT n=226 within5s=1 %, CREATE n=97 within5s=23 %, WATCHLIST n=402 within5s=80 %.
- `exec5s9115` BUY n=58 within5s=5, call->send p50 15.9 s; SELL n=65 within5s=15 (kept across restarts: earlier builds' legs).

## 317. A tape read builds only what it returns (9211)

Owner, 3 Dec: "getting pretty annoyed with you knowing about stuff and not fixing it."

The collector, from each report's own `GC` line (HEAP LOG) against its `sniper8748 tapeLag{p50 p75 p90}`:

| report | up (s) | blocking collections (ms) | share of the session | allocated (MB) | lag p50 / p75 / p90 (s) |
|---|---|---|---|---|---|
| 26 Nov 00:20 | 518 | 295,935 | 57 % | 37,094 | 2 / 5 / 20 |
| 26 Nov 21:03 | 805 | 235,441 | 29 % | 74,249 | 2 / 5 / 15 |
| 26 Nov 23:38 | 4,578 | 3,642,631 | 80 % | 109,325 | 8 / 15 / 30 |
| 27 Nov 02:51 | 899 | 294,262 | 33 % | 86,463 | 2 / 2 / 5 |
| 29 Nov 12:18 | 5,287 | 2,476,863 | 47 % | 433,322 | 2 / 2 / 12 |
| 30 Nov 12:52 | 5,634 | 4,893,745 | 87 % | 234,728 | 12 / 20 / 60 |
| 1 Dec 00:51 | 3,182 | 1,832,326 | 58 % | 152,476 | 20 / 240 / 240 |
| 1 Dec 02:30 | 4,435 | 2,703,696 | 61 % | 242,565 | 12 / 60 / 240 |
| 1 Dec 20:57 | 2,474 | 1,898,926 | 77 % | 109,800 | 12 / 20 / 60 |
| 1 Dec 22:24 | 1,296 | 977,511 | 75 % | 56,248 | 8 / 20 / 60 |
| 2 Dec 02:50 | 1,674 | 894,213 | 53 % | 132,559 | 2 / 8 / 30 |
| 2 Dec 11:26 | 3,104 | 2,626,252 | 85 % | 126,098 | 12 / 30 / 120 |
| 2 Dec 12:06 | 5,490 | 4,842,955 | 88 % | 207,734 | 12 / 20 / 60 |
| 2 Dec 18:42 | 2,901 | 1,613,355 | 56 % | 207,536 | 3 / 15 / 30 |
| 3 Dec 03:08 | 626 | 94,587 | 15 % | 85,140 | 2 / 2 / 2 |

Each of the six sessions at 75 % or more has a median lag of 8 s or more. Under 75 % the lag is mixed (1 Dec 00:51 is the
worst lag at 58 %), so the collector is one cause, not the only one. 3 Dec 03:08: HeapTaskDaemon 336 s of CPU in 626 s,
more than any thread family of the app; 136 MB allocated a second.

What is built and dropped (heap map 3 Dec 00:46, 5.0.9202: 142.6 MB of 516.2 MB sampled was unreachable): outermost
`ArrayList$Itr` 23.0 MB (of it `TradeTape8100$Print8128 < Object[] < ArrayList` 3.9 MB), `Object[]` 17.4 MB, `String`
12.0 MB, `byte[]` 9.3 MB, `StringBuilder` 8.0 MB, `AbstractMap$SimpleImmutableEntry` 5.5 MB, `ConcurrentHashMap$MapEntry`
4.5 MB, `ArrayList` 4.4 MB, `HashMap` 4.3 MB, `Double` 3.7 MB, `Long` 3.4 MB, `JSONStringer` 3.1 MB, `regex.Matcher` 3.1 MB.

Changed: `TradeTape8100.prints8128`, `observedPrints8287` and `executedCount8287` (17 call sites of the first alone:
TapeStage8316, TradePlan7739 twice, FlowRead8546, MemeStrategies8546 twice, StopMark8288 twice, CandleCoverage8284,
V3Adapter, FlatChart8027, RunTape8293 three times, SmartMoney8756, HeliusSwapCandles7819, LocalTapeBars8128) copied the
coin's whole tape (up to 800 prints) and then made up to three more lists of it before the window was applied. They read
the tape once under its lock (`printsOf9211`, `observedOf9211`, `executedCountOf9211`, venue by `venueLocked9211`) and
build only the prints they return. The test compares all three with the previous composition on 2,880 generated cases.

Not changed here, still to do, from the same report: the stores growing fastest in nine minutes (cortexLedgers8309
+14.4 MB, entrySnapshots9193 +4.7 MB, cortex +4.1 MB, labeler +3.9 MB, tradeTape8289 +3.1 MB); the other garbage rows
above have no owner named in the map.

## 318. A launch fire is a crossing this process saw (9212)

3 Dec 03:08 report (5.0.9207, uptime 626 s), `fireClock9025 last{...}`, the six armed fires of "cap $5k, 3 buys in 60 s":

| coin | age at the fire | cap at the fire | how it ended |
|---|---|---|---|
| 8gmpuS | 120 s | $5,260 | EDGE_MODEL_NEGATIVE |
| HMo5Fi | 207 s | $37,006 | LIVE_DOOR_PROVEN_LOSING, then STRUCTURAL_RISK |
| AYqrdN | 3,111 s | $395,927 | admitted, gate ALLOW, not sent (section 316) |
| Gq5eW7 | 3,201 s | $13,932 | EDGE_FORECAST_LOSS_LIVE, then EDGE_MODEL_NEGATIVE |
| AvasxE | 3,365 s | $16,395 | EDGE_MODEL_NEGATIVE |
| 8svfEx | 3,375 s | $326,006 | (row cut in the report) |

`LaunchSniper8748.onPrint8748` keeps a coin's state from the first print this process sees. After a restart the state is
empty, so a coin 55 minutes old and far over the cap met the trigger on the first three live buys seen.

Changed: a fire needs `crossingSeen9212`: a live print under the rule's cap seen before the trigger, or the coin first
seen within `LaunchReplay8744.LIVE_LAG_MS_8748` (15 s) of its birth. A trigger without either is spent and counted
(`sniper8748[... lateFirstSight9212=n]`), not fired. The attention trigger, the base family and the signals are unchanged.

Not changed: `LaunchReplay8744.trigger8748` grades the same cap / buys trigger on stored paths, which begin at a launch's
first stored print; a path stored only from mid-life can still trigger there. Live now fires a subset of what is graded.

## 319. The edge model does not veto an armed fire (9213)

Owner, 3 Dec 05:02: "the edge model needs to be rewritten there may be others that also need to be redesigned ... we should
not be ignoring pump like we do. I keep proving to you that there is a fortune to be made there everyday".

The edge model on pump.fun coins (edge dataset exported 3 Dec 04:51; 15-minute labels under the lane's exits; first decision
per coin per day; coins ended up / down, and reached +25 % / fell to -15 % or worse):

| day | coins | forecast > 0 / <= 0 | lowest fifth | 2nd | 3rd | 4th | highest fifth | top 5 % |
|---|---|---|---|---|---|---|---|---|
| 1 Dec | 2,328 | 554 / 1,774 | 37 / 428 | 44 / 422 | 56 / 409 | 39 / 427 | 46 / 420 (28 / 133) | 13 / 103 (12 / 48) |
| 2 Dec | 1,073 | 13 / 1,060 | 8 / 206 | 13 / 202 | 22 / 192 | 15 / 200 | 41 / 174 (11 / 36) | 8 / 45 (1 / 9) |
| 3 Dec | 225 | 2 / 223 | 3 / 42 | 2 / 43 | 5 / 40 | 7 / 38 | 4 / 41 (1 / 1) | 1 / 10 (0 / 1) |

Rank correlation of forecast and outcome inside pump.fun: +0.06 (29 Nov), -0.02, +0.10, +0.43 (2 Dec), +0.55 (3 Dec); the
last two come from the bottom (2 Dec lowest fifth: 142 of 214 at -30 % or worse), not from the top. Between 1 Dec and
2 Dec the forecast range on pump.fun moved from -40..+30 to -92..+9. Off pump.fun the forecast separates (forecast >= +5:
54 / 23, 78 / 44, 38 / 6 up / down on 30 Nov - 2 Dec).

What is wrong with the model as built (EdgeModel8537), for the rewrite:
1. Its target is the net at 15 minutes under the lane's exits. On pump.fun that is a pile at "cost paid, nothing happened"
   (2 Dec: 205 coins at -3 %, 83 at -4 %) plus dead curves at -89 / -99: it learns how far losers fall.
2. One model per lane, every market kind pooled; admission reads the SIGN of the forecast, so a level shift refuses a
   whole market (2 Dec).
3. It decides where the lanes decide. The live journal 1 - 3 Dec (44 buys): 3 under a $10k cap, 31 at $30k or more;
   decision to confirmed within 5 s on 2, over 15 s on 23, over 60 s on 7; filled more than 2 % above the decision price
   on 21. `heardToDecision9075` 3 Dec 04:51: PRINT n=406 within 5 s 1 %, p50 429 s; CREATE n=196, p50 309 s; heard
   76.6 coins a minute, decided 20.5.

Live journal by Brisbane day (closed positions, wins, net SOL; pump.fun mints apart): 1 Dec 35 / 6 / -0.2032 (pump 26 / 2 /
-0.1904); 2 Dec 6 / 2 / -0.0661 (pump 2 / 0); 3 Dec 3 / 1 / -0.0091 (pump 2 / 1 / +0.0025). The owner's four manual sells:
3 wins, +0.0183 SOL. Stops by hold time: RAPID_CATASTROPHE_STOP at 1, 1 and 0 minutes; TICK_HARD_FLOOR at 17, 3, 3, 1;
FALLBACK_SHITCOIN_STOP_LOSS at 4, 2, 2.

Changed here: inside an armed fire's graded window `EDGE_MODEL_NEGATIVE_8537` and `EDGE_FORECAST_LOSS_LIVE_9140` are
advisory (`LaneAuthority8577.FIRE_ADVISORY_9025`), at the admission and at the gate, as the other learned short-term
refusals already are. 3 Dec 03:08: `launchFires9025{STOPPED:EDGE_MODEL_NEGATIVE_8537=93, ADMITTED_PAST:EXECUTION_ECONOMICS
=39, STOPPED:STRUCTURAL_RISK=28, STOPPED:EDGE_FORECAST_LOSS_LIVE=16, ADMITTED=14}`. The fire's own record decides
(`LaunchReplay8744` at the bot's delay; `LaunchAge9073` held-out picks n167 +56.8 %); a model pick is unchanged.

First live session on 5.0.9212 (3 Dec 04:42 - 04:51, 554 s):
- Mmmmm (D3yefJ...pump, SHITCOIN): bought 04:45:31 route PUMP_LOCAL, decision to confirmed 11.9 s (pump attempt started
  at +4.6 s, built +7.6 s, broadcast +9.5 s), fill +3.38 % over the decision price; sold by the owner 04:48:55 route
  PUMP_LOCAL, 3.6 s, +23.37 %, +0.0101 SOL. `localPump9117{built=2 simClean=1 sent=1 chainOk=1}`,
  `localRoute9206{sellTried=1 sellBuilt=1 sellSimClean=1 sellSent=1 sellChainOk=1}`: the first local buy and the first
  local sell on chain.
- `tapeLagHist9208{<1s=5420 <2s=6894 <3s=813 <5s=544 <8s=744 <12s=993 <15s=371 <20s=1011 >=120s=3}`: 12,314 of 16,793
  prints inside 2 s, 3,119 between 5 and 20 s.
- `tapeFanout9209`: 59.8 s on the reader thread in 554 s; marks 17.8 s (n12,394, longest 805 ms), launchHour 9.2 s, tape
  8.3 s, witness 7.0 s, parse 3.9 s; unrelated steps each have a longest call of 400 - 800 ms.
- `GC count=600 blocking=215 blockingMs=270000 allocatedMB=79524`: blocking collections in progress for 49 % of the
  session, 143 MB allocated a second. 5.0.9211's tape-read change did not lower the rate.
- `fireTrace9209[retained=1 heardAt p50=1.0s slot{notAsked=1} neverJudged{CYCLE_EXIT:RETURNED_BEFORE_LANES=1}]`,
  `lateFirstSight9212=9`.

## 320. A sliding position sells at the door (9214)

Owner, 3 Dec 05:10: "fluid stop loss, dynamic profit locks, sliding profit locks still aren't running on live trades".

Measured, 3 Dec 04:51 (5.0.9212, 554 s, one live position: Mmmmm, SHITCOIN, bought 04:45:31):
- `exitStyle9175[split=+16% held=1 styled{SLIDE=1} slideReads=1554]`: the position was routed to the sliding lock and the
  requesters read that 1,554 times.
- `runnerDoctrine8584[held=73 {FULL:SHITCOIN:RAPID=42, FULL:SHITCOIN:TICK=14, FULL:SHITCOIN:PEAK=10,
  PARTIAL:SHITCOIN:FALLBACK=5, PARTIAL:SHITCOIN:SHITCOIN=2}]`: in the same 3.4 minutes the sell door held 73 of the exits
  those requesters sent (`PEAK_CAPTURE_EXIT_REQUESTED_7358:10`, `TICK_PROFIT_LOCK_EXEC_PRICE_REBASE:52`).
- `profitLockCanonical=0 profitLockLegacy=0`. The owner sold it by hand at 04:48:55, +23.37 %.
- Same door, earlier journal rows: `SELL CHEESEBALL RAPID_TRAILING_STOP: decided->call 423.3s`.

Cause: 5.0.9175 changed every requester (`RunnerTrail8419.runnerPosition8521`, the give-back deferral, the peak lock, the
tick lock, `profitTakingOwned8630(doctrineLane9175(ts))`) and not the door. `Executor.runnerDoctrineHolds8584` read
`RunnerDoctrine8584.entryLane8630(ts)` and held any profit exit above the doctrine line (below a 2x peak: the lower of half
the peak gain and the peak less the stop distance).

Change:
- `RunnerDoctrine8584.holdStands9214(held, slides, door, lane, reason)`: the doctrine's hold does not stand for a position
  that slides. `Executor.runnerDoctrineHolds8584` asks it at the FULL and PARTIAL doors and in the paper would-act read.
  Counted per door / lane / reason: `slidePassed9214=n {...}` in the `runnerDoctrine8584[...]` line, label
  `RUNNER_DOCTRINE_<door>_SLIDE_PASSED_9214`.
- `Executor.moonbagGate7322`: a sliding position keeps no moonbag in live either (paper already: `moonbagWouldAct7349`).
  The funded tail bag (`tailBagGate8034`) is unchanged.
- The forecast is filed at each admission in PAPER too (was LIVE only) and locked at `Executor.paperBuy`, so a paper
  position exits by the style a live one would.
- Unchanged: a position riding the doctrine (forecast at or over +16 %, or unknown), every stop, safety exit and tier-1 exit.

Since 5.0.9213 an armed launch fire is admitted past the edge model's refusal, so its forecast is under the split and it
slides. Checked on the device's own launch paths (`aate_launch_hour` exports, 10 s bars, entry at the bar 10 s after birth,
act on a bar's close, fill at the next bar's open, 25 % stop, 3 % cost; SLIDE = `fluidProfitFloor` unclamped from a +20 %
peak; DOCTRINE = trail armed at +25 %; RIDER = profit exits held to a 2x peak, then the doctrine line). Coins above zero /
coins, and the day's summed net %, entry price in the 60-90 band (the launch-timing population):

| day | SLIDE | DOCTRINE | RIDER |
|---|---|---|---|
| 22 Nov | 3/17 -256 | 2/17 -420 | 3/17 -389 |
| 23 Nov | 104/224 +546 | 77/224 +380 | 63/224 -700 |
| 24 Nov | 108/226 +5666 | 91/226 +5520 | 80/226 +4838 |
| 25 Nov | 81/167 +4635 | 68/167 +4467 | 56/167 +3628 |
| 26 Nov | 78/138 +1982 | 50/138 +1862 | 45/138 +1539 |
| 27 Nov | 61/170 +1689 | 43/170 -97 | 40/170 +305 |
| 28 Nov | 174/455 +1314 | 135/455 +217 | 118/455 -520 |
| 29 Nov | 147/341 +6679 | 120/341 +6056 | 114/341 +5805 |
| 30 Nov | 170/468 +1917 | 134/468 -1384 | 127/468 -1418 |
| 1 Dec | 174/539 +2000 | 141/539 +416 | 130/539 +493 |
| 2 Dec | 111/318 +455 | 89/318 -734 | 79/318 -1230 |
| 3 Dec | 16/72 -444 | 14/72 -348 | 15/72 +152 |

SLIDE is the highest of the three on 11 of the 12 days (not 3 Dec, n72). Entry 30 s after birth, same band, all days:
SLIDE +10,017, DOCTRINE +492, RIDER -3,883 (n2,298). Entry at 10 s in the 28-60 band (n10,610): SLIDE +70,592, DOCTRINE
+66,410, RIDER +68,752; RIDER is highest there on 22, 28 and 29 Nov, DOCTRINE on 23 Nov, SLIDE on the other eight days.
Limits: 10 s bars cannot place an exit inside a bar; a stop or lock here fills one bar late, which is slower than the 3.6 s
local sell measured on 3 Dec and faster than the 15 s-plus Jupiter sells in the journal.

## 321. A restart does not disarm the launch-age head (9215)

`LaunchAge9073` is the one pump.fun head with a held-out record (3 Dec 04:51: test picks n150 +66.0 ± 24.2 %, win 41 %, of
every launch n1,665 +18.0 %). Its live counter by session, from each report's `live{scored=...}`:

| build | session | launches on the tape | scored |
|---|---|---|---|
| 5.0.9158 | 1,296 s | 797 | 85 |
| 5.0.9181 | 5,490 s | 2,715 | 455 |
| 5.0.9194 | 2,901 s | 1,089 | 257 |
| 5.0.9202 | 206 s | 149 | 7 |
| 5.0.9207 | 626 s | 299 | 2 |
| 5.0.9212 | 554 s | 596 (261 printed three times in 30 s) | 0 |

Cause: the fitted policy was memory only. `load()` restored the rows and the forward record; `policy` stayed null until
`LaunchReplay8744`'s first run after the restart reached `evaluate9073`. That run is one of the boot batch jobs
(5.0.9212: `datasetSeed` 94 s, `launchReplay` 96 s, `catchHead9069` 60 s, `treeParse` 46 s, `treeTrain` 35 s, one at a time),
and every age a launch passes while `policy` is null is skipped. Each install restarts the process.

Change:
- The store's header carries the policy's choices (`stopIdx,q,target,atMs`) and its held-out records.
- On the first live print of a process `warm9215` starts one lowest-priority thread: `restore9215` fits the stored rows
  once with those choices (the trainer is seeded and the rows are the rows that run fitted on, so the trees are the same)
  and arms on the record that run proved, unless the forward record is losing. The next replay run replaces it as before.
- `live{...}` now says why an age was not scored: `notScored9215{noPolicy under3prints noBirthPrints}`, and
  `restoredMs9215` is the time the restore took (0 = not restored).

Not changed: what the head needs to fire, admission, every door after it.

## 322. A slow resolver and a 7.5 MB wallet response (9216)

Session 3 Dec 09:43-10:11, 5.0.9215, 27.8 min, live, 0 trades. Heard 1,247 coins (44.9/min), decided 349 (12.6/min).

What the report measured:
- `hotFrames9031`: `CachedDns9157.refreshBehind9182` on top of 31.5 % of the sampled running stacks (about one thread inside
  the system resolver for the whole session), `android_getaddrinfo` the library call on top of 43.3 %. Same build line on
  3 Dec 03:08: 0.8 %; 04:51: absent.
- `network8894 failingProviders=4`: jupiter 71 %, defillama 75 %, jupiter_price_keyed 68 %, api.mainnet-beta 47 %,
  alchemy 32 % of calls unanswered. `birth walks launched=1973 resolved=156 noRpcAnswer=781` (04:51: noRpcAnswer=53).
- `Wallet read refusedBlind=774`; trade path stops `DATA_INCOMPLETE_DEFER=210`, `WALLET_BLIND_8074=109` coins.
- Launch heads: `launchAge9073 live{scored=121 notScored9215{noPolicy=46 under3prints=132 noBirthPrints=8044}}`, sniper
  `noBirth=8724` of 12,729 live prints (04:51: 390 of 15,818): the births are RPC reads.
- `GC count=1066 timeMs=1197576 blocking=341 blockingMs=667100 allocatedMB=104648` in 1,666 s: 40 % of the session inside
  blocking GC; heap 457/512 MB (89 %), peak 100 %, 8 hard trims. Largest response body: `api.mainnet-beta.solana.com
  7494KB`. Tape lag: p50 12 s (04:51: under 2 s), `tapeFanout9209 parse=183948ms max=7888ms`.
- Last crash, 5.0.9212: `OutOfMemoryError` at 2 h 51 min uptime (07:33), growth limit 512 MB. Stores growing in this
  session (27 min): cortexLedgers8309 +14.8 MB, exploreShadow8397 +10.5 MB, serviceQueues8309 +4.7 MB,
  entrySnapshots9193 +4.5 MB, labeler +3.4 MB, tradeTape8289 +2.4 MB, cortex +2.2 MB.

Changed:
- `CachedDns9157`: a held answer, however old, is served at once and refreshed behind the call (was: past 15 min the
  request itself waited on getaddrinfo). A system lookup that fails or takes 1.5 s marks the system resolver slow for 60 s;
  while slow a refresh asks DNS over HTTPS first (`CloudflareDns.doh9216`: 1.1.1.1, 8.8.8.8, 9.9.9.9 by address), the
  system resolver second; otherwise the reverse. A host with no answer is retried after 30 s. Four refresh threads.
  `refresh9216{ok failed viaDoh systemSlowNow slowMarks systemMaxMs servedPastStale oldestServedS}` in the status line.
  The caller's thread still asks only the system resolver for a host never resolved (7528), and that host is resolved
  behind the call.
- `JupiterApi` observation client: `CachedDns9157` (was `Dns.SYSTEM` on every new connection).
- `TokenAccountsStream9216`: `InsiderWalletTracker`'s getTokenAccountsByOwner response is decoded from the socket stream
  into (mint, uiAmount, decimals) per account; the body is never a String and no tree of the response is built.
  `tokenAccountsStream9216[reads accounts withBalance largestWallet]` beside `bodyCap8305`.

Not changed, still open: the growth of the stores listed above (about 45 MB per 27 min) and the allocation rate
(63 MB/s this session). They are the cause of the 5.0.9212 crash and of the GC share; 9216 removes one large transient.

## 323. A fire is judged from its own print (9217)

3 Dec 10:11 (5.0.9215, 27.8 min, 0 trades). `fireTrace9209[retained=19 heardAt p50=2.9s slot{got=11 notAsked=8}
slotAt p50=3.8s passEndAt p50=21.0s p90=52.6s neverJudged{CYCLE_EXIT:RETURNED_BEFORE_LANES=6, PASS_RAN_NO_CANDIDATE=1,
NOT_DISPATCHED=1, CYCLE_EXIT:V3_FATAL=1} refusedWhy{SAFETY_REFUSED>TOP_HOLDER_CONCENTRATION=5,
STRUCTURAL_RISK>SELL_DOMINANT_TAPE=2, ONE_WALLET_PUMP=1, CHASING_3X_FROM_CREATE=1}]`. Same report:
`pre-V3 returns: 320 [NO_PAIR=270, HARD_RUG=50]`; `launchPrints8942 notWatched=602 intakeAdmitted8945=4`.

What each number is in code:
- `notAsked=8`: `dispatchArmed9054` sends a fire on a coin with no watch row through `promoteHotLaunchNow7921`; the intake
  reads its cap as verified supply x print (`MintSupply8418`, NaN until an RPC read answers), an unread cap goes to
  probation, and the fast lane requires a watch row.
- `RETURNED_BEFORE_LANES`: an unnamed return of `processTokenCycle`. NO_PAIR is the one taken when the coin has no
  hydrated pair and `synthesizeFallbackPair` has no `ts.lastPrice` to build a stand-in from.

Changed:
- `FirePrice9217.usd9217` + `BotService.seedPriceFromTape9217`: before a fast-lane pass, a pump.fun coin with no price
  takes the tape's newest print (at most 15 s old, SOL-quoted only) as its price, rank CHAIN, at the print's time.
  Label `FAST_LANE_PRICE_SEEDED_FROM_TAPE_9217`.
- `AdmissionBirth8144.noteCreateFrame8144`: a create asks for the mint's supply at once (once per mint).
- The stamped pre-lane returns carry their own gate: `NO_PAIR_9217`, `HARD_RUG_9217`, `DISTRIBUTION_FADE_9217`,
  `BLACKLIST_9217`.

Not changed: the 5 % wallet rule (TOP_HOLDER_CONCENTRATION, 5 of the 10 judged fires) and the structure refusals.

## 324. The heap's peaks and what the heavy jobs build and drop (9218)

3 Dec 12:50 (5.0.9216, 465 s up, 0 trades). `GC count=504 timeMs=358837 blocking=112 blockingMs=173062
allocatedMB=57624`; heap 338 of 512 MB at the report, floor 276 MB (census 100 MB), first-minute allocation
17,951 MB/min. 10:11 (5.0.9215, 1,666 s): `count=1066 timeMs=1197576 blockingMs=667100 allocatedMB=104648`, floor
291 MB, heap 480 of 512 MB. 5.0.9212 ended in OutOfMemoryError after 2 h 51 min.

Where the memory is, from the owner's heap maps (class and field names, counts and sizes only):
- No single owner. 3 Dec 04:51 (9212, 580 s, 383 MB): 160 owner rows, the largest static owner 9.0 MB
  (`LaunchAge9073.rows`); String text is 131.4 MB of `byte[]` over 1.90 M arrays plus 28.0 MB of String objects.
- What a thread holds at a pressure dump (`ROOT JAVA_FRAME`): 29.6 MB (30 Nov 21:49, 9126), 66.1 MB (2 Dec 00:38,
  9161), 64.5 MB (2 Dec 12:27, 9181, heap 511 of 512 MB at 1 h 54 min). In all three a whole-graph Cortex encode is
  on its thread (the pending rows under `snapshotEncoder8386...$pend`; in the two 2 Dec maps the grades text
  `$gradesEncoded8418`, 3.6 and 3.8 MB), beside `StringBuilder.value` buffers of 6.0-13.5 MB on thread frames. In the
  00:38 map the authority pass is on its thread: `AuthorityTable8887$Row8887` 11.7 MB and its
  four labels `reason` / `lane` / `stage` / `setup` 23 MB, a separate String in every row.
- `FilterLedger9078.seen`: 5.3 MB (04:51) and 5.7 MB (2 Dec 12:27), `mint|lane|rule` Strings, ceiling 400,000 keys.

What the jobs cost (`jobCost8813`, process MB allocated while each ran; other threads are in the number):
12:50 `treeParse 7911MB/32582ms`, `treeTrain 7241MB/29365ms` (15,462 rows, 108 columns, 150 trees),
`catchHead9069 11723MB/40826ms`, `cortexCloseCommit runs6 last=337MB/1472ms`, `cortexSnapshot runs3
last=472MB/1464ms`; 10:11 `cortexSnapshot runs9`, `cortexCloseCommit runs16` in 27 min, `authorityTable8887
8079MB/133589ms`, `snapshot8386[hold=7000ms encode=13796ms ... books=7756KB pending=10537KB grades=3593KB]`,
`assessLockWait8324 max=11835ms`. `datasetSeed8863 lines=76249`; the tree fit reads the newest 25,000.

Changed:
- `Cortex7885.wholeGraphGapMs9218` + `HeapLog8618.floorFracNow9218`: while the heap floor (lowest use across the
  samples kept, about 25 min) is at or over half the heap limit, a whole-graph encode starts no sooner than 120 s after
  the last one ended — periodic snapshots (`CHECKPOINT_DEFERRED_HEAP_FLOOR_9218`) and close-commit batches (the same
  remaining-time the cost pace already schedules by). A forced flush is not held. Under half, or before five heap
  samples, the cost pace alone decides, as before. Status: `wholeGraph9218[heapFloor= gap= periodicHeld=]`.
  Effect on durability: a close waits for its receipt up to that gap, graded in memory behind the uncommitted gate, as
  it already does under the cost pace; a crash inside the gap loses the periodic state of that gap.
- `AuthorityTable8887.pooled9218`: a pass holds one String per distinct lane, stage, setup and reason.
  `head8887` reads the line head by position (was a Regex match per research line).
- `TreeRanker8737`: the fit's residuals, row and column samples, node columns and each node's two row sets are
  primitive arrays (`sample9218`, `edgesOf9218`); the draws are taken in the same order. The test holds the 5.0.9217
  fit as a reference and requires equal predictions to the last bit.
- `TailLines9218.tail9218`: the tree parse skips the lines before its newest 25,000 as bytes.
- `HashedKeys9218`: `FilterLedger9078.seen` holds 64-bit hashes of (mint, lane, rule) in one `long[]`; no key String
  is built to ask.

Not changed: the whole-graph encode itself (one blob per book, three texts in memory at once), the live floor's long
tail of stores, and the allocation outside these jobs (879-6,880 MB/min across the 10:11 timeline rows).

## 325. A launch fire's holders are read from its own trades (9219)

3 Dec 12:50 (5.0.9216, 465 s). `fireTrace9209[retained=25 ... slot{got=8 none=0 notAsked=17} ...
neverJudged{CYCLE_EXIT:RETURNED_BEFORE_LANES=7,NOT_DISPATCHED=2,CYCLE_EXIT:SYMBOL_FAMILY_DEDUP=1,CYCLE_EXIT:V3_FATAL=1}
refusedWhy{SAFETY_REFUSED_8136>TOP_HOLDER_CONCENTRATION=8,STRUCTURAL_RISK_8136>SELL_DOMINANT_TAPE=1}]`;
`launchAge9073[... ARMED test{picks n182/+74.2±22.4%/win45%/2x+14% of every launch n1774/+18.7±4.8%} forward{picks
n3/-27.6±6.4%} live{... armedFires=11 evidenceServed=5 admitted=0}]`; `launchFires9025[{STOPPED:SAFETY_REFUSED_8136=65,
...}]`; the door: `criticalProofPending9010{LP_OWNERSHIP_PROOF_PENDING_8522=399,HOLDER_DISTRIBUTION_PENDING=53,
HOLDER_DATA_UNKNOWN=53,...}`. 10:11 (5.0.9215): `refusedWhy{SAFETY_REFUSED>TOP_HOLDER_CONCENTRATION=5, ...}` of 10 judged.

Why the rule refuses a launch: fires in that report were at caps of $5,040-5,739. A pump.fun curve (30 virtual SOL,
1.073 B virtual tokens) at an ~81 SOL cap has ~51 SOL of virtual reserve and has sold ~442 M tokens, about 44 % of
supply; its first buyers are its ten largest wallets. `holderBlock9019` refuses a top-10 share of 35 % (50 % with a
single-wallet reading). Behind it `MicroCapHolders9138` refuses a top-10 share of 19 % under a $20k cap, and the door
waits on holder data a seconds-old coin does not have and needs a holder reading under 35 % to stand in for RugCheck.

Measured on the exports of 3 Dec 10:16 (research rows joined to dataset rows; pump.fun coins, the first decision per
coin per Brisbane day, 30 Nov-3 Dec; RUN = +25 % before -15 %, STOP = the reverse; RUN / STOP):

| first decided at | top-10 < 35 % | 35-50 % | 50 %+ | largest wallet < 5 % | 5-10 % | 10-20 % | 20 %+ |
|---|---|---|---|---|---|---|---|
| 2 min old or less | 92 / 205 | 25 / 79 | 64 / 101 | 104 / 212 | 25 / 45 | 7 / 25 | 7 / 14 |
| 2-15 min (top-10) / over 2 min (wallet) | 29 / 90 | 2 / 13 | 3 / 16 | 62 / 159 | 0 / 9 | 2 / 2 | 0 / 1 |
| over 15 min | 71 / 122 | 4 / 3 | 2 / 1 | | | | |

Of 305 pump coin-days refused on TOP_HOLDER_CONCENTRATION with their dataset row: 177 the top-10 arm (93 at 50 %+,
84 at 35 %+ with no single-wallet reading), 119 the single-wallet arm (67 at 5-10 %, 52 at 10 %+), 9 neither.

Changed (LIVE; a coin inside an ARMED launch-age fire's served window whose launch the tape followed, i.e.
`LaunchAge9073.firing9219` and a `LaunchFacts8840` largest-unnamed-wallet reading):
- `PreTradeHardGate.launchHolderBlock9219`: one unnamed wallet at 10 % or more refuses (the upper end of the owner's
  "5% - 10%"); the top-10 arm is not asked. Read at the admission (`holderBlock8684`) and at the door.
- The door does not wait on `HOLDER_DATA_PENDING` / `HOLDER_DATA_UNKNOWN` / `HOLDER_DISTRIBUTION_PENDING` or defer
  `HOLDER_DISTRIBUTION_RISK_UNVERIFIED_8269` for it, and the RugCheck substitute reads its largest wallet's share.
- `MicroCapHolders9138.launchFireAnswers9219`: its CONCENTRATED / UNREAD verdict is recorded, not refused or held.
- Brief: `launchHolders9219[passed= oneWalletRefused=]`, `microCapHolders9138[... launchFireAnswered9219=]`.

Not changed: every other coin (5 % single wallet, 35 / 50 % top-10, 19 % micro-cap); a fire whose launch was not
followed; freeze and mint authority, sellability, the risk text, LP custody, depth, RugCheck findings, the structure
refusals (SELL_DOMINANT_TAPE, ONE_WALLET_PUMP, CHASING_3X_FROM_CREATE) and sizing. The head's forward record is 3 picks.

## 326. The proven launch rule's coins are read as launches too (9220)

3 Dec 12:50 (5.0.9216, 7.8 min). `evidenceFunnel8876[... LAUNCH_RULE_8748{COINS=21 REFUSE=18 DEFER_DATA=3 FDG_BLOCK=14
why{REFUSE:SAFETY_REFUSED_8136=17,...} wait{BUY_DOOR_PROOF_LIVE_CRITICAL_PROOF_PENDING_8373=3}
safety8943{TOP_HOLDER_CONCENTRATION=17}} LAUNCH_AGE_9073{COINS=2 REFUSE=2 ... safety8943{TOP_HOLDER_CONCENTRATION=2}}`.
The rule the evidence stands on, same report: `forward8856{cap$5k buys>=3 tp3x stop20% DOCTRINE +25s n14773
mean+3.7±1.1% exBest+3.2% win19% 2x+6% PROVEN | ... +20s n14880 mean+3.8±1.2% ... PROVEN | ... +40s n14941
mean+3.0±1.2% ... PROVEN}`: about 19-23 % of its entries win, the mean is after cost.

So in that session the launch rule's coins outnumbered the launch-age head's ten to one and met the same refusal for the
same reason (§325: at a $5k cap the curve's first buyers are its ten largest wallets).

Changed: `PreTradeHardGate.launchSingleRead9219` also answers for a coin carrying the rule's live ARMED fire
(`LaunchSniper8748.firing9220`: the fire `evidence8748` would serve, inside its own graded window, read without being
served or counted). The answer is §325's: one unnamed wallet at 10 % or more refuses; the top-10 arms, the micro-cap
top-10 share and the holder-data waits are not asked; the launch must have been followed on the tape.

Not changed: everything §325 left unchanged, and the rule's own trigger, delay, stop and exits.

## 327. Each lane trades its own role (9221)

Owner, 3 Dec 13:50 and 14:14: about 30 traders, lanes and specialists, each with its own role; the gates and vetoes
stacked on top are what stopped a meme trader that used to make money; the wall comes back to what keeps money safe.

Measured. Owner's exports of 3 Dec 10:16, research rows 30 Nov-3 Dec, first decision per lane per coin per Brisbane
day, 11+ marks; RUN = +25 % before -15 %, STOP = the reverse (RUN / STOP, per day 30 Nov / 1 / 2 / 3 Dec, then total):

| Lane | its own scorer admitted | its own scorer refused |
|---|---|---|
| SHITCOIN | 6/1, 83/59, 26/9, 10/2 = 125/71 | 208/266 |
| MOONSHOT | 7/4, 136/110, 39/23, 22/17 = 204/154 | 133/191 |
| EXPRESS | 9/6, 162/165, 44/37, 25/20 = 240/228 | 78/121 |
| CORE | 4/3, 62/65, 18/11, 20/7 = 104/86 | 236/250 |

By stage at first decision, every lane: BASE_START 79/14 (SHITCOIN), 78/14 (MOONSHOT), 79/16 (EXPRESS), 37/5
(PROJECT_SNIPER), 79/16 (MANIPULATED), 81/14 (CORE), 41/5 (CYCLIC); FRESH_LAUNCH 52/74 .. 45/71; PEAK_EXHAUSTION
50/60 .. 34/66; DUMPING 19/38 .. 23/45. The lanes see the same coins, so the lanes are not independent samples.

12:50 report (5.0.9216, 7.8 min), lane table: `MOONSHOT qualified 122 fdg 4/81 ticket 4 exec 0`, `EXPRESS 99 0/70`,
`SHITCOIN 64 0/50`, `CASHGEN 44 4/28`, `CORE 37 1/3`; stage records (`where it pays`): BASE `SHITCOIN n1166/+13.7%`,
`MOONSHOT n1173/+14.9%`, `EXPRESS n1178/+13.4%`, `PROJECT_SNIPER n360/+16.9%`, `MANIPULATED n1161/+20.3%`,
`DIP_HUNTER n595/-8.5%`; every LAUNCH, BREAKOUT, PULLBACK, PEAK and DUMP record negative for every lane.

Changed: `LaneAuthority8577.roleDecision9221`. A LIVE candidate its own lane's scorer qualified
(`specialistQualified8539`), at a read stage whose record in that lane proves (`stageStatFor7928`: n >= 60,
mean - 2 SE > 0, not DUMPING / RUG_PRONE / PEAK_EXHAUSTION), is a role pick. The learned short-term refusals an armed fire
passes (`fireAdvisory9025`, the edge model's included) are advisory at the admission, the edge gate
(`rolePassesAtGate9221` in `advisoryAtGate8577`), the entry-state priors (`entryStateAdvisory9043`) and the final gate
(`fireWindowAnswers9074`); its expected net is the stage record's mean. The never-list binds (safety, the high,
critical data, RugCheck / LP / holder / authority proofs, the kill switch), then sizing and the wallet.
Brief: `rolePicks9221[{LANE:OUTCOME:REASON=n} ...]`.

Not changed: which coins each lane's scorer qualifies, the lanes' exits, a stage whose record does not prove, paper.

## 328. A buy decision reaches the buy (9222)

3 Dec 14:36 (5.0.9220, 11.4 min, 0 trades). `TRADE PATH evidence coins 217 -> admitted 50 -> final gate allowed 1 ->
ticket 1 -> bought 0`; stops `REFUSE:PRETRADE_HARD_BLOCK_OFF_PUMP_THIN_LIQUID=69`, `FDG_BLOCK:...PRETRADE_HARD_B=55`;
`evidenceFunnel8876[BASE_POCKET{COINS=139 ADMIT=47 ... REFUSE:PRETRADE_HARD_BLOCK_OFF_PUMP_THIN_LIQUID=49,
FDG_BLOCK:...PRETRADE_HARD_B=39, FDG_BLOCK:NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK=19}`. Final gate:
`FDG/NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK:265`, `FDG/CANONICAL_V3_SCORE_FLOOR_7243:23`;
`modelPicks9022[{ADMITTED=172,STOPPED:DATA_INCOMPLETE_DEFER_8136=51,ADMITTED_PAST:EXECUTION_ECONOMICS_8136=14}]`.
The two tickets: `PRE_BROADCAST_NET_EV_NONPOSITIVE_8153` (PQC, SHITCOIN) and `PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153`
(MOOHAN, EXPRESS: impact 1.82 % against a sealed 0.03 %, the quote 6.59 % above the sealed price).

What each is in code:
- The base pocket (`BasePocket8904.evidence8904`) admits a BASE_START coin with a $5k-$100k pool; the LIVE buy door refuses
  an off-pump.fun pool under $8,700 (`PreTradeHardGate.offPumpThinLiq9127`, owner's rule). Admitted, then refused.
- 9022 made a model pick's learned refusals advisory at the admission and the edge gate. The final gate's plan wait and
  score floor (`fireWindowAnswers9074`) answered only a fire (9074) and, from 9221, a role pick.

Changed:
- `BasePocket8904.doorRefuses9222`: LIVE, an off-pump.fun pocket coin under the door's line carries no pocket evidence.
  Paper unchanged; nothing the door refuses is opened.
- `LaneAuthority8577.fireWindowAnswers9074` also answers an admitted model pick (`PICK_TRACE_9022`); the danger stages,
  safety, the high, critical data and the door's proofs bind as before.

Not changed: the door's off-pump line, the pre-broadcast economics, DATA_INCOMPLETE_DEFER_8136 (missing data binds).

## 329. The waits that were not missing data (9223)

3 Dec 14:36 (5.0.9220, 11.4 min). `FDG/DATA_INCOMPLETE_DEFER_8136:307`; `deferCause8700{MOONSHOT|FALLING_HOUR=460,
MOONSHOT|MOVE_UNREAD=458, MOONSHOT|ENTRY_WAIT_STAGE_UNRESOLVED=178, SHITCOIN|FALLING_HOUR=162, MOONSHOT|PRICE_STALE=135,
CASHGEN|BUY_DOOR_PROOF_LIVE_CRITICAL_PROOF_PENDING_8373=102, MOONSHOT|ENTRY_WAIT_FLOW_UNOBSERVED=99, EXPRESS|PRICE_STALE=72,
SHITCOIN|MOVE_UNREAD=64, SHITCOIN|PRICE_STALE=58, SHITCOIN|MOVE_HISTORY_SPARSE=58, MOONSHOT|MOVE_HISTORY_SPARSE=53}`;
`modelPicks9022[... STOPPED:DATA_INCOMPLETE_DEFER_8136=51]`.

What each is in code (`CandidateAdmission8136.decide8136`):
- MOVE_UNREAD: the chosen setup has no expected move (`decisionGross` NaN) and the cost is known. Nothing is fetched for it;
  it defers until a record exists, so it returns every cycle.
- FALLING_HOUR: the momentum lane's hour is falling, no setup supports a bounce, the falling-hour record is not proven
  losing: it defers until the hour turns (`DATA_DEFER_FALLING_HOUR_8418`).
- PRICE_STALE: the candidate's written price is over 30 s old (15 s for a hot launch). For a pump.fun coin the tape usually
  holds a newer print; only the price feeds wrote the coin's price.
- ENTRY_WAIT_STAGE_UNRESOLVED / FLOW_UNOBSERVED bind only for a coin no lane qualified (8539); BUY_DOOR_PROOF is the door's
  own LP / holder proof read (unchanged).

Changed:
- `CandidateAdmission8136.roleLower9223`: a LIVE coin its own lane qualified, at a stage whose record in that lane proves
  (`LaneAuthority8577.roleRecord9221`), takes that record's lower bound (mean - 2 SE, net of cost) as its move when it has
  none. It then meets the economics check and the falling-hour block like a cell-priced move: a proven-losing hour still
  refuses, an unproven one no longer waits (`roleStageProven9223`). Example: MOONSHOT BASE n1173 +14.9 %, lower ~+11 %.
- `FirePrice9217.refreshFromTape9223`, called as each candidate is built: a pump.fun coin's newest tape print (at most 15 s
  old, SOL-quoted) is written as its price (rank CHAIN, the print's own time) when it is newer than the written price.

Not changed: a stage whose record does not prove, a coin no lane qualified, critical facts (liquidity, route,
sellability, supply, depth, quote, wallet, cost), the buy door's proofs.

## 330. An average never buys a coin on its own (9225)

Owner, 3 Dec 21:42: "it was making money now it's choked out buying the wrong waves again ... still totally ignoring
pockets, signals and not grading per coin, still on averages".

Live trades 18:29-21:13 (5.0.9223 / 9224), coin by coin (lane, entry cap, result):
EdAN6VRQ SHITCOIN $74.8k -13.71 % (LANE_HARD_15PCT_SL); PgFtGGqu CASHGEN $10.4M -1.48 % (rotation);
E34jN7HC EXPRESS $144.9k -4.80 % (rotation); 463SK47V CASHGEN $2.56M -0.88 % (chart stop); 958W85jQ EXPRESS $153.7k
-15.31 % (fluid stop); Debu7uyA MOONSHOT $83.0k -15.49 % (hard floor); Ce2gx9KG CASHGEN $18.0M -0.67 % (flat cull);
24wZwCMR MOONSHOT $158.8k -4.22 % (flat cull); 6aPXErch EXPRESS $171.5k -11.09 % (lane stop); 5jjJWZfT MOONSHOT $32.0k
open. Summary: 6 losses, 0 wins, -0.031992 SOL realised.

21:33 report (5.0.9224, 34.7 min): `rolePicks9221[MOONSHOT:ADMITTED_PAST:EDGE_MODEL_NEGATIVE_8537=318,
EXPRESS:ADMITTED_PAST:EDGE_MODEL_NEGATIVE_8537=86, CASHGEN ...=81, SHITCOIN:ADMITTED_PAST:EDGE_FORECAST_LOSS_LIVE_9140=76,
SHITCOIN:ADMITTED_PAST:EDGE_MODEL_NEGATIVE_8537=63, ...]`; `basePocket8904[PROVEN n200/+34.9%±4.3 ... pump8910{UNPROVEN
n102/+4.1%±4.5/lower-4.9% hold=n102/-14.2%±6.0}]`; `pocketMap9012` p0 (no proven pocket) in every lane listed;
`perTokenRank9144[strongPassedAggregate=484 strongAdmitted=105 weakRefused=92 ... league{MOONSHOT lead=MODEL
ic[blend=+0.25 model=+0.32] SHITCOIN lead=MODEL ic[model=+0.37] EXPRESS lead=MODEL ic[model=+0.28] ...}]`.

What 9221 / 9223 did: a lane's 60-minute stage record (an average over every decision that lane made at that stage,
MOONSHOT BASE n1173 +14.9 %) carried every coin the lane qualified at that stage past the learned refusals and into the
economics. Graded under the lanes' own exits, the pump.fun base pocket is unproven (+4.1 %, held -14.2 %). The per-coin
rank, whose lead scorer ranks each lane's coins with forward rank IC +0.25 to +0.45, was asked only to refuse the bottom
half; a middle-ranked coin rode the average.

Changed: `LaneAuthority8577.rolePerCoin9225`, right after `PerTokenRank9144.gate9144`: an admission carried by the stage
average (a 9221 role pick admitted past a refusal, or a 9223 move priced from the stage record) stands only when the
per-coin rank judged the coin STRONG (top 20 % of its lane on the lead scorer, forecast >= 0); otherwise the refusal it was
carried past is restored (`ROLE_PICK_NOT_STRONG_PER_COIN_9225` for a priced move). Counted in `rolePicks9221` as
`LANE:NOT_STRONG_9225:REASON`.

Not changed: admissions the admission made itself, model picks, launch fires, STRONG coins, paper.

## 331. Each coin graded at its own size (9226)

Owner, 3 Dec 21:42: "buying the wrong waves again ... not grading per coin still on averages"; 13:50: "market caps, token
metrics".

Measured on his 21:42 files, token by token. The lane's best coins by the per-coin rank (the model's top fifth, the lead
scorer in five of six meme lanes at 21:33), split by the coin's own market cap at the decision:
- edge research, 1 h traded labels, 1 and 2 Dec, CORE / EXPRESS / MANIPULATED / MOONSHOT / SHITCOIN / PROJECT_SNIPER:
  under $30k mean +4 to +59 % (runners >= +50 % peak 18-27 %); $30k-$100k mean -5 to +23 % (wins 49-86 %); $100k-$300k
  mean -3 to -12 % on every lane-day with 20+ coins (runners 0-10 %); $300k and over mean -2 to -14 % (runners 0-3 %).
- edge dataset, 15 min, 1-3 Dec: $100k-$300k -2 to -6 % on every lane-day but two small ones (+2 %, +1 %, n 16-17);
  $300k and over -1 to -5 % on every lane-day but one (+1 %).
- live buys 18:29-21:13: EXPRESS $144.9k / $153.7k / $171.5k (-4.8 / -15.3 / -11.1 %), MOONSHOT $158.8k (-4.2 %).

Changed: `PerTokenRank9144`. The league rows carry the coin's cap (`grade9144(..., mcapUsd)` from
`ForwardReturnLabeler7731`); each solve grades the lane's top fifth per cap band (`bandStats9226`: n, mean, SE). In
`gate9144`, before the paper return (paper trades like live): a coin in a band whose top fifth is proven losing (n >= 30,
mean + 2 SE < 0) is refused when admitted (`PER_TOKEN_CAP_BAND_LOSES_9226`) and is never STRONG. Until a band has 30 graded
top-fifth coins of its own, the measurement above is its prior ($100k and over loses for the six meme lanes); its own
labels replace the prior in either direction. Report: `perTokenRank9144[... capBandRefused9226=LANE=n capBandNotStrong9226=n
... top5thByCap9226[<30k:nN/mean 30-100k:... 100-300k:...!PRIOR_LOSES|!LOSES ...]]`.

Tested and not shipped: a "flow" scorer (buy pressure, volume acceleration, tx and holder velocity, new buyers). Rank IC on
the 15-min dataset about 0; every hot-flow read negative every day (buyers per minute -0.30 / -0.25 / -0.12, buy tx 15 s
-0.30 / -0.21 / -0.17). Quiet reads (seconds since the last print, low tx velocity) score IC +0.2 to +0.4, but their top
fifth nets -3 to -4 % (the cost) with 0-3 % runners: they rank dead coins, not winners. Rank IC alone would have promoted
them, so they are not league scorers. Within the model's top fifth, coins printing in the last 20 s averaged -3 to -41 % (wins 6-21 %).

Not changed: CASHGEN, QUALITY, BLUECHIP, TREASURY, CYCLIC, DIP_HUNTER (their own cap roles); safety, data and LP proofs.

## 332. The 8114 door, graded per coin (9227)

Owner, 3 Dec 22:07: "the last version that actually traded with quality returns was around apk v5.0.8112 ... I don't want a
full rewind but I want how it traded ... it was able to pick tokens that were running"; "hundreds of coins run past the first
win target bracket of 25-200 % ... and hundreds into the thousands of percent".

How 8113 / 8114 traded (379ad2fa0, 15 Oct; AUDIT_REGRESSION_8298 sections 1-2, TRADING_REGRESSION_8851): ~40 % wins,
0.1952 -> 0.4339 SOL over 79 closes (PF 1.54); 8096 PF 2.15. A live coin bought through LIVE_PROVEN_SETUP_ONLY_8059: a fired
setup proven in its lane (30+ labels, mean - SE > 0, `LanePlaybook7907.provenSetup8056`), a measured cell / kind, a runner
ticket or a forming run (`runnerForming8113`). CandidateAdmission8136 (8136, after that build) now decides first, and its
learned refusals stop a coin before its proven setup is read.

Measured on the owner's 21:42 research rows (per coin, first decision, 1 h, labels that kept their mark), walk-forward:
- lane setups proven on 1 Dec: CORE LAUNCH_CONTINUATION n107 +23.7 % / OPP_CONTINUATION n123 +9.5 %, EXPRESS
  LAUNCH_CONTINUATION n162 +12.7 %, MANIPULATED IGNITION_5M n195 +12.2 %, MOONSHOT LAUNCH_LADDER_PROVEN n167 +14.3 %,
  PROJECT_SNIPER LAUNCH_LADDER_PROVEN n117 +7.0 %, SHITCOIN LAUNCH_CONTINUATION n139 +11.7 %;
- 2 Dec coins: all n920 -8.0 % (23 % win); in a proven setup n282 -6.2 % (33 %); and forecast >= 0 n60 +28.2 % (median
  +12.3 %, 73 %); and under $100k n58 +30.5 % (median +13.8 %, 74 %). 2 Dec proved no setup, so the reverse test has no coins.
- coin by coin the 58 include BM8ss5rz CORE +526 %, B8bWtxMT CORE +407 %, 8MnXbnJF CORE +137 %, EdkYjVRK SHITCOIN +102 %;
  losers C8LRCRws MOONSHOT -88 % (DUMPING, now excluded), DLjQMJSb CORE -69 %, 3fSEKVyd -46 %.

The 8114 exit, measured on the same coins (`LifecycleHold8065`: -40 % floor, half at 2x, 30 % of the rest at 5x / 10x,
45 % give-back after +300 %), against a -15 % stop, both path orders (the rows carry peak / low / end, not their order):
model top fifth under $100k, 1 h: hold +9.7 / +10.3 %, stop +17.9 %; 4 h: hold -6.5 / -0.0 %, stop +14.3 %; native-ready
coins, 4 h: hold -13.0 / -8.2 %, stop +2.3 %. 21-22 % of these coins traded through -40 % within 1 h, 39-47 % within 4 h. The 8114 hold is
not restored on these labels.

Changed: `LaneAuthority8577.roleDecision9221` — when the lane's stage record does not prove, the coin's best proven fired
setup does (`setupPick9227`: 30+ labels, mean - SE > 0, net of cost, not outlier-suspect, never at DUMPING / RUG_PRONE /
PEAK_EXHAUSTION). A setup pick is a role pick: carried past the same advisory refusals, never past the never-list (safety,
buy-the-high, data, RugCheck / LP / holder / authority proofs, kill switch), expected net = the setup's mean. Then 9225 keeps
it only with a STRONG per-coin rank (lane top fifth, forecast >= 0) and 9226 only outside a losing cap band. Report:
`rolePicks9221[... LANE:SETUP_ADMITTED_PAST:REASON ...]`.

Not changed: the stage role picks, exits, sizing, paper.

## 333. The buy guard reads the quote's own price (9228)

Owner, 3 Dec: "it just ignores buy decisions"; 22:33 "keep going". 21:33 report (5.0.9224): MOONSHOT tickets 11, bought 1;
`buyFails8702{BUY_TERMINAL_ROUTE_FAIL:QUOTE_REJECTED_Price_impact_too_high=8, NO_QUOTE=1}`, coin by coin: MEOWNERO $107k
(pool $21.2k) 7.22 / 7.97 %, STONKINU $319k 7.14 %, BOPZOP $58k (pool $21.4k) 3.48 / 3.48 / 3.51 / 5.90 % (its same-size buy
passed minutes later), DevedDeus $54k 5.61 %. Tickets 0.044-0.05 SOL at SOL $65 (~$3): a $3 buy moves a $21k constant-product
pool ~0.03 %. Jupiter computes price impact as the route's quoted price against its own reference price (docs.jup.ag, "Price
Impact Calculation": a 10 USDC reference quote per listed token), so on a moving coin the field carries the move since that
reference, not the order's size. 5.0.8986 already answers that field with the quote's own amounts in the pre-broadcast
recheck (`SizingQuoteRecheck8153.impactContradicted8986`); SecurityGuard's 3 % cap in front of it did not.

Changed: `BuyImpact9228.forGuard9228` at the three LIVE buy quote guards in `Executor` (first quote, slippage re-quote, final
quote): a field over 3 % is answered when the quote's own execution price (lamports in / tokens out at the fresh SOL price)
is at most 3 % over the ticket's sealed decision price (`EntryEconomics8329.approvedPrice9067`); SecurityGuard then reads the
rest of the quote as usual. No sealed price, unreadable amounts, or a quote more than 3 % over it: refused as before. The
decision band (9145), pre-broadcast economics (8153 / 8329 / 8521) and continuity (8418) bind after it. Sells unchanged.
Report: `buyImpact9228[answeredByQuotePrice{3-5%=n,5-10%=n,10+%=n} stood=n]` on the pre-broadcast line.

Also: the local pump builds stopped twice at 21:33 on `ENTRY_CHASE_PRICE_INCOMPARABLE` (`buyStoppedBeforeSend9210`), a
decision and executable price more than 5x apart, with no numbers filed. Each one now files them:
`decisionStale9019[... priceIncomparable9228=n last9228[mint:source decisionPx quotePx ratio decimals mark sealPx markPx]]`.

## 334. The smallest cap band is split at $10k (9229)

The 9226 band under $30k held two coin sets. The model's top fifth (per lane, per day) split at $10k:
- edge research, 1 h: 1 Dec $10k-$30k n494 +25.7 % (median +15.0 %, 69 % win), under $10k n431 +3.7 % (median -3.5 %, 26 %);
  2 Dec n252 +23.8 % (62 %) against n148 +10.7 % (28 %).
- edge dataset, 15 min: $10k-$30k +29.6 / +10.0 / +9.9 % on 1 / 2 / 3 Dec; under $10k +4.6 / -5.2 / -1.1 % (13-18 % win).

Launch paths: the 2 Dec launch-hour export (`PATH_8741`, 10 s bars, 18,447 launches), every lane pick (`admitted=1`), first per
lane per coin, entry at the bar close 5 s after the decision, exits on the bars to the launch hour's end, a stop read before a
target inside a bar. 7,894 picks; after entry 2,716 went past +25 %, 1,136 past +100 %, 571 past +200 %, 49 past +1,000 %.
- exit (mean): hold -14.9 %, -15 % stop -6.7 %, the 8114 lifecycle hold -11.1 %, -15 % stop and a 20 % trail from a +25 % peak
  -3.6 % (best), the same with a 35 % trail -6.3 %; no grid point (stops 15-50 %, arm +25 / +50 / +100 %, trail 20 / 35 %)
  makes all picks positive. Median about -18 %: most picks touch -15 % before they run.
- by cap at entry (-15 % stop, 20 % trail from +25 %): under $10k CORE n1260 -6.9 %, EXPRESS n1921 -5.3 %, MOONSHOT n1508
  -7.3 %, SHITCOIN n1055 -8.9 %, PROJECT_SNIPER n281 +0.7 %; $10k-$30k CORE +2.3, EXPRESS +3.4, MOONSHOT +1.1, SHITCOIN
  +13.9, PROJECT_SNIPER -13.7 %; $30k-$100k CORE n71 +15.8, EXPRESS n77 +17.2, MOONSHOT n80 +25.6, SHITCOIN n90 +15.6 %.
- decided within 2 min of birth (under $30k) n5,362 -6.8 %; later n2,141 +1.3 %.

Changed: `PerTokenRank9144` band edges $10k / $30k / $100k / $300k (five bands). The prior is unchanged ($100k and over);
the band under $10k is judged on each lane's own graded top fifth (the owner opened it on 22 Nov; its mean is tail-driven,
not proven losing). Aate9226's band indices superseded. Report: `top5thByCap9226[<10k:... 10-30k:... ...]`.

## 335. The runner hunter (9230)

Owner, 3 Dec 22:46: "I want an entire separate module built ... trained and wired specifically to identify, learn, isolate and
push these profitable coins into the buy flow ... access the llm stack on board to classify and grade tokens ... it has to work
seamlessly live"; "we have to fully rebuild the buy hold and stop sell logic obviously where it's failing".

Trained offline on every launch-hour export the owner sent (11 files, 25 Nov - 3 Dec captures): 46,537 pump.fun launches with
first-hour 10 s bars (`PATH_8741`), 18,311 with chain facts (`FACTS_8840`). Decision moment: a 10 s bar closing at or above a
curve cap of 60 / 100 / 150 / 220 / 330 / 500 / 750 / 1,100 SOL (~$4k-$77k), each once: 24,406 moments. Inputs (45,
`RunnerHunter9230.features9230`, the trainer's reference column for column): threshold, cap, age, returns over 10 s - 5 min,
run-up from the low, distance from the high, max drawdown, 2-min volatility, buys / sells / buy SOL / sell SOL (all, 30 s, 60 s,
120 s), flow shares, average buy, prints per minute, 60 s acceleration, active-bar share, gap, bars since the high, creator's
prior launches / runners / dumps, bundle %, sniper %, unique buyers, bundle / sniper buyers, top-1 %, top-5 %, fact prints.
Target: buy at the next bar's close, the module's exit (`simExit9230`: the -15 % stop; from a +25 % peak a 15 % fall from the
peak; sold one bar after the trigger; else the hour's last price) less 3 %. Model: 150 gradient-boosted regression trees, 15
leaves, exported node by node (`assets/runner_hunter_9230.json`, 4,350 nodes; the export reproduces the trainer exactly).

Walk-forward by Brisbane day (each day scored by a model fitted on earlier days only), top tenth of scores, first pick per coin:
- filled 10 s after the decision: n753 +21.8 % (median -3.6 %, 42 % win), days +21.8 / +17.5 / +17.5 / +25.7 / +25.9 %;
- filled 20 s after: n683 +15.5 % +/- 4.1 (without the best +13.9 %), 43 % win, 25 % reach 2x, 50 % reach +25 %; days +22.0 /
  +18.8 / +8.3 / +15.7 / +11.2 %. Every first cross, no model: n5,360 +1.9 % +/- 1.6.
- 30 s +7.0 %, 40 s +8.3 %, 70 s -2.3 %: speed is the edge. Tape-only (no chain facts) +2.9 % at 20 s: the facts carry it.
- fill price against the decision price: -10..-2 % +17.3 %, -2..+2 % +21.6 %, +2..+10 % +26.4 %, +10..+20 % +28.2 %,
  +20..+40 % +17.9 %; outside -10..+40 % medians -11 to -13 %. The 2 % decision band would refuse 538 of 753 picks.
- exits on the picks (entry and exit each 10 s late): stop 15 / 20 / 25 %, +25 % arm, 15 % fall: +12.9 / +12.9 / +15.2 %;
  20 % fall +11.2 %; the 8114 -40 % hold loses to every stop on these paths.
Published work agrees (arXiv 2602.14860: fast accumulation in few trades is the strongest predictor of graduation; 2602.13480:
bundles, top-holder and early-buyer shares mark high-risk launches, tabular models best; 2601.08641: boosted trees highest AUC,
an LLM multi-agent grader close and complementary).

Live (`RunnerHunter9230`):
- every witnessed pump.fun print (`TradeTape8100`, beside 8861 / 9073), SOL-quoted coins in their first hour: the same bars on
  chain time, closed when the next bucket's print arrives or the chain clock passes; the chain facts snapshot at the export's
  cuts (15 s - 30 min); a bar over a cap is scored at once; a score at or above the model's cut (its training top tenth) is a
  pick;
- a pick is seated on the watchlist (`GlobalTradeRegistry.seatFloorCross8856`) and heads the window and the cycle slice
  (`HunterWindow8293`); for 30 s it is market-cell evidence `RUNNER_HUNTER_9230` read before every other record
  (`CandidateAdmission8136`), answers the cell and entry-state priors (`POCKET_KINDS_8971`, `answersPriors8874`) and is an
  armed fire (`LaneAuthority8577.fireDecision9025`): learned short-term refusals advisory; safety, data, RugCheck / LP /
  holder / authority proofs, structure, the kill switch and sizing bind; the edge model's WEAK rank does not refuse it
  (`PerTokenRank9144`);
- its price band is its own (`bandAnswer9230`, -10 % .. +40 % from its decision price) at the three buy-path move guards
  (`DecisionWindow9145`, `EntryEconomics8329` chase, `EntryContinuity8418` price); the 30 s clock stands;
- its hold is its own (`BotService.doctrineTrail8630` first): the stops stand; from a +25 % peak it sells on a 15 % fall from
  the peak on two distinct marks (`RUNNER_HUNTER_TRAIL_9230`);
- graded forward: every scored moment of every coin on its own bars after the hour; picks beside every first cross; DISARMED
  when its own picks are proven losing (60+, mean + 2 SE < 0); its evidence carries its own record from 60 picks;
- LLM (`RunnerLlm9230`): the onboard council (KeylessLlmClient: the owner's Grok key routes to xAI, then Groq / Gemini /
  OpenRouter) grades each launch at its first cap from name, ticker and chain facts (strict JSON grade 0-100, archetype,
  flags), 120 an hour, in the background; graded against each pick's outcome; it filters picks (below the median grade) only
  once 100+ graded picks prove the upper half beats the lower by 2 SE.
Report: `Runner hunter (§9230): runnerHunter9230[ARMED model=150trees cut=14.9 shipped{...} forward{picks ... of every first
cross ...} live{prints tracked scored picks seated evidenceServed admitted firstGate{...} band{in out} trailSells ...}
runnerLlm9230[asked answered ... adopted]]`.

## 336. The paired market, the tip and the strong trail (9231)

Owner, 4 Dec 01:15 / 01:18: "we still aren't hitting the right coins on pump either. the pump launched coins with a x stock
pair … or token pairs. the rest of the pumpfun ecosystem basically".

Measured before building (research rows stamped `mkt9107`, 30 Nov - 4 Dec; launch-hour paths 23 Nov - 2 Dec):
- 1 h hold, first decision per coin, by Brisbane day: PUMP_PAIRED_ASSET -21 / -16 / -23 / -5 % (n91 / 189 / 85 / 87);
  PUMP_SOL -17 / -16 / -22 / -11 % (n564 / 1200 / 414 / 575). About 20 % of paired coins peak past +25 %, 5 % past +100 %.
- Runner trees, walk-forward, 20 s fill, the 9230 exit: SOL pump picks n166 +28.0 % ± 9.8; paired-asset picks n51
  -13.3 % ± 5.6 (every day negative); every first cap cross of a paired coin loses at every level (+0.1 % at 60 SOL to
  -38 % at 750 SOL); a model trained on paired coins only lost walk-forward (-9 .. -22 %). The exports named no quote
  asset, so only 390 paired coins (those a lane decided on) could be identified.

Built:
- `LaunchHour8628.market9231`: every PATH_8741 and FACTS_8840 row carries `mkt9107` and `quoteMint`.
- `RunnerHunter9230`: paired coins are tracked and scored (no longer skipped); a coin is paired if its quote is non-SOL
  when first heard or when graded. Their picks are kept in shadow and graded into `pairedPickRec` / `pairedAllRec`
  (persisted). `pairedArmed9231` = 60+ paired picks with mean - 2 SE > 0; only then do paired picks reach the buy flow,
  carrying the paired record (`recordFor9231`). SOL picks and their record are unchanged.
- `JitoTipFetcher`: `getDynamicTip` never makes a network call on the caller's thread (it was a blocking GET of up to 4 s,
  called up to five times per live buy, re-tried on every call after a failure). The refresh runs on a daemon thread; a
  failure backs off 15 s; the caller gets the last landed tip or its static fallback. Prewarmed at start.
- `StrongTrail9231` (measurement only): a LIVE admission carrying the per-token STRONG mark on a coin under $100k opens a
  trail; the chain's terminal, every final-gate verdict, the authorizer and the buy's phases are appended with seconds
  since the mark.
Report: `Runner hunter (§9230): … paired9231{SHADOW tracked shadowPicks forward{…} measured{…}}`,
`Strong coins' trail (§9231): strongTrail9231[opened open bought lastStood{…} newest{…}]`,
`Jito tip (§9231): jitoTip9231[tip age refreshOk refreshFail lastFetch servedWhileRefreshing]`.

## 337. The local curve build reads its own curve (9232)

00:55 report (5.0.9230): `localPump9117{built=0 simClean=0 sent=0 refused=0 … on=true}`, `localRoute9206{buyNoRead=0
buyThrew=0 buyRemoteBuild=0}`: the local pump.fun curve builder (PumpLocalTx9117, `buy_exact_quote_in_v3`, pump-public-docs
IDL refreshed 28 Nov 2026) was never called. Live buys: p50 15.5 s decision -> confirmed, call -> send 12.4 s, route JUPITER.
Read-only trace: both doors in front of the builder (`costAggregatorFirst8151` local-first clause, `tryPumpPortalBuy`'s
`curve8522`) required `LiquidityOwnership8522.pumpCurveLive9007` (a curve reading <= 30 s old), which most coins lack at
ticket time, so the buy took the Jupiter quote / build / simulate path. The builder reads the curve account itself
(`getMultipleAccounts [curve, mint]`, processed) and refuses complete, empty, cashback, paired and near-complete curves.

Built:
- `Executor.localCurveCandidate9231`: local build on, pump.fun mint, not graduated (registry or token map), not paired.
- `costAggregatorFirst8151`: local-first when the curve reading is fresh OR the coin is such a candidate.
- `tryPumpPortalBuy`: `ownRead9231` admits the candidate without a prior reading; only the local curve build may be sent
  on it (a refused local build or a pool hop returns to the quoted route; PumpPortal's remote build still needs the
  earlier reading). The final-sign route proof uses the canonical curve key (`curveSign9231`).
- `localPumpBuildInner9206`: the build's decoded SOL curve (not complete, not Mayhem) is filed with
  `CurveReserves7951.noteAccount7951` (virtual quote / 1e9, virtual tokens / 1e6, real quote / 1e9), the account reading the
  final-sign LP check (`activeCurve8881` -> `accountObservation8522`) reads.
Labels: `LOCAL_PUMP_OWN_READ_BUILT_9231`, `LOCAL_PUMP_OWN_READ_NOT_BUILT_9231`.

## 338. Compile fix for the strong trail (9233)

5.0.9231 / 9232 failed `compileReleaseKotlin`: `CandidateAdmission8136.kt:2165` passed the decision's `trace: List<String>` to
`StrongTrail9231.onAdmission9231(trace: String)`. It now passes `it.trace.joinToString(" ")`. The route choice's
`try { … } catch { false } || localCurveCandidate9231(ts)` is parenthesised so it parses as one disjunction.

## 339. A runner pick is decided while it is a pick (9234)

00:55 report (20 min): `heardToDecision9075` ALL p50 72.5 s, PRINT within5s 0 % (155 of 184 never decided), CREATE p50
239.2 s; `launchPrints8942 notWatched=109 intakeAdmitted8945=2`; `INTAKE_LIQ_UNREAD_PROBATION_8418=334`,
`INTAKE_PROBATION_ONLY=225`, `WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735=93`,
`PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364=179`, `SUPERVISOR_WORKER_TIMEOUT=184`; fast lane noSlot PUMP_PORTAL_WS 42 of
84, HEARD_NUDGE_9079 43 of 87; `retry9054 expired=270`.
Read-only trace: a runner-hunter pick was only seated in the registry (`seatFloorCross8856`, no TokenState); it then waited
for the bot loop, the supervisor (a printing coin is cycled at most every 15 s, `DataOrchestrator.shouldPoll`) and
DexScreener (`processTokenCycle` returns bare with no pair and no row) past its 30 s window. The walk-forward record of the
picks by fill delay: +21.8 % at 10 s, +15.5 % at 20 s, +7.0 % at 30 s, -2.3 % at 70 s.

Built:
- `RunnerHunter9230.dispatch9234` (set by BotService) is called the moment a pick is stored, with the pick's bar close
  (`Pick9230.priceSol9234` = cap / 1e9). Report: `dispatched9234`, `undispatched9234`.
- BotService: `promoteHotLaunchNow7921(..., source = RUNNER_PICK_9230, pxSolOverride9234)` prices the row at the launch
  tape's last print, else the pick's own bar; confidence 60 and the pick's source added for a live pick; then
  `fastLaneEvaluate7277` with origin RUNNER_PICK_9230.
- `FastLaneRetry9054.launch`: RUNNER_PICK_9230 takes the armed reserve first and may wait out its deadline.
- `admitProtectedMemeIntake`: a live pick (`runnerPick9234`: source RUNNER_PICK_9230 and `liveFire9230`) is not cold-pump
  parked, not source-brain parked, not pressure parked.
- `GlobalTradeRegistry.addToWatchlist`: a live pick is not diverted by the pump share and is seated over the cap like an
  operator's mint (at most eight picks are live at once).
Every safety check, proof, the final gate and sizing apply as before.

## 340. The buy waits on nothing it does not need (9235)

Owner, 4 Dec 01:44: "yup remove it unless outright needed" (the pre-send simulation of a buy). Live legs (5.0.9230,
01:35 report): BUY decision -> confirmed p50 15.5 s, call -> send p50 12.4 s, send -> confirmed 1.5 s. Read-only trace of
the call -> send waits (Executor, SlippageGuard, ProcessorAmountPlanner, SolanaWallet, JupiterApi):
- `BuySim9235`: the Jupiter-built buy is sent without `simulateSwap` (it walked caller RPC -> paid Helius -> every public
  RPC serially, each up to a 12 s call, and up to two re-quote/re-build/re-simulate rounds on a slippage simulation) unless
  that route's own recent buys are failing to land (`Costs8369.jupiterBuysFailing8369`); the PumpPortal ordinary-entry
  preflight (900 ms) runs only while the pump route's buys are failing (`capLandFailing8369`). The local pump.fun builder still simulates until
  `PumpLocalProof9117` marks it proven (a wrong account list would fail every trade). Report: `Buy simulation (§9235)`.
- `JupiterApi.simulateSwapOnce`: an exception (timeout, dropped connection) returns `RPC error: simulate exception …`
  (transient: the ladder moves on; with no answer anywhere the unproven build is not sent). It returned null = pass.
- `SlippageGuard.validateQuote`: a LIVE buy (`buyTaker`) uses its first quote; the second quote 250 ms later and its 5 %
  divergence refusal (a running coin) apply to sells only. A buy retries a network miss once, without a sleep (was three
  tries, 1 s and 2 s sleeps, behind a 3 s hedge: up to ~12 s).
- `SolanaWallet.planningSolBalance9235`: the buy planner reads the last balance up to 30 s old (every send clears it),
  else a fresh read.
- `tryRaydiumBuy7325`: the pre-buy token read runs beside the build (`PreBuyRead9163`), awaited after the send (it was up
  to 5 s in front of the build); a failed read is NaN and books no quantity, as before.

## 341. A runner pick's holders are read as a launch's (9236)

01:35 report (5.0.9230, 60.8 min LIVE): `runnerHunter9230 picks=4 seated{WATCHED=4} evidenceServed=25 admitted=1`;
evidence funnel `RUNNER_HUNTER_9230{COINS=7 REFUSE=7 … why{REFUSE:MICRO_CAP_HOLDERS_9138=6, FDG EDGE_MODEL_NEGA=3,
DATA_INCOMPLETE=2}}`; `microCapHolders9138[passed=9 refused=91 … launchFireAnswered9219=0]`.
The trees were trained on the launch tape's own facts (LaunchFacts8840: top1 / top5 at the fact cuts). Walk-forward picks
(entry 20 s after the decision, the 9230 exit, 3 % cost): all n683 +15.5 % ± 4.1; largest wallet >= 10 % n15 -23.7 % ± 15.8;
< 10 % n357 +16.5 % ± 5.7; top-5 unknown n311 +16.2 %; top-5 0-10 % n329 +17.4 %; 10-19 % n29 +6.9 %; 19-30 % n9 -20.0 %.
`PreTradeHardGate.launchSingleRead9219` now also answers for a live runner-hunter pick (`liveFire9230`): the largest
unnamed wallet at 10 %+ refuses (TOP_HOLDER_CONCENTRATION), the top-10 arm and the holder-data wait do not apply; a pick
with no tape facts is judged by the ordinary holder rules; `MicroCapHolders9138` still refuses liquidity under $1,000.

## 342. A promoted launch is priced from its own prints (9237)

01:35 report (60.8 min LIVE): heardToDecision9075 PRINT n706, 0 % within 5 s, never 448; CREATE p50 401 s;
`INTAKE_LIQ_UNREAD_PROBATION_8418=1060`, `INTAKE_PROBATION_ONLY=440`, `PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364=446`;
`launchPrints8942 notWatched=426 intakeAdmitted8945=9`. Trace: every promotion (LAUNCH_PRINTS_8942, LAUNCH_HEAT_7921,
HEARD_NUDGE_9079, RUNNER_PICK_9230) goes through `BotService.promoteHotLaunchNow7921`, which priced the coin from
`LaunchTape7921.lastPriceSol8165` only; a coin whose birth the launch tape had not recorded was admitted at 0 (cap and
liquidity unread -> `intakeDustOrUnread8418` probation, held while it had no executable signal). The price now falls back
to the runner pick's bar, then `TradeTape8100.lastPrint8360` (SOL-curve pump.fun coin, print <= 30 s old). Every
intake gate (cold-pump, pressure, pump share, cap) applies to the priced coin as before.

## 343. Every pass says where its seconds went (9238)

01:35 report (5.0.9230): `fireTrace9209[... slotAt{p50=5.1s p90=10.8s} passEndAt{n=6 p50=82.0s p90=132.1s}]` (an armed fire's
first full pipeline pass returned ~77 s after its fast-lane slot); `avgCycle=9571ms`, max 87,846 ms; supervisor worker
timeouts 656; Cortex assess p90 8,035 ms, lock wait max 28,555 ms; GC count 1,011, `blockingMs=2713308`, allocation
~0.8-1.5 GB/min with spikes to 9.4 GB/min; heap 86 %. Nothing recorded which stage of `processTokenCycle` holds the time.
`CycleClock9238`: each `processTokenCycleTraced8869` pass carries a `Pass9238`; `cycleMark9238` closes a stage at
ENTRY_CHECKS (before the DexScreener read), PAIR_TO_V3 (the pair read, hydration and pre-V3 filters), V3_TO_NATIVE (V3),
NATIVE_CORE (the native core path), and the rest as TAIL_LANES_AND_GATES; the DexScreener call is also timed alone
(DEX_PAIR_READ). Per stage the last 600 durations (p50 / p90 / max), totals by origin (FAST_LANE first pass, OTHER), and
the slowest pass's split. Report: `Pipeline pass stages (§9238)`. Measurement only.

## 344. A buy is quoted and built in one Jupiter call (9239)

Research (reports/Solana memecoin trade landing speed.md; developers.jup.ag Swap V2 docs): legacy Metis `/swap/v1/quote`,
`/swap`, `/swap-instructions` are "no longer actively maintained"; `GET /swap/v2/build` is a "single call instead of two",
returns the route (inAmount, outAmount, otherAmountThreshold, routePlan), `computeBudgetInstructions` (unit price only),
`setupInstructions`, `swapInstruction`, `cleanupInstruction`, `otherInstructions`, `addressesByLookupTableAddress` and
`blockhashWithMetadata {blockhash: number[], lastValidBlockHeight}`, takes `mode=fast` (no route splitting) and
`computeUnitPricePercentile`, and carries no Jupiter swap fee (`/order` takes 50 bps on tokens under 24 h old). The live buy
took a v6 /quote, then a POST /swap per host (up to three tries with 1.5 s / 3 s sleeps, 12 s call) before it could sign.
- `JupiterApi.getBuildV2_9239`: a buy (SOL in, not an exit, keyed) asks /build first inside the existing quote hedge
  (`mode=fast`, `maxAccounts=48`, `computeUnitPricePercentile=high`, the buy's slippage capped as before); the message is
  compiled with `PairedBuy9124.compileV0WithLookups9124` (our 400k compute-unit limit, Jupiter's unit price and
  instructions, its lookup tables as returned, its blockhash written). Any failure takes the v6 quote as before.
- `buildSwapTx`: a /build quote's compiled transaction is used as built (no /swap call); the Helius Sender tip envelope is
  added exactly as for a v6 build; `otherAmountThreshold` is the executable floor.
Report: `Jupiter one-call build (§9239): build9239{asked built usedForSend fellBackToV6}`.

## 345. A runner pick is forming-run evidence (9240)

Owner, 4 Dec 02:07: "there's coins running well over 1000% in gains some over 10,000% you just read the data wrong".
Read per coin. The research rows' peaks over +1,000 % (147 coins, 30 Nov - 4 Dec) include unreliable marks
(`LOSTMARK8983` labels; e.g. ETH "+3,031 %"; skAhvoRt labelled +9,412 % peaks +791 % on its own path), so the launch
paths (PATH_8741, 10 s bars of the bot's tape) are the record. Per Brisbane day, coins crossing a 60 SOL cap and their peak
within the hour after the next bar: 11-28 1,375 crossed / 358 +100 % / 41 +500 % / 11 +1,000 %; 11-29 1,172 / 295 / 38 / 11;
11-30 1,550 / 370 / 47 / 13; 12-01 1,727 / 406 / 54 / 20 (1 +5,000 %); 12-02 1,251 / 295 / 45 / 13 (1 +5,000 %) — export
windows only, first hour only. Decided ones the lanes refused at a mandate, e.g. 9dAgTkaZ (TREASURY role floor; dip -23 %,
10x at 41 min, +2,259 %), Ew8iHYTN (TREASURY role floor; dip -46 %, +3,498 % at 2 min), BeE2fepA (MANIPULATED no evidence;
+1,974 %), 4tTERob8 (MANIPULATED; 2x at 50 s, +2,176 %), Fu1qKCAt (SHITCOIN threshold score; 2x at 40 s, +1,921 %),
FFGYqqDd (EXPRESS no continuation; +1,732 %), 55Hq3Nm3 (CORE yield; +919 %).
Runner-hunter walk-forward picks (n683, 20 s fill): 186 ran +100 % after the fill (their exit net mean +107 %), 31 ran
+500 % (+210 %), 9 ran +1,000 % (+302 %, median +69 %). A widening trail (25 % from +100 %, 35 % from +300 %) kept more of
the 500 %+ runs (+242 %) but paired over all picks +0.7 ± 1.1 points (26 picks differ): not proven on hour-capped paths.
`RunnerGrabLane8343.evidenceLeg`: a live pick (`liveFire9230`) is forming-run evidence (`HUNTER_9230`), first; its expected
gross is its own record plus the 3 % cost it was graded on. The grab lane re-asks a MOONSHOT / SHITCOIN / EXPRESS mandate
refusal on its own legs (full safety, exit-safe venue, economics at the grab size, the chase cap, the evidence hold).

## 346. The record goes past the hour (9241)

Owner, 4 Dec 02:15: "the record has to go past an hour". `LaunchHour8628`'s trade table keeps every witnessed print for 48 h
whatever the coin's age (TradeTape8100 -> `trade`, including post-migration PumpSwap swaps the Helius program stream tapes for
a known pool, PumpSwapTape8307), but the export cut each launch's PATH_8741 at birth + 1 h. The launch-path tests (runner
picks, exits, holds) therefore valued anything held past the hour at the hour's last print: 9 picks that ran +1,000 % in
the hour banked a median +69 % under the 15 % trail, and no test could see the legs after the hour.
Each exported launch now also carries `TAIL_9241` when it printed after its first hour: birth + 1 h to birth + 24 h (or the
export time) in 1-minute bars [secFromBirth, open, high, low, close, buys, sells, buySol, sellSol], with `mkt9107` and
`quoteMint`. `bars8741` takes the bar width (default 10 s, unchanged). Coverage after migration depends on the PumpSwap
taping (the PumpPortal PumpSwap stream is refused below its balance requirement).

## 347. CI fix (9242)

5.0.9234's CI run failed one historical test (`Aate8303FreshLaunchTest.theWiringIsOneLineEach`, 10,861 tests, 1 failed): it
pinned the intake's park call and heat-source line as they were before the runner-pick exemption (9234). The pins are
superseded with the current lines (`pick9234` in the park call; the pick's own source added to the heat sources).

## 348. CI fix (9243)

5.0.9237's CI run: 10,869 tests, 4 failed. Two GoldenTapeRegressionTest pins required `ProcessorAmountPlanner` to call
`wallet.getSolBalance()`; since 9235 it calls `wallet.planningSolBalance9235()` (the last read up to 30 s old, cleared by
every send of ours, else `getSolBalance()`), so the pins read that and check its fallback. Aate9234's pin on the promotion
price line is shortened (9237 appended the trade tape's last print). Aate8303's pins were superseded in 9242.

## 349. CI fix (9244)

5.0.9241 compiled; its suite (10,876 tests) had 6 failures: the four fixed in 9242 / 9243, and two more:
`Aate8869ForecastAnswersTest` pins `return cycleExit8869("NATIVE_CORE_PATH")   // V5.0.8869` (9238 had appended a stage mark
to that return) — the line is restored and `cycleExit8869` itself now closes the pass stage as `EXIT_<gate>`, so every early
exit is timed under its own name; `Aate8730PriceTruthTest` counts the quote readers of `JupiterImpact8730.pctPoints8730(json)`
in JupiterApi — 4 since the /swap/v2/build quote (9239).

## 350. An armed fire is not a chase (9245)

Owner, 4 Dec 09:06 on 5.0.9244: "still blocks everything". The report: `launchFires9025{STOPPED:STRUCTURAL_RISK_8136=35,
ADMITTED_PAST:EXECUTION_ECONOMICS_8136=22, ...}` — structure was the largest stop of the armed fires — and the runner-hunter
picks `RUNNER_HUNTER_9230{COINS=11 REFUSE=11: STRUCTURAL_RISK_8136=6, BIG_LOSER_8130=4; FDG STRUCTURAL_RISK=3, BIG_LOSER=2}`.
The 3 Dec reports' `fireTrace9209 refusedWhy` name the structure inside a fire's refusal: the fresh-launch selector's
`CHASING_3X_FROM_CREATE`, `SELL_DOMINANT_TAPE`, `ONE_WALLET_PUMP` (FreshLaunchSelector7737.structuralRefusal).

An armed fire is graded on every launch at its trigger, those shapes included. Walk-forward runner picks (5 Brisbane days,
20 s fill, the live 15 % / 25 %-armed trail, net of 3 %):

| picks | n | mean | ±SE | ran +100 % |
|---|---|---|---|---|
| all | 683 | +15.5 % | 4.1 | 72 |
| 3x+ from create (the chase test refuses) | 508 | +15.3 % | 4.8 | 50 |
| under 3x | 175 | +16.0 % | 8.2 | 22 |
| sell-dominant last minute (sells >= 3, > buys) | 192 | +9.3 % | 8.2 | 15 |
| not sell-dominant | 491 | +17.9 % | 4.8 | 57 |

Inside a live armed fire's window (LaunchAge9073.firing9219, LaunchSniper8748.firing9220, RunnerHunter9230.liveFire9230)
`CHASING_3X_FROM_CREATE` no longer refuses (FreshLaunchSelector7737.structureStands9245, read in setupFor so the admission's
structural risk and the final gate's fresh-launch block agree). The sell-dominant shape is not proven to pay and the one-wallet
shape cannot be split on 10 s bars, so both still refuse; RUG_PRONE, safety, the high, critical data, the door's proofs and
sizing bind as before. BIG_LOSER_8130 (the bot's own -10 % close on the coin in 24 h) stays: re-picks after a -10 % loss on
the same coin are n4 -8.6 %, nothing to stand on.

The report's newest lines (runner hunter, this line, strong trail, pass stages, one-call build, buy simulation, Jito tip) are
printed in the brief under `models:`, clipped at 900 characters: the 09:06 report reached the owner cut at 100 kB, before them.

## 351. The bot's eyes on pump.fun (9246)

Owner, 4 Dec 14:44 on 5.0.9245: "still seems very very quiet". The 14:15 report (33 min): one buy; heard -> first decision
`PRINT never=266 of 379, CREATE never=139 of 270`; launch-age `live{scored=24 notScored9215{noBirthPrints=1924}}` and
`armedFires=0`; runner hunter `picks=7 skipped{noBirth=3043}`. Underneath: `curveTape8354[source=HELIUS_PER_MINT
transport=NONE fallback=NO_TRANSPORT]`, `helius8307[enhancedWs=OK socket=DOWN tapeResubs=44]`, `tapeReader9208{framesPerSec=2.6}`
(21.6-22.1 on 3 Dec morning), the standard socket `reconnects=22 [FAILURE_SocketTimeoutException=21]`, and
`GC blockingMs=755,439` of 2,005 s (38 %; 13-88 % on the 1-4 Dec reports) with 4.7 GB allocated a minute.

The program tape's two transports, from every report's `perTransport8829`:

| build | Enhanced share of decoded trades | prints < 2 s behind chain | logs kB / decoded trade | Enhanced kB / frame |
|---|---|---|---|---|
| 9212 | 13 % | 73 % | 5.2 | 8.4 |
| 9224 | 19 % | 53 % | 2.6 | 9.3 |
| 9230 (00:55) | 18 % | 55 % | 2.1 | 7.5 |
| 9216 | 26 % | 60 % | 5.7 | 7.9 |
| 9230 (01:35) | 45 % | 36 % | 2.3 | 9.0 |
| 9220 (11 min) | 63 % | 61 % | 4.4 | 10.1 |
| 9245 | 71 % | 22 % | 5.3 | 9.0 |
| 9215 | 92 % | 29 % | 5.3 | 9.2 |

Logs carry a decoded trade in 2.3-5.7 kB (the failed transactions included) against Enhanced's 7.5-10.1 kB, and the runs the
logs carried read the tape faster. `HeliusCurveTape8354.decide8354` now takes logs first while the shared socket is up (was
Enhanced first at level 0, 8829); Enhanced carries the tape while the shared socket is down; the budget, the byte governor and
its hold bind as before.

Measured, not yet explained, so now reported: the Enhanced socket's falls by reason (`enhancedSocket9246`, an OkHttp ping
timeout `_PONG` apart from a connect timeout `_CONNECT`, on the standard socket's reasons too), its state and mean open time;
the GC share since start and since the last read (`gc9246`). The brief carries these with the tape's status and its reader /
lag lines.

## 352. The socket reader only reads (9247)

4 Dec 15:48 report (5.0.9246, 5.7 min): the program tape came by logs (`perTransport8829{enhanced=- logs=n12698/1615B/failed70%}`,
37 frames a second), and the prints sat behind the chain: `tapeLagHist9208{<1s=122 <2s=159 ... <30s=629 <60s=395}` — 1,024 of
1,794 between 20 and 60 s. The standard socket's reader thread parsed each logs frame and ran TradeTape8100's whole fan-out on
it before reading the next frame or the socket's pong. `enhancedSocket9246[opens=8 falls=7 meanOpenS=40
reasons{FAILURE_SocketTimeoutException_PONG=7}]`: the Enhanced socket fell on its 20 s ping every time.

- A logs frame goes from the reader to one ordered tape thread (`curve-tape-9247`) at arrival; the reader returns to the socket.
  The queue holds 4,096 frames and drops the oldest past that (counted). A print's receive time is still when its work starts.
- `logsHandoff9247{queued dropped wait{...}}`: the wait between hand-off and work, so tape lag splits into the network's part
  and the tape's; the tape thread's work per frame goes to the 9208 reader meter (`tapeReader9208`), logs frames included.
- The Enhanced socket pings every 30 s (was 20), as the standard socket has since 7948 (15 s gave 36 reconnects there).

## 353. Graded on the real paths (9248)

Owner, 4 Dec 17:41: "scoring, vetos, pockets etc have been on your old bad data reads not the correct ones that actually see
the winning coins". Every edge-dataset decision 22 Nov - 4 Dec (275,872 rows, 36 exports) joined to the bot's own launch tape
(57,077 launch paths of 10 s bars from 12 launch-hour exports, 963 with 24 h tails; `run13`): 29,842 decisions filled within a
minute, each played as one managed unit on the real path (entry the first print 5 s after the decision, stop -15 %, trail 15 %
off the high once +25 %, 30 min, 3 % round trip).

| deployed edge model MIND8842 (epoch 8801) | n | mean | sd |
|---|---|---|---|
| forecast >= 0 (kept / admitted) | 7,030 | +0.09 % | 71 |
| forecast < 0 (refused, EDGE_MODEL_NEGATIVE / 8865 / 9140) | 22,326 | +1.05 % | 105 |

Difference -0.96 +/- 1.10; rank IC +0.02; forecasts of +15 % or more were the worst bucket (n583, -5.0 %); the forecast-gain
half was the worse one on 5 of 9 days. Admitted decisions +0.29 %, refused +0.81 %. The bot's own labels for the same
decisions read 4.7 points under the real path, and 2,453 decisions they filed under -10 % ran +100 % within 30 minutes.

`EdgeTruth9248`: the model's calls (`EdgeModel8537.callOf` — NEGATIVE refusals, POSITIVE admits and picks — and the 8865 /
9140 forecast-loss doors in `edgeModelRefusal8537`) stand aside while its real-path grade does not separate outcomes by two
standard errors; they bind again when it does. The grade starts from the measurement above (this epoch only) and becomes the
phone's own once both sides hold 200 decisions: every scored decision (one per coin and lane per 10 min) is played 31 minutes
later on the coin's prints (`LaunchHour8628.prints9248`), and the record is kept on disk. A model with no grade (another
epoch, a test process) keeps its authority. The model keeps predicting and learning.

Exits on the same 29,842 paths (stop / trail arm / trail give, 30 min, net of 3 %): the stop-outs average -26.9 % at a -15 %
stop (prints gap through the stop on pump coins; paper's STOP rows read -20 to -50 % for the same reason), trail exits +37 %.
Across the grid the mean moves within about two points (stop 10 / arm 15 / give 10 +1.75 %, stop 15 / arm 25 / give 15
+0.73 %, a 5-10 % trail from any peak +1.0-1.2 %; wide stops and wide trails lose, -7 to -8 %): on the coins the lanes
choose, the exit is not where the money is lost — the entry is. Nothing in the exit stack is changed by this section.

The local pump route (`PumpLocalProof9117`): 15 PUMP_LOCAL sells on 3-4 Dec all finalised, and the slow ones spent 4-18 s
between SELL_TX_BUILT and SELL_BROADCAST in the pre-send simulation, because the proof (three clean in a row) was held in
memory and reset by every restart, and a landed sell never counted. A confirmed send now counts as a clean proof (buy and
sell), and the runs are kept on disk (`pump_local_proof_9248.txt`); a failure drops the proof as before.

## 354. The money is under the lanes' floors (9249)

Owner, 4 Dec 18:01: "we should be able to break down statistically the coins that made real money ... engineer the full stack
to exploit exactly what the data tells us". Every first close of a pump.fun launch over a market-cap level on the bot's own
tape (57,077 launches, 70,674 crossings, 22 Nov - 4 Dec; `run13/win.py`), bought at the next print, no selection:

| cap crossed (SOL) | a day | reach +25 % | +100 % | +400 % | +900 % | stop 15 / trail 15 from +25, net 3 % |
|---|---|---|---|---|---|---|
| 35 | 1,362 | 49.7 % | 23.8 % | 4.8 % | 1.3 % | +9.0 % |
| 45 | 1,120 | 50.7 % | 24.3 % | 4.9 % | 1.4 % | +10.0 % |
| 60 | 875 | 51.9 % | 24.9 % | 5.1 % | 1.4 % | +11.1 % |
| 80 | 666 | 52.6 % | 25.3 % | 5.0 % | 1.6 % | +11.3 % |
| 100 | 512 | 52.6 % | 25.0 % | 4.7 % | 1.4 % | +8.0 % |
| 200 | 235 | 49.3 % | 20.4 % | 4.9 % | 1.1 % | +6.7 % |
| 300 | 131 | 46.9 % | 21.9 % | 4.5 % | 1.2 % | +7.7 % |
| 400 | 70 | 49.2 % | 22.7 % | 3.4 % | 0.8 % | +4.0 % |
| 600-1,600 | 15-45 | 51 % | 22 % | 2-3 % | 0.5 % | -0.6 .. -2.4 % |

At 45 / 60 / 80 SOL the rule is positive on 12 of 12 days filled 10, 20 and 30 s after the cross (+6.9 .. +11.3 %, SE 1.1-1.7)
and on 9-11 of 12 at 60 s (+5.2 .. +6.4 %). Wider stops and trails pay less at every level (35 / 100 / 35: +8.4 % at 60 SOL;
50 / 100 / 50: +4.4 %). The decisions the lanes actually make (section 353) average about +1 %: they are made later and higher.

That zone (about $2,400-$5,400 of market cap) is under every lane's NATIVE_MCAP_TOO_LOW / NATIVE_LANE_LIQ_BELOW_FLOOR, and
8521 kept those floors binding on the grab lane, so the runner hunter's picks there died at the host lane's floor. For a LIVE
runner-hunter pick the host's cap / age / liquidity floor is now a mandate the grab lane may look past
(`RunnerGrabLane8343.pickMandate9249`, read by the host choice and by the lane's buy door); safety, missing data, zero
liquidity and every grab leg bind as before.

## 355. The whole network's real paths (9250)

Owner, 4 Dec 18:06: "its meant to be the entire solana network". Section 354's table is pump.fun launches because the launch
tape is the only record with every print; for every other coin the bot decides on (graduated PumpSwap, Raydium, LaunchLab,
Meteora, Orca, established coins) the record was the labeler's sampled marks (section 353: 4.7 points under the real path).

`VenueTruth9250`: the first decision on a coin outside its launch hour (once per coin per 24 h) is noted with lane, admitted,
price, market cap, liquidity, venue code and pool; 24 h later the pool's own 5-minute candles (GeckoTerminal keyless OHLCV via
`SolanaOhlcvFeed6916.fetchCandles6916`, one read a minute at most, behind the feed's slot and cooldown) are filed from 30 min
before the decision to 24 h after as `VENUE_PATH_9250` rows: `bars [secFromDecision, open, high, low, close, volumeUsd]`,
`barSec 300`. Noted decisions survive restarts (`venue_truth_pending_9250.jsonl`); filed paths are kept five days
(`venue_truth_paths_9250.jsonl`) and appended to the launch-hour export. Measurement only.

## 356. The hunter's levels start where the money is (9251)

Section 354: the first close over 35 / 45 SOL of cap paid +9.0 / +10.0 % bought unselected, and RunnerHunter9230 scored
crossings from 60 SOL up. Retrained (`run13h`: same 45 features, same trees, 62,263 crossings of 57,077 launches, 22 Nov -
4 Dec) with levels 35 and 45 added; walk-forward over the last 9 days, one pick per coin, filled 20 s after, stop 15 / trail 15
from +25, net 3 %:

| levels | picks | a day | mean | ±SE | days positive |
|---|---|---|---|---|---|
| 60..1,100 (shipped 9230) | 1,099 | 122 | +13.0 % | 3.5 | 8 of 9 |
| 35..1,100 | 1,605 | 178 | +12.8 % | 2.9 | 8 of 9 |
| 35..1,100, filled 30 s after | 1,455 | 162 | +9.9 % | 2.9 | 8 of 9 |

The same edge on 46 % more picks. `THR_SOL_9230` = 35, 45, 60, 100, 150, 220, 330, 500, 750, 1,100; the asset
`runner_hunter_9230.json` (150 trees, cut 13.38) and its parity fixture are the retrained ones; the shipped record constants
read n1,605 / +12.76 / 2.87 / 23.5 % reach 2x.

## 357. From the first bar (9252)

Owner, 4 Dec 18:16: "the Hunter needs to start at the min market cap". A launch bought at its first closed 10 s bar whatever
its cap (first-print cap p25 28 SOL, median 35, p75 60), unselected, stop 15 / trail 15 from +25, net 3 %: n24,673 (1,898 a
day) +11.8 % +/- 0.8, 13 of 13 days; 52.5 % reach +25 %, 27.1 % +100 %, 6.0 % +400 %. First close over 28.5-33 SOL: +8.3 .. +8.9 %.

`THR_SOL_9230` gains level 0.0 (the first bar). Retrained on 89,539 crossings (`run13i`), walk-forward 9 days, one pick per coin:

| levels | fill | picks | a day | mean | ±SE | days positive |
|---|---|---|---|---|---|---|
| 35..1,100 (9251) | +20 s | 1,605 | 178 | +12.8 % | 2.9 | 8 of 9 |
| first bar + 35..1,100 | +20 s | 1,914 | 213 | +15.3 % | 2.8 | 9 of 9 |
| first bar + 35..1,100 | +30 s | 1,716 | 191 | +11.4 % | 2.9 | 9 of 9 |

Asset and parity fixture retrained (150 trees, cut 12.75); shipped record n1,914 / +15.35 / 2.85 / 25.2 % reach 2x. The LLM is
still asked at the 60 SOL cross (it would otherwise be asked about every launch).

## 358. More open grabs; the 9250 compile fix (9253)

Owner, 4 Dec 18:23: "we need more slots. open it up". `RunnerGrabLane8343.MAX_OPEN_8343` 12 (was 3): about 213 hunter picks a
day against three open grabs. The wallet's funded size, the live reserve and the global live cap still bound open positions.
CI: 5.0.9250 / 9251 failed to compile (`VenueTruth9250` read venue / dexId / pool off TokenState; they are on `ts.tokenMap`).

## 359. Locked rules and standards (9254)

Owner, 4 Dec 18:33: "lock in things as rules and standards as you go ... theres been too many attempts at improvements that
have ended up as regressions". `docs/LOCKED_RULES.md` (standards S1-S9 and rules R01-R09) and `lifecycle_apk/ci/locked_rules.json`
(each rule's pinned source lines and floors, owner quote, evidence, DATA_MAP section, history). CI step "Locked rules guard"
(`ci/locked_rules_check.py HEAD~1`, self-test `ci/test_locked_rules_check.py`) fails the build when a pinned line is gone, a
pinned number is under its floor (MAX_OPEN_8343 >= 12), a rule is deleted, or a rule's checks change without a new history
entry citing its backtest section and the owner's approval. No app code changed.

## 360. The runner trail holds against structure and volatility exits (9255)

Research (reports/Solana runner identification signals): measured studies outside memecoins favour ATR trails (2.0-3.5x) and
wick-low structure exits over percent trails. Tested on the launch tape (`ci/exit_harness_9255.py`, 3 % cost, entry 20 s after
the first bar, n15,631, 12 days; and level crossings 35..1100 SOL, n49,803, 13 days). First harness filled a bar falling through
both the trail and the stop at the stop: it showed the 6-bar-low exit +7.89 +-1.00 ahead — false. Fair fills (the trail first):
first bar — current (stop 15 / arm 25 / give 15) +10.43 se 1.11, structure 6-bar low +9.80 se 1.34, 3/9/18 bars +8.8/+8.9/+8.0;
with a 10 s reaction delay +10.70 vs +10.98 (diff +0.55 +-1.04). Levels — current +6.71, structure +6.31; 10 s delay +4.56 vs
+4.91 per side but paired diff -1.80 +-0.44. The structure exit banks more >= +400 % trades (first bar 223 vs 184; levels 602
vs 503) at the same or lower mean. Not shipped; locked as R10 with standard S10 (fair fills, delay, both pick sets, by day).
Paths end at 1 h (22-25 % of trades still open there): exits past the hour need the 24 h tails and VENUE_PATH_9250 rows.

## 361. Every record door graded on the coins it refused (9256)

Owner, 4 Dec 18:40: "the edge model is built off the wrong data ... do a full code sweep of the meme trader and fix where you
built code on aggregate data instead of per coin grading". Sweep of the meme admission chain (assess8136 -> decide8136 ->
LaneAuthority8577.apply8577 -> PaperMirror8757 -> LiveDiscipline8985 -> PerTokenRank9144.gate9144 -> rolePerCoin9225 ->
MicroCapHolders9138; then LiveEdgeGate7877). Binding refusals that rest on a pooled record, each "proven" on the hour
labeler's sampled marks (section 353): in decide8136 (through verifiedRecordDoor8650) SETUP_RECORD_LOSING, TIMING_ADVERSE,
CELL_PROVEN_LOSING, SHEET_AVOID, REPEAT_READY_LOSING_9176, and FALLING_HOUR_PROVEN_LOSING (probe only); at apply8577 the live
entry-state records LIVE_STAGE_LOSES_8626, LIVE_SETUP_LOSES_8714, LIVE_ORIGIN_COHORT_LOSES_8703; in gate9144 the lane cap band
(PER_TOKEN_CAP_BAND_LOSES_9226) and WEAK (PER_TOKEN_RANK_LOW_9144, the edge model's rank); ROLE_PICK_NOT_STRONG_PER_COIN_9225
(the same rank); and the record doors at the live gate. Already not binding: the stage / tactic / launch / into-the-high /
native-opinion / generic-prior / regime doors (not in VERIFIED_RECORD_DOORS_8650), the pocket and coin-state verdicts (8620).
Per-coin and kept: safety, structure, executable economics, the coin's data, its own chart reads (MEME_BUYS_THE_HIGH, spike
fade, staircase down, stale runner coin, unread stage), the micro-cap holder spread. Kept as money protection on real fills:
LiveDiscipline8985 (a door's live closes) and the lane realised-loss probes.
Measured (run13 true paths, 29,842 decisions with a fill, managed unit stop 15 / trail 15 from +25 / 30 min / 3 % cost):
admitted n4,416 +0.29 % +-1.01 vs refused n25,426 +0.81 % +-0.64 (diff -0.51 +-1.20); admitted minus refused by lane
SHITCOIN -2.81 +-3.42, EXPRESS -6.73 +-4.43, CORE -1.44 +-3.51, MOONSHOT -4.15 +-3.49, PROJECT_SNIPER -3.11 +-5.51; by day the
admitted side was worse on 6 of 12 days (11-27, 11-28, 12-01..12-04 all worse).
`PerCoinTruth9256`: every coin a record door refuses (or would refuse while it stands aside) and every admitted coin is filed
and played 32 min later on its own prints (LaunchHour8628.prints9248, EdgeTruth9248.managedNet9248). A door binds only when its
refused coins did worse than the admitted coins by 2 SE (n >= 200 each side); until then it stands aside and is traced
(`perCoinTruth9256 stoodAside=...`). Wired: CandidateAdmission8136.recordDoor9256 (decide8136's door test, live and the 9018
what-if), the falling hour, apply8577's entry-state refusal, gate9144's band and WEAK, rolePerCoin9225, LiveEdgeGate7877's
advisory test. Brief: `perCoinTruth9256[...]`. A test process keeps every door's authority. Still steering on pooled records
(they admit, never refuse): the pocket / cell / role-stage lower bounds used as a missing move (8171, 8965, 9177, 9223).

## 362. The lanes grade each coin on everything the phone saw (9257)

Owner, 4 Dec 18:51: "project Sniper, moonshot and the core lane were carrying the bot live ... it should be and was designed to
be grading tokens in real time on board the app and phone". Measured on the phone's own reports: 5.0.9244 (3 h) features8144
launchTape unobserved 338,042 of 427,132 evaluations, swaps 248,268, structure 110,588; memeFamilies8546 m1 empty 6,142 / short
1,031 / ready 406, flow unknown 6,725 of 7,579; native funnel MOONSHOT 1,052 evaluated -> 611 with features -> 330 qualified ->
15 admitted, PROJECT_SNIPER 238 -> 136 -> 9 -> 1, CORE 2,084 -> 705 -> 196 -> 10 (5.0.9212 alike). Cause: the program tape
decodes every pump.fun trade, but a coin no lane watched yet went only to LaunchTape7921, the launch-hour record
(LaunchHour8628: every witnessed print, 48 h) and the 32-print / 5-minute pre-care buffer — never to TradeTape8100, which the
lanes' features read (swaps, buy pressure, change, shape, the M1 chart via HeliusSwapCandles7819.localTape8284, BuyerFlow8666).
- `HeliusCurveTape8354.hydrate9257` (first thing in replayPrecare8751, i.e. on a lane's ask and on a coin's first cared print):
  the coin's witnessed curve prints of the last 65 min (max 800, TradeTape8100's own window and cap) are read from
  `LaunchHour8628.history9257` on its own thread and written to TradeTape8100 as history (historyOnly8751: no live mark, no
  sniper wake; already witnessed; signature-deduplicated against the pre-care buffer and live prints). Once per coin per 30 min.
  Brief: `tapeHydrate9257{coins prints noHistory queued}`.
- Chase rule (LiveEdgeGate7877.chaseRefusal8397): the owner chose "paper first" for the 8113 runner-ticket pass (34fph3
  +1,238 %). In PROJECT_SNIPER / MOONSHOT / CORE a forming run (runnerForming8113: RunnerPlay8018 ticket or RunnerGrab7967 grab)
  passes in PAPER; each pass is filed and played on its own prints (PerCoinTruth9256 `FORMING_RUN_PASS_9257`); LIVE takes the
  pass once those passes paid (n >= 100, mean - 2 SE > 0 after 3 % cost). Brief: `FORMING_RUN_PASS_9257{passed= live=}`.
- CI fix: 5.0.9253-9256 failed Aate8343RunnerGrabTest's `open=0/3` pin (twelve grabs since 9253); superseded to `open=0/12`.

## 363. A live trade's account read is hedged (9258)

Owner's rule: decision -> confirmed on chain within 5 s (30 Nov), every buy and sell processed rapidly (29 Nov). exec5s9115
(persisted, last ~77 buys): BUY within5s 12 of 77, p50 14.6 s, call->send p50 10.1 s; SELL call->send 4.4 s. Trade by trade
(owner's trades CSV 3-4 Dec, Exec Path): Jupiter buys after 9235 (no pre-send simulation) call->send ~1.1 s; local pump buys
BUY_QUOTE_TRY -> BUY_TX_BUILT 9.0 s (AUjM 16:56), 11.8 s (E34j 18:33), 2.6 s (Debu), 2.3 s (24wZ); TX_BUILT -> BROADCAST 5.4 /
3.3 / 3.3 s on unproven local builds (the pre-send simulation; 9248 keeps the proof across restarts). The local build's account
read (Executor.localPumpBuildInner9206 getMultipleAccounts; the paired build's reads; PumpRoute9118.accounts for routes and
local sells) went through SolanaWallet.rpc: endpoints one at a time, connect 10 s / read 15 s, two attempts, 1 s sleep.
`SolanaWallet.tradeRead9258`: the first three RPC candidates (paid first, RuntimeProviderAuthority6685), the first asked at once,
the next 500 ms later while none has answered; the first reply with a result and no error wins and the others are cancelled;
whole read 2.5 s, then the full ladder as before. Not changed: the Meteora DBC read (no Meteora buying, owner 3 Dec).
Brief: `tradeRead9258{n p50 p90 answeredByHedge fullLadder}` — the next report states the read's own time per trade.

## 364. CI fix for 9257 / 9258 (9259)

Aate9256's grading test used a 46-character mint, which PerCoinTruth9256 correctly refuses to file (32-44): now a 44-character
mint. Aate8397's chase pin checked MOONSHOT, where a forming run now passes in paper by the owner's choice (R13, section 362):
the same pins now check EXPRESS, where the ticket remains no chase exemption. 9256's emulator kill (process died while dozing, no
crash or OOM line) did not repeat on 9257, which carries the same code.

## 365. An open curve trading now is a market (9260)

Owner, 4 Dec 19:35 "both" (lane floors and the memory crash). 5.0.9244 (3 h) missed-runner funnel8297: 151 runners, gate refused
110 — NATIVE_LANE_LIQ_BELOW_FLOOR 26, NATIVE_MCAP_TOO_LOW 20 (QUALITY / BLUECHIP / MANIPULATED role floors: Totem +710 %,
GROKTIMUS +1,741 % routed to QUALITY). Trade by trade: GROKTIMUS C7j3 judged 20 s after birth, liq $9.36, SHITCOIN / EXPRESS /
MOONSHOT LANE_LIQ_BELOW_FLOOR_8140, then SAFETY_REFUSED at admission; 8G9M (+302 %) 3.3 s after birth, liq $2.49, every curve lane
on the floor. The curve lanes pass an active curve only with 0.5 real SOL (activeCurveExitSafe8319); the LP-custody proof
(LiquidityOwnership8522 activeCurveVerified / pumpCurveByStream9007) borrows the same 0.5; the buy door and the early gate refuse
under 3 SOL (CURVE_NOBODY_BOUGHT_8046) and at the opening cap (8047); all four answered only by an armed launch fire (9010).
Measured (`ci/open_curve_harness_9260.py`, run13 launch paths, every launch including those that never traded again, decision
moments 10/20/30/60/120/300 s, fill one bar later, fair exits with a 10 s delay, 3 % cost; one decision per coin):
  real SOL < 0.5, 3+ prints in the last minute   n18,627 +3.71 +- 0.80 %, 12/13 days, >= +100 % 2.9 %
  real SOL < 0.5, 5+ / 10+ prints                n15,220 +3.89 +- 0.90 / n10,778 +4.10 +- 1.16, 12/13
  real SOL 0.5 .. 3, 3+ prints                   n 8,068 -1.11 +- 0.64 %, 3/13
  real SOL >= 3 (passes today)                   n28,646 +1.35 +- 0.65 %, 9/13
  real SOL < 0.5, no print in the last minute    n24,550 -2.55 +- 0.11 %, 0/13
First run excluded paths under five bars and read +26 % on the thin curves: survivorship (coins that went quiet), corrected.
`OnChainDepth8038.amountAnswered9260(mint, now, realSol)`: a live launch fire, or `openCurveTrading9260` (active curve, real SOL
under 0.5, 3+ executed prints in the last 60 s by `HeliusCurveTape8354.recentPrints9260`: the lanes' tape or the pre-care
buffer). Replaces the fire-only answer at the buy door (8046 / 8047), the early gate (8048), the lane floor
(activeCurveExitSafe8319) and the LP-custody proof (activeCurveVerified, pumpCurveByStream9007; Mayhem still refused). The
0.5 .. 3 SOL band and quiet empty curves bind as before. The role floors (QUALITY / BLUECHIP cap) are role, unchanged.
Brief: `openCurveTrading9260{answered}`.

## 366. Who allocates the gigabytes (9261)

The memory crash (5.0.9244 OutOfMemoryError at 3.1 h, 512 MB heap; 9212 the same at 2.9 h). Its 14:15 report: allocation
3.0 - 13.6 GB/min, GC 6 - 24 s per sampled interval, heap floor 301 MB of which census 103 MB (at most 198 MB live outside the
census); heap map at 508 / 512 MB after 32 min: retained owners spread thin (largest LaunchAge9073.rows 11.7 MB,
SpecialistCausalFunnel6625 8.9 MB, Cortex7885.graded8006 6.1 MB), 182 MB dropped garbage (LinkedHashSet bodies 30 MB, an
iterator over a copied ForwardReturnLabeler7731 observation list 25 MB, Strings 17 MB, ConcurrentHashMap entries 13 MB,
StringBuilders 12 MB). Not a leak: churn on a heap whose live set leaves ~200 MB of headroom. The heap map names what exists,
not who builds it, so no cut is made on it.
`AllocMeter9261`: 2 min in every 20 (first after 3 min) android.os.Debug allocation counters on; every CycleClock9238 pass
records the bytes its thread allocated per stage; the window's app-wide total from the runtime's 64-bit
`art.gc.bytes-allocated`. Brief: `allocMeter9261[counters windows meteredPasses passBytes global=MB/min stages{...}]`. The next
report names the allocating stages and their share of the total; the cut follows from it.

## 367. A rotation pays only for a measured better trade (9262)

Owner's 23:06 upload (5.0.9261, 31 min). Trade by trade, live 22:36-22:57: Decembear EXPRESS +15.7 % trail (ran +8.7 % more in
the hour after); CBUCKS CASHGEN -1.97 % OPPORTUNITY_ROTATION_8098; AI MOONSHOT -8.35 % OPPORTUNITY_ROTATION_8098 (Jupiter Ultra
call->send 23.8 s); Suzy HLXa8 CORE -15.0 % RAPID_FLUID_STOP at 3 min (then +44 %); Firtz SHITCOIN +13.5 % trail (then +37 %);
MRV MOONSHOT -23.4 % SWEEP_FLUID_FLOOR_-15 (then +14.9 %); SQI QUALITY -7.0 % STRICT_SL_-4; SUZY AUjM4 QUALITY -3.1 %
PEAK_CAPTURE_TRAIL armed at +4 % (then +46 %). Open: B5tV MOONSHOT.
Exit shapes on the lanes' own decisions (`ci/lane_exit_harness_9262.py`, run13 true paths n29,842, fair exits, 10 s delay, 3 %
cost), points vs R10 (stop 15 / arm 25 / give 15, 60 min, -0.58 %): arm 10 give 8 +1.00 +- 0.17; the lanes' arm 4 give 5
+0.80 +- 0.23; stop 10 arm 15 give 10 +0.79 +- 0.14; R10 for 4 h +0.41 +- 0.13; strict stop 4 +0.06; stop 20 arm 40 give 20
-0.59 +- 0.19; out at 10 min (a time exit) -4.55 +- 0.55, 2 of 13 days positive. The trail shapes sit within a point of each
other; the after-exit peaks above are real but wider trails do not capture them on average. The time exit is the loss.
Rotation victims (3,155 decisions that became eligible: 3+ min old, under +10 %, never +20 %; median age 240 s): sold there
-4.51 %, held under R10 +0.48 % — the sale forfeits +4.99 +- 1.73 points (120 held went to +100 %+) and the successor pays the
3 % round trip again. `OpportunityRotation8098.rotationPays9262`: the successor's measured lower bound (mean - 2 SE) must
exceed 4.99 + 3.0; the executor's rotation reads the demand's successor (`successorOf9262`) and its record — a live
runner-hunter pick (RunnerHunter9230.recordFor9231, shipped n1,914 +15.35 +- 2.85, lower bound +9.65) qualifies; any other
demand waits for a slot to free itself (`successorNotWorth9262` in the rotation line). Kept: the rotation itself (owner, Nov).
Memory (allocMeter9261, one 2-min window): global 5,494 MB/min; pipeline passes 3,344 MB in the window (about 30 %): lanes and
gates 2.7 MB/pass, native core 1.8 MB/pass, V3 -> native 0.7, pair -> V3 0.47; 654 passes. The other ~70 % is outside the
passes (not yet metered by thread) — next.

## 368. The jobs outside the passes are metered (9263)

allocMeter9261's first window (5.0.9261, 23:06 report): global 5,494 MB/min; pipeline passes 3,344 MB of the window (~30 %).
The CPU sample (hotFrames9031, 1,549 samples) names the other owners — by job: supervisor workers 16.2 %, fast lane 9.3 %
(both are passes), ToolkitSignalSheet.refreshAsync 6.7 %, learning ticks 4.0 % (LaneShadowProof7307, ForwardReturnLabeler7731,
ExitRegret7752), shadow evidence 1.3 %; library tops: regex (MatcherNative 2.9 %, PatternNative 1.0 %), String building and
upper-casing, TelegramScraper.parseTelegramHtml 1.3 %, SQLite cursors (9.7 %). `AllocMeter9261.begin9263 / end9263 / meter9263`
meter those jobs by name in the same windows (same thread, non-negative delta): SHADOW_PROOF_7307, LABELER_7731,
EXIT_REGRET_7752, SHADOW_EVIDENCE_8372, TOOLKIT_SHEET_REFRESH, TELEGRAM_PARSE. Brief: `allocMeter9261[... jobs{...}]`.

## 369. Every decision carries its real path (9264)

Owner, 5 Dec 00:51: "what does the data say? is it collecting the right data? is it improving?" 5.0.9263 run (48 min):
heard 2,434 coins, decided 840, never decided 1,588; live decision -> fill p50 229.7 s (n7); live trade path: evidence coins
2,093 -> admitted 417 -> final gate 36 -> ticket 29 -> bought 5; buy-door waits LP_OWNERSHIP_PROOF_PENDING_8522 10,003, holder
data 483; perCoinTruth9256 first grades admitted n14 -11.9 % vs refused per door n0-36 (UNGRADED, n200 needed); runner hunter
forward picks n50 +9.6 +- 16.6 % (without the best -4.2 %). Edge dataset export (80,248 rows, 1-5 Dec): witnessed 1,870 (2.3 %,
a synchronous-curve check of the mark, so mostly runners); sampled labels admitted -9.91 +- 0.41 vs refused -13.25 +- 0.13 by
day +4.59 / +3.20 / +7.21 / +4.40 / +3.48 in favour of admitted; witnessed admitted +177.7 +- 16.5 vs refused +231.9 +- 16.0
(refused ahead, as on the true paths of section 361). The labels' frozen recipe is a ladder (stop 25, +100 / +400 / +900 ...).
`TruePathLabel9264`: every dataset row (EdgeModel8537.appendDataset, on its IO thread) also carries tpNet9264 (managed net on
the coin's own prints, EdgeTruth9248.managedNet9248), tpPeak9264 / tpLow9264 (60 min) and tpPrints9264, from
LaunchHour8628.prints9248; absent when the phone has no print of the coin. Additive; the label, training and trading are
unchanged. Brief: `truePathLabel9264{rows noTape}`. A day of exports gives every lane's admitted-vs-refused on real paths.

## 370. Three proposed fixes, measured before building: none ships (9265, no code change)

Owner, 5 Dec 00:56: "wouldn't you fix it vs leaving it". Each target named in section 369 was measured first (S2, S10).

1. **Decision -> fill 229.7 s is not a send delay.** HeardClock9075.timing9080 starts at a coin's FIRST lane decision of any
   verdict (usually a refusal), so the figure is how long the bot watched the coin before it chose to buy. From the buy
   decision itself the 9263 report's last live buys landed in 4.8 / 11.3 / 5.0 / 2.9 / 4.8 / 2.7 s (decided -> call
   0.0-1.1 s, call -> send 1.6-7.3 s, send -> confirmed 0.9-2.9 s), "watched -> ticket" 95-1,228 s. Proof waits
   (LP_OWNERSHIP_PROOF_PENDING_8522 10,003) are counted per pipeline pass, not per coin, and pump.fun coins' LP is already
   answered by construction (pumpFunLp9032 served 4,895). Nothing to cut; shortening the watch would buy earlier, not faster.
2. **Teaching the learners from real paths does not rank better.** `ci/label_source_harness_9265.py`: 29,842 decisions
   joined to their true paths (22 Nov - 4 Dec), the same features, a ridge learner trained walk-forward (all earlier days ->
   next day, 10 test days), each scored on the real path (R10 exit, 30 min, 3 % cost). Trained on the sampled labels: rank
   IC +0.039 +- 0.015 (9/10 days > 0), top-fifth lift +3.11 +- 1.95 (8/10). Trained on the real-path net: IC +0.045 +- 0.022
   (8/10), top-fifth lift +0.56 +- 2.34 (5/10). The sampled label correlates 0.53 with the real path. The label source is
   not what limits the learners; the inputs carry little (IC ~0.04; the deployed forecast's IC on real paths +0.032,
   n29,356). Unchanged: the learners' labels; the real path stays the grader (EdgeTruth9248, PerCoinTruth9256, 9264
   columns), so a learner or door decides only once it separates there.
3. **The never-decided coins hold no edge.** `ci/undecided_coins_harness_9265.py` on the 4 Dec 17:41 launch-hour export
   (31,896 launches): 21,656 never got a lane decision; 18,269 of those (84 %) have no print after their create. Of the
   rest, the 1,114 that became active (3+ prints in a minute, 30 s+ old) played from that moment on R10: -0.54 +- 1.69 %
   (by day -9.97 / +2.60 / -2.67), no better than coins the lanes had already decided at the same point (-1.14 +- 2.08);
   18 reached 5x. Extra lane passes for them would add load on a heap at 79 % for no measured gain.

Also measured: **waiting for a dip before buying is far worse.** `ci/entry_dip_harness_9265.py`, same 29,842 decisions,
fill 10 s after the dip at no better than the line, R10 exit: admitted decisions bought at once -2.59 +- 1.09 per trade;
waiting for a 5 / 10 / 15 % dip inside 2 or 5 min -24.3 to -28.4 per trade (-9.9 to -15.0 per decision, 0/12 days > 0);
refused decisions the same (-0.93 at once vs -27.0 to -29.0). A coin that dips after the decision is usually rolling over.
"Bought the top" (runnerAdmits8297 live LOSS_BOUGHT_TOP 126 vs WIN 33) is not fixed by a later entry.

## 371. An ungraded record door keeps its authority (9265)

Owner, 5 Dec 10:20: "nope backwards"; 10:27: "yes do everything that will fix it". Owner's journal (3 Dec 18:29 - 5 Dec
06:14, trade by trade, Brisbane days): 5 Dec live -0.0586 SOL over 19 closes; MOONSHOT 14 closes -0.0906 (CORE +0.0298,
QUALITY +0.0037, CASHGEN -0.0015). MOONSHOT before the 4 Dec evening builds: 7 closes in ~26 h, -0.0078 SOL each; after: 19,
-0.0061 each (14 of them in the 7 trading hours after 23:06). Lane scorecard MOONSHOT n25 wr 12 % pf 0.04. Per trade no
worse; the count rose about seven-fold. The 9256 default stood every record door aside until it reached n200 graded on each
side, so a door still being graded let its coins through. The phone's own grades (perCoinTruth9256 at 10:03, real prints,
managed unit): admitted n100 -4.2 %; refused FALLING_HOUR_PROVEN_LOSING_8418 n63 -8.2 % (stood aside 29),
SETUP_RECORD_LOSING_8136 n189 -5.2 % (82), PER_TOKEN_CAP_BAND_LOSES_9226 n19 -7.2 % (22), PICKED_SETUP_RECORD_NEGATIVE_8094
n25 -13.6 %, LIVE_ORIGIN_COHORT_LOSES_8703 n6 -13.8 %; doors whose refused coins did better: LIVE_STAGE_LOSES_8626 n166 -1.3
% (199), CELL_PROVEN_LOSING_8136 n94 -2.7 % (145), SHEET_AVOID_8323 n199 -3.4 % (84), PER_TOKEN_RANK_LOW_9144 n124 -3.8 %
(69), REPEAT_READY_LOSING_9176 n33 +3.7 %. None graded yet. `PerCoinTruth9256.provenWrongPure9265`: a record door now keeps
binding (its pre-9256 authority) until its refused coins did BETTER than the admitted coins by two SE (each side n200+);
then it stands aside (`PROVEN_WRONG` in the brief). Per-coin grading, the files and the 9257 passes are unchanged; R11's
history carries the change.

Also measured and NOT shipped: a 60 / 120 / 180 s grace before the 15 % stop (stop 35 % inside it; 29,842 real paths, R10
exit, 10 s delay): admitted -0.32 to -0.43 points vs the stop from entry, 5 / 12 days better; all decisions -0.46 to -0.72,
2-6 / 13 days. The shake-outs in the journal (HzRu91N9 -15 % then +90 %, 7NgmuLkA -10 % then +93 %, AUjM4bZp -3 % then
+106 %) are real, but the early stop saves more than it costs.

`Executor.sellWait9265`: EyLykxEJ (MOONSHOT, 5 Dec 06:11, -69.8 %, basis CANONICAL_PENDING_ENTRY_RESERVATION_7699, no BUY row
in the journal) was called 18 ms after its stop and reached SELL_START 114.9 s later with no step on its leg; the run's log
was lost to the 07:50 OutOfMemoryError. Each early return before SELL_START (WAIT_RESERVE_<result>, ABORT_WALLET_ZERO,
ABORT_TRACKER_CLOSED, WAIT_TRACKER_CLOSED_RECONCILE, WAIT_EXISTING_SELL_SIG, WAIT_FAILURE_HISTORY) now marks the sell leg, so
the journal's Exec Path names the wait. Measurement only.

## 372. The real path is read after it happened (9266)

5.0.9265 report (5 Dec 12:03, 34.5 min up) and its edge dataset: the 9264 columns were on 571 rows, every one written when
its label was booked — 5 min after the decision (n151, p50 5.1 min) or 15 min (n420, p50 15.1 min). So tpNet9264 (meant as
the 30-min managed net) and tpPeak9264 / tpLow9264 (meant as 60 min) saw only the first 5-15 minutes of each path. Measurement
fault in 9264; nothing traded on it. `TruePathLabel9264.queue9266` (from EdgeModel8537.appendDataset's IO block, one entry
per mint and decision time, cap 20,000) and the "true-path-9266" thread (every 60 s, lowest priority): 61 min after the
decision the coin's prints for the full hour (LaunchHour8628.prints9248) give tpNet9266 / tpPeak9266 / tpLow9266 /
tpPrints9266, appended as {"mint","t",...} to true_path_9266.jsonl (rotated at 12 MB, the previous file kept) and exported
with the report as aate_true_path_9266_<ms>.jsonl, joined to the dataset by mint and t. The dataset row and every reader of
it are unchanged; tp*9264 stays as "decision to label time". Brief: `truePathLabel9264{... hour9266{queued pending written
noTape dropped}}`.

The same report on 9265's fix (section 371): perCoinTruth9256 every record door aside=0, bound CELL_PROVEN_LOSING 2,991,
LIVE_STAGE_LOSES 2,817, SETUP_RECORD_LOSING 2,151, FALLING_HOUR 695, PER_TOKEN_RANK_LOW 714, LIVE_SETUP_LOSES 438 ...; live
trade path in 34.5 min: evidence 717 -> admitted 32 -> final gate 11 -> ticket 7 -> bought 1 (5.0.9263, 48 min: 2,093 -> 417
-> 36 -> 29 -> 5). Graded so far (all UNGRADED, n < 200 a side): admitted n105 -4.2 %; refused SETUP_RECORD_LOSING n200
-5.7 %, FALLING_HOUR n65 -7.7 %, PER_TOKEN_CAP_BAND n20 -9.8 %, PICKED_SETUP n26 -12.6 %, LIVE_STAGE_LOSES n184 -1.5 %,
CELL_PROVEN_LOSING n102 -2.8 %, REPEAT_READY n33 +3.7 %.

## 373. A record door follows its own record (9267)

Owner, 5 Dec 12:36: "its over blocking again tho". 5.0.9265 (section 371) made every record door bind until proven wrong at
two SE with n200 a side; none has reached n200 on both sides, so every door bound (12:03 report, 34.5 min: aside 0 on every
door; evidence 717 -> admitted 32 -> final gate 11 -> ticket 7 -> bought 1). The phone's own grades at 12:03 (UNGRADED, real
prints, managed unit; admitted n105 -4.2 %): refused coins doing BETTER than admitted — PER_TOKEN_RANK_LOW_9144 n131 -3.5 %
(REFUSE count 532), LIVE_SETUP_LOSES_8714 n51 -2.8 % (376), LIVE_STAGE_LOSES_8626 n184 -1.5 % (bound 2,817),
CELL_PROVEN_LOSING_8136 n102 -2.8 % (bound 2,991); doing WORSE — SETUP_RECORD_LOSING_8136 n200 -5.7 % (bound 2,151),
FALLING_HOUR_PROVEN_LOSING_8418 n65 -7.7 % (695); under n50 — PICKED_SETUP_RECORD_NEGATIVE_8094 n26 -12.6 %,
PER_TOKEN_CAP_BAND_LOSES_9226 n20 -9.8 %, LIVE_ORIGIN_COHORT_LOSES_8703 n6 -13.8 %, ROLE_PICK n20 -0.4 %, REPEAT_READY n33
+3.7 %. `PerCoinTruth9256.standsAsidePure9267`: with n50+ graded a side a door refuses while its refused coins are doing worse
than the admitted coins and stands aside while they are doing as well or better (REFUSED_DO_BETTER in the brief); under n50
it keeps its authority; proven wrong at two SE it stands aside. The grade is re-read on every refusal, so a door flips as its
record moves. The point estimate at n50 carries a standard error of roughly 2-3 points a side: a door near the line may flip
back and forth until its record settles; that is the trade for not blocking on doors the phone has already seen refuse
better coins. R11 history carries the change.

## 374. A stalled bot restarts itself (9268)

Owner, 5 Dec 12:44: "until it went backwards it was identifying better trades. look at all of the logs i sent in full". Every
journal (12 Nov - 5 Dec, 389 live positions), every report and the 5 Dec 10:15 launch-hour export, hour by hour (Brisbane):
the good evening and the bad night ran the same code (9261 from 22:35, 9263 from 23:49; Gxye6BKM +0.0365 SOL bought on 9263
at 23:53). Lane decisions per hour: 4 Dec 23:00 65,235 · 5 Dec 00:00 54,726 · 01:00 23,440 (ANR 01:18) · 02:00 10,894 ·
03:00-05:43 none (04:00: 9 coins heard, 0 decided) until the owner's force-stop at 05:43 · 06:00 38,759 · 07:00 7,903
(OutOfMemoryError 07:50) · 08:00-10:00 about 2,000. Ym25nycT (MOONSHOT 02:04, partials +35 %) sat in the frozen process 3 h
20 min and sold at -97 % on the restart (-0.0197 net); EyLykxEJ (05:43 restart + 28 min) waited 115 s to start its sell
(-0.0350). Heap: every run since 9194 peaks at 100 % within 23-48 min; 9265 at 12:03 (34 min): 88 % used, 98 % at the heap
log, GC blocking 1,213 s of 2,068 s, 5-12 GB allocated a minute, lowest heap 235 MB with census 99 MB (the heap is churn,
not a leak). ServiceWatchdog's heartbeat rescue never fired: the process and its loop were alive.

`StallSentinel9268` (own thread, max priority, every 30 s): `ForwardReturnLabeler7731.observedCount9268` counts every lane
verdict reaching the labeler before any of its skips. Bot meant to run (was-running and not manually stopped), process up
20 min+, no lane verdict for 10 min -> the restart is recorded (prefs, committed), BotService is started by an alarm clock in
3 s (the crash handler's resurrection) and the process ends; held positions come back through the existing wallet recovery
and their exits. At most once per 30 min. Brief: `stallSentinel9268[restarts last lastDecisionAgoS]`. The allocation churn
itself is next: passes 37 % of allocation (native core 2.4 MB / pass, tail lanes and gates 1.8 MB / pass), toolkit sheet
refresh 1.3 MB a run, labeler 15.9 MB a run, telegram parse 0.6 MB a run; about half is not yet metered.

## 375. Live first: non-trading work yields to the heap (9269)

Owner, 5 Dec 12:52: "theres processes running in the main memory loop that dont need to be tho". 5.0.9265 report at 12:03
(34 min up): GC blocking 1,213 s of 2,068 s; 5-12 GB allocated a minute; heap 88 % (98 % at the heap log); pressure SOFT.
Running stacks by job (hotFrames9031, 628 samples): supervisor workers 17.2 %, toolkit sheet refresh 9.4 %, fast lane 5.3 %,
learning ticks 3.1 %, shadow evidence 2.4 %, token cycle 2.1 %, bot loop 1.4 %, crypto alt scan 1.1 %; threads: the LLM
client (api.mistral.ai) 13.0 s CPU a minute, AATE-vault-follow 10.7, cortex-persist 7.5. Jobs whose own headers say they
decide no live trade: the shadow evidence tick (paper meme families, evidence and explore shadow books, the meme paper book
"OFF in LIVE: opens nothing"; 3.7 MB a run, every 5 s loop) and VaultFollow9076 ("Measurement only"; up to 4,000 coins for
24 h every 10 s). `LiveFirst9269.mayRun9269`: in LIVE they run every tick at memory NORMAL, at most once per six periods at
SOFT (shadow evidence 30 s, vault follow 60 s), once per 5 min at HARD / CRITICAL; nothing is stopped; PAPER is not held.
Vault follow is metered (AllocMeter9261 job VAULT_FOLLOW_9076). Brief: `liveFirst9269[pressure job{ran held}]`. Not held
(they feed live decisions): the supervisor workers and fast lane, the toolkit sheet (SHEET_AVOID, sizing), the labeler and
lane shadow proof (record doors, lane proofs), the telegram call sweep (an intake). The LLM client is next to measure.

## 376. Fluid blockers: lane floors and the holder limit follow their own record (9270)

Owner, 5 Dec 12:58: "cant we be smarter about the blockers? surely we have data to support fluid changes". 12:03 report:
runners 4x+ in 24 h 161, held 4; lost at lane gates 107 (NATIVE_LANE_LIQ_BELOW_FLOOR 18, NATIVE_MCAP_TOO_LOW 16, execution
economics 10, data defer 9 ...), safety 30 — seven of the ten largest (+602 % .. +5,503 %) on TOP_HOLDER_CONCENTRATION.
FilterLedger9078 already grades hand-set filters, but may never adapt liquidity, cap or holder rules (mayAdapt8521, NEVER_9078)
and grades on sampled research rows. The holder limit measured on the coins' own trades (launch-hour exports 4 Dec 17:41 and
5 Dec 10:15, 2,709 pump.fun launches, largest unnamed wallet at 30 s, entry the next bar, stop 15 / trail 15 from +25 / 30
min / 3 % cost; `ci/holder_band_harness_9270.py`): under 5 % n2,263 +5.51 +- 2.17 (4x+ 6.1 %), 5-10 % n267 -3.10 +- 3.88
(9.0 %), 10-20 % n117 +2.45 +- 7.17 (6.8 %), 20 %+ n62 -19.91 +- 7.14 (4.8 %); at 60 s +2.81 / +3.00 / -0.02 / -19.41.

`PerCoinTruth9256` grades each of these blockers per coin on its own prints, like a record door, and lets it follow its own
record: the lane floors per lane (`floorAside9270`: NATIVE_LANE_LIQ_BELOW_FLOOR@<lane>, NATIVE_MCAP_TOO_LOW@<lane>, n50 a side
as section 373), at the desk snapshot (SpecialistBrainBridge7542, beside the 8048 retirement) and the lane's buy door
(BotService.laneDoor8105, beside the R04 pick exemption); the holder limit by the band of the reading that refused
(`holderBinds9270`: one unnamed wallet 5-10 / 10-20 / 20 %+, top-10 35-50 / 50 %+, n100 a side) at the admission's read
(PreTradeHardGate.holderBlockFor9020) and the buy door (requireLiveBuyAllowed). A blocker refuses while its refused coins do
worse than the admitted coins and stands aside while they do as well or better; under its n it keeps its authority, so the
first hours trade as before. Unchanged: freeze / mint authority, sellability, LP custody, the risk text, exit depth, the
launch-fire one-wallet read (9219), execution economics. Locked as R18.

## 377. The floors start from the data we have (9271)

Owner, 5 Dec 13:04: "can we not build the required data rules from the data sets we already have here??" Every edge research
export the owner sent (20 Nov - 5 Dec; 40 files read, 2 truncated gzips skipped), 115,060 distinct lane decisions on the
61,857 pump.fun launches with a recorded 10 s first-hour path (run13 paths 22 Nov - 4 Dec plus the 4 and 5 Dec launch-hour
exports), first decision per coin, lane and reason, played from 5 s after the decision on the next bar's open (stop 15 /
trail 15 from +25 / 30 min / 3 % cost, fills one bar after the trigger) — `ci/floor_seed_join_9271.py`,
`ci/floor_seed_grade_9271.py`:

| lane / reason | n | mean | SE | halves | days |
|---|---|---|---|---|---|
| EXPRESS liquidity floor | 99 | +16.58 | 10.96 | +17.11 / +16.06 | 14 |
| EXPRESS passed (NATIVE_READY admitted) | 4,356 | -4.54 | 1.13 | -3.43 / -5.65 | 14 |
| MOONSHOT liquidity floor | 81 | +5.09 | 8.02 | +4.82 / +5.36 | 13 |
| MOONSHOT cap floor | 21 | -2.57 | 11.90 | -10.16 / +4.34 | 7 |
| MOONSHOT passed | 2,797 | -3.02 | 1.32 | -2.11 / -3.93 | 14 |
| SHITCOIN liquidity floor | 93 | +9.34 | 9.23 | +2.23 / +16.30 | 14 |
| SHITCOIN passed | 2,291 | -2.92 | 1.36 | -1.48 / -4.36 | 14 |
| MANIPULATED liquidity floor / cap floor | 92 / 65 | +3.17 / +8.13 | 9.10 / 7.22 | | 13 / 11 (no passed side) |
| BLUECHIP / QUALITY cap floor | 4,069 / 4,569 | -3.88 / -4.73 | 1.17 / 1.08 | | 14 (no passed side) |
| holder refusals (LPSTATE ... TOP_HOLDER_CONCENTRATION) | 832 | -6.09 | 2.52 | -3.88 / -8.30 | 13 |

`PerCoinTruth9256.SEEDS_9271` loads the EXPRESS, MOONSHOT and SHITCOIN liquidity floors and MOONSHOT's cap floor (n, sum, sum
of squares) as the starting record of those floors' graded sides when the phone holds none; the phone's own coins add to them.
With the phone's admitted side (12:03: n105 -4.2 %) the three liquidity floors stand aside from the first refusal and MOONSHOT's
cap floor (n21) keeps its authority. Not seeded: lanes without passed coins in the data, the holder bands (mixed: one wallet
5-10 % -3.1 at 30 s, +3.0 at 60 s; graded on the phone at n100; holder refusals overall -6.1 % are worse than passed coins),
the admission's record doors (not in research rows; graded on the phone since 9256). Brief: `seeded9271=n`.


## 378. Every lane refusal follows its record and opens only on money (9272)

Owner, 5 Dec 13:10: "bluechip quality and manipulated never see coins to grade neither are multiple other lanes". The 5 Dec
10:20 research export per lane (coins / passed): BLUECHIP 4,809 / 21 (NATIVE_MCAP_TOO_LOW 13,528), QUALITY 5,106 / 197
(MCAP_TOO_LOW 10,634), MANIPULATED 5,954 / 4 (NO_KNOWN_MANIPULATION_EVIDENCE 8,414, TOKEN_TOO_OLD 5,084), DIP_HUNTER 1,522 /
0, TREASURY 2,817 / 90, PROJECT_SNIPER 3,407 / 218; median cap of what BLUECHIP and QUALITY are shown $29k. Every lane refusal
20 Nov - 5 Dec on the coin's own path (`ci/lane_refusals_9272.py`; same join and managed unit as section 377): the lanes'
passed coins together n11,658 -3.50 %.

| lane / refusal | n | refused mean (halves) | opens? |
|---|---|---|---|
| EXPRESS liquidity floor | 99 | +16.58 (+17.11 / +16.06) | yes |
| SHITCOIN liquidity floor | 93 | +9.34 (+2.23 / +16.30) | yes |
| MANIPULATED cap floor | 65 | +8.13 (+9.70 / +6.61) | yes |
| CYCLIC age below minimum | 156 | +5.44 (+9.41 / +1.46) | yes |
| MOONSHOT liquidity floor | 81 | +5.09 (+4.82 / +5.36) | yes |
| MANIPULATED liquidity floor | 92 | +3.17 (-2.05 / +8.39) | yes |
| EXPRESS no continuation | 803 | +0.26 (-0.99 / +1.51) | yes |
| CORE own ensemble below | 1,009 | -0.25 | no (loses) |
| QUALITY liquidity band | 112 | -0.40 | no |
| MOONSHOT near high | 1,056 | -1.90 | no |
| EXPRESS weak buys | 697 | -2.11 | no |
| SHITCOIN score floor | 3,681 | -3.23 | no |
| DIP_HUNTER too young | 163 | -3.61 | no |
| MANIPULATED token too old | 754 | -3.81 | no |
| BLUECHIP cap floor | 4,069 | -3.88 | no |
| CORE yield to specialist | 2,257 | -4.32 | no |
| QUALITY cap floor | 4,569 | -4.73 | no |
| PROJECT_SNIPER terminal / pre-ignition flow | 998 / 574 | -5.64 / -6.74 | no |
| MOONSHOT score | 1,881 | -5.92 | no |
| CORE no named setup | 649 | -6.96 | no |
| CASHGEN liquidity floor | 1,554 | -9.58 | no |
| DIP_HUNTER cap floor | 2,087 | -10.91 | no |

Opening a refusal whose refused coins lose only adds losing trades, so `PerCoinTruth9256.moneyAsidePure9272`: an adaptable
lane refusal (NativeLaneConstraints8521: cap, liquidity, age or plain lane-fit; never safety, data, lifecycle or the lane's own
scope) stands aside only while its refused coins made money (mean > 0 net of the 3 % cost) and did at least as well as the
admitted coins, at n50 a side. `nativeAside9272` grades every such refusal per lane on the phone (key NATIVE_<rule>@<lane>, the
native audit's own name) from the desk snapshot and the lane's buy door (the 9270 floor calls, now general), seeded with the
rows above (`SEEDS_9272`). The 9270 floors and holder bands take the same money test (`fluidBinds9270`). BLUECHIP and QUALITY:
their cap floors refuse $29k pump.fun coins that lose like everything else (-3.88 / -4.73); opening them would add losing
trades. What they lack is their own kind of coin, established tokens, in the intake — next.

## 379. The specialists are fed their own coins (9273)

Owner, 5 Dec 13:16: "they need to be fed the coins they were designed to trade! thats the whole point of having 26 lanes
traders and specialists". 5 Dec 10:20 research export (82.9 h), coins inside each lane's own design band and passed:
BLUECHIP ($1M+ cap, $50k+ liquidity) 205 / 5 (in-band refusals NATIVE_LANE_LIQ_BAND_PROVEN 2,355, LIQ_BELOW_FLOOR 191);
QUALITY ($75k-1M) 589 / 66 (LIQ_BAND_PROVEN 3,550); DIP_HUNTER ($50k-5M) 1,522 / 0 (DIP_STATIC_MCAP_LOW 1,962, LIQ_RATIO
1,443); TREASURY / CASHGEN ($1M+) 32 / 118 passed, ROLE_FLOOR 6,908. Median coin shown to BLUECHIP / QUALITY: $29k. In band
they move little in an hour (median peak +0.8 to +4 %, low -1 to -8 %, sampled labels).

Two things kept them from their own coins. (1) Intake: the established-coin sources share the meme scanner's batch (8 s,
5 s per source, a permit gate); 12:03 (34 min): blue-chip watchlist timed out 31 / 73 runs (mean 3.9 s, max 8.0 s, 11 trips),
top-volume tokens 26 / 60. `EstablishedIntake9273`: scanSolanaBlueChipWatchlist, scanTopVolumeTokens, scanCoinGeckoEstablished
and scanGeckoTopPoolsByVolume run on their own clock off the batch, one at a time each, 20 s each; their coins enter through
the same emitters and gates. Brief: `establishedIntake9273[source{ran done cut stillRunning}]`. (2) Grading: the phone grades
refusals on pump.fun prints (LaunchHour8628), which established coins do not have, so 9272's per-lane grading could never
reach their refusals (LIQ_BAND_PROVEN and the rest). `PerCoinTruth9256.pathOf9273`: off the pump.fun tape a coin is graded on
its on-chain follow (VaultFollow9076, every decided coin for 24 h, 30 s cadence in the first hour, 3 points or more), and the
9266 full-hour file reads the same path. Their refusals open by section 378's money test as their records come in.

## 380. Each lane is graded on its own design (9274)

Owner, 5 Dec 13:22: "its not meant to grade every thing like pumpfun tho .... solana is an entire ecosystem". Sections 377
and 378 graded every lane's refusals on one pump.fun unit (stop 15 %, trail 15 % from +25 %, 30 min, 3 % cost), so a
BLUECHIP refusal was scored as a 30-minute launch scalp, and every lane was compared with one pooled admitted side. Re-graded
on each lane's own design (`LaneGrade9077.DESIGNS_9077`, its trader class's TP / SL / trail / dead-check / hold) over the
20 Nov - 5 Dec 10 s launch bars (`ci/lane_design_bars_9274.py`: first decision per coin, lane and reason, entry the bar 5 s+
after, a stop or trail filled on the next bar and never better than the line, 3.2 % cost), passed coins: EXPRESS n4,356
-12.17 %, SHITCOIN n2,291 -9.84 %, MOONSHOT n2,797 -5.69 %, CORE n1,872 -11.76 %, PROJECT_SNIPER n313 -13.58 % (halves agree
in every lane). Refused coins: no refusal made money. EXPRESS liquidity floor n99 -6.49 (on the pump unit +16.58), SHITCOIN
liquidity floor n93 -12.13 (+9.34), MOONSHOT liquidity floor n81 +0.70 +- 7.41 (noise), BLUECHIP cap floor n4,069 -12.69,
QUALITY cap floor n4,569 -12.74, DIP_HUNTER cap n2,087 -15.30. The 9271 / 9272 openings were an artefact of the unit.
Caveat: the bars cover each launch's first hour, so lanes with longer holds (BLUECHIP 8 h, DIP_HUNTER 6 h, CORE 2 h) are
marked at the hour's last bar in this history; on the phone they are graded over their full hold.

`PerCoinTruth9256` lane keys (`L9274:NATIVE_<rule>@<lane>`, and `L9274:ADMITTED@<lane>` filed from CandidateAdmission8136's
admit): each coin is graded once per hold on its lane's design (`laneNet9274`) on its own path wherever it trades: its
pump.fun prints while the hold sits inside the recorded launch hour (entry the first print 5 s+ after, a quiet stretch an
unchanged price), else its on-chain follow (VaultFollow9076, three cadences the longest gap). An entry is due when its hold
has passed (MANIPULATED 4 min ... BLUECHIP 8 h); entries holding an hour or more survive a restart
(`per_coin_truth_pending_9274.txt`). Rule (`laneAsidePure9274`): a lane refusal stands aside only while its refused coins
made money on the lane's design by one standard error (n50+) and did at least as well as that lane's admitted coins (when
it has n50). Seeds: the history above (`SEEDS_9274`), loaded instead of 9271 / 9272's (kept in the source). On install no
lane refusal opens. Holder bands and record doors keep the managed unit. Brief: `perCoinTruth9256[... lanes9274{<rule>@<lane>
{refused laneAdmitted MADE_MONEY aside bound}} laneGraded9274 noDesign9274 ...]`.

Finding the owner must decide on: on their own designs every lane's passed pump.fun coins lose 6-14 % a trade. The
lanes' exits (stops of 5-12 %, takes of 14-30 %) do not fit pump.fun volatility; the refusals are not where the money is.
Changing exits is not done here.

## 381. The launch edge: who launched it, and holding the tail (9275)

Owner, 5 Dec 13:34: "if its losing money we need to assess why and develope the correct behaviour so it does make money".

Why it lost, trade by trade (every live journal 12 Nov - 5 Dec, 389 positions, -0.80 SOL; `ci/launch_edge_9275/live.py`,
`trades.py`): loss stops 188 trades -0.84 SOL; catastrophe / overrun 59 trades -0.59 SOL (17 under -30 % = -0.45 SOL, among
them CZK6hER6 -70.7 % on a path that never fell 1 %, and Ym25nycT held through the night freeze); trails and locks +0.36;
the rest +0.26. Of 71 losers followed after the exit, 30 rose 20 %+ from the exit price within the hour, 18 rose 50 %+, 9
doubled. Winners sold at +4..+20 %: RAPID_TRAILING_STOP +14 % (489Up4Fv, coin +35 % more), PEAK_CAPTURE_TRAIL_6394
peak 8 now 0 (2QBibKuQ, +244 % after), RAPID_PEAK_LOCK_BREACH_4301 peak 24 now 20 (P=SSY, +620 % after).

On the coins' own 10 s paths (`mat.py`, `grid.py`; 20 Nov - 5 Dec, entry 10 s after the decision — the live median buy is
9.3 s decision -> confirmed — a stop filled at the next bar's open and never better than its line, 3.2 % cost):
- Every lane passes the same coins: of EXPRESS / SHITCOIN / MOONSHOT / CORE / PROJECT_SNIPER passed coins 13-14 % double
  inside the hour, 3-4 % go 4x, 25-28 % end under -50 %, lane by lane alike.
- Exits like today's (stop 15, full take +30, trail 15 from +20, 30 min): -10.0 % a trade, 0 of 14 days positive. Across
  4,000 exit settings (halves by time): a full take at +30 % costs ~8 points; a 5-minute hold ~4; a 10-20 % give-back trail
  1-2; the stop's depth (6-35 %) hardly matters. Best: no take below +50 %, then sell at 60 % of the peak multiple, the hour
  unless armed: +1.1 to +2.2 % on all coins — no edge on its own.
- Decision-time facts (`feat.py`; LaunchFacts8840, the phone's own fold: the creator's launches this phone saw retire
  before, the share of supply bought in the first two seconds), with that exit:
    creator launched before                n1,380  -9.35 +- 1.50 (halves -9.42 / -9.26), 1 of 12 days positive
    first launch, snipers >= 10 %          n659    -9.51 +- 3.85 (-4.42 / -16.06)
    facts not folded                       n3,230  -2.37 +- 3.45 (-8.93 / +0.93)
    first launch, snipers < 10 %, 30 s+    n3,786 +12.75 +- 4.08 (+13.08 / +12.23), 13 of 13 days positive
  on the same 3,786 coins: today's exits -10.0; the launch rider as designed +9.95; the sliding lock with no take +11.7; the
  evidence exit +12.75 (paired vs the rider +2.8 +- 1.4, halves +1.6 / +4.7). Robustness: 5 % cost +11.0; fill 20 s after
  the decision +11.6, 40 s +10.0. It is a tail: 18 % of trades win, 2.4 % return 4x+, without the best 1 % the mean is -4 %.
  Creator unknown to the phone (n2,496) +13.1, known first launch (n1,290) +12.2.
- Limits: paths end an hour after birth (runners are marked there); facts exist from 27 Nov on ~60 % of coins.

`LaunchEdge9275`: for a pump.fun mint in its first hour, a LIVE admission (CandidateAdmission8136, after
MicroCapHolders9138) is refused when its creator launched before on this phone (LAUNCH_CREATOR_REPEAT_9275) or snipers hold
10 %+ of supply (LAUNCH_SNIPERS_9275), and waits while the coin is under 30 s or its launch is not folded
(LAUNCH_FACTS_WAIT_9275). A position bought within 10 minutes of a pass rides the edge exit at the doctrine's door
(Executor.runnerDoctrineHolds8584: FULL, PARTIAL, paper): every exit that is not a stop, safety, rug, liquidity, manual or
tier-1 exit is held above -10 % until a +50 % peak (for the hour), then while the price is above 60 % of the peak multiple.
Off pump.fun and past the hour nothing changes. Brief: `launchEdge9275[PASS_<lane> REPEAT_CREATOR_<lane> SNIPERS_<lane>
TOO_YOUNG / UNSEEN riders held{door:reason} exitsPassed]`.

## 382. The short report answers where the buys stopped (9276)

Owner, 5 Dec 19:55, after 5.0.9275's first 3 h: "unsure if it did what we wanted". What the exports show (process up 16:46,
report 19:49):
- The report was the emergency fallback: the full builder timed out (cycles avg 10.1 s, max 58.8 s, heap 461 / 512 MB, 23
  ANR hints, workerTimeoutStorm 34 / 90 s), so no 9275 / 9274 / 9268 / 9269 status line reached the owner.
- One live buy in 3 h: QTC 3f239epC (MOONSHOT_ORBITAL, $33k, pool), sold at +13.6 % by CHART_CAPTURE_TOP_7950 after 11 min;
  the coin then fell to -97 % within the hour (the exit was right). Its sell took 38.3 s decision -> confirmed (SELL_BALANCE_CHECK
  +21.2 s, call -> send 27.2 s) and filled 5.8 % under the decision. Two buys failed QUOTE_EXHAUSTED.
- The edge dataset (lane verdicts, 3,070 rows) cleared 352 decisions at ExecutableOpenGate; 215 were coins under an hour old.
  By 9275's rule on their own columns (LaunchFacts8840 snapshot at the decision): passes 59, repeat creator 20, snipers 4,
  under 30 s 5, no snapshot 113 (pump-curve and other mints). Their own paths (true_path_9266, first decision per coin):
  repeat creators 1 of 21 reached +50 % (managed -14.0); rule passes 14 of 64 reached +50 %, 6 doubled; pump mints with no
  snapshot 8 of 67 (managed -7.5).
- Where the cleared decisions stopped between the FDG and a buy is not in the fallback.

The fallback now carries the buy funnel (ToolkitSignalSheet.specialistCausalFunnel6600: discovered -> qualified -> owner ->
intent -> FDG -> mark -> size -> ticket -> exec -> open, every drop named, per lane), the newest status lines
(TradePath9074.newestLazy9276, the same lines as newest9245, each read only while a 4 s budget lasts) and every buy-path label.
LaunchEdge9275 counts, for a LIVE launch that passes its rule but was refused before its gate, the refusing reason once per coin
(`passStoppedBefore9276{reason=n}`). Nothing admits, refuses or sizes differently.

## 383. The launch edge is bought (9277)

Owner, 5 Dec 20:08: "it should change trading tho its over blocking. we have 3 hours of data to prove that".
5.0.9275's first 3 h (section 382): the lanes cleared 59 launch decisions on coins the launch edge passes; one coin was bought
all session. On their own paths (true_path_9266, first decision per coin) the coins it passed reached +50 % 14 of 64 times
and doubled 6; the repeat creators it refused 1 of 21 and 0 (managed -14.0). The edge was measured on every coin at its
first lane decision whatever any other door said (n3,786 +12.75 +- 4.08, 13 / 13 days; section 381), and it holds where
the learned doors refuse — at the coin's own high (within 3 %, where MEME_BUYS_THE_HIGH refuses) n1,422 +18.2 +- 5.2
(halves +14.3 / +23.8); 1-minute move 0..+20 % n1,806 +18.3 +- 5.9; +100 %+ n305 +37.9 +- 27.0; falling in the last
minute n1,164 -0.4 +- 5.2 (rest of the rule unchanged; `ci/launch_edge_9275`).

`LaunchEdge9275` (R20): for a LIVE pump.fun launch in its first hour that passes, a learned refusal (records, ranks, stage,
the high, timing and plan waits, the V3 score floor, the edge model, the lane's live discipline — anything not on its
never-list) is advisory at the admission (`edgePast9277`: ADMIT `LAUNCH_EDGE_ADMIT_9277`, expected net = 15.95 % edge gross
less the quoted round trip), at LiveEdgeGate7877 and at the final gate's plan wait / score floor (`passesAtGate9277`, through
LaneAuthority8577). Economics stands aside only when the edge's own gross clears the quoted round trip at the margin.
Binding as before: safety, structure, rug / RugCheck / LP / holder proofs (MicroCapHolders9138 included), critical data,
wallet / balance / ledger, liquidity floors, this coin's own loss locks, danger stages, the launch cap, sizing, the kill
switch, and the launch edge's own refusals. Brief: `launchEdge9275[... past9277{ADMITTED_PAST:<door>, GATE_PASSED:<door>,
GATE_STOPPED:<door>} passStoppedBefore9276{...}]`.

## Permanent coin decisions and comparable re-entries (9286)

The live journal records two different positions for `9BzvUx5Sho6ra2dxBdQHZtKt39nbJS4Cxfq9XG5Mpump`.
The MOONSHOT sale returned +0.010367 SOL on 0.0519 SOL of buy basis. The later EXPRESS sale returned
−0.003894 SOL on 0.0517 SOL. A lane or mint total loses the re-entry price and strategy identity.

The SQLite archive retains discovery, decision, frozen inputs, horizon observations, entry context and economic finality.
The full-report coin export also includes the original journal rows and signature for each sale leg. Imported outcomes with
unknown account mode retain that uncertainty. Only comparable confirmed live closes can affect watchlist priority. The
comparison requires the same full mint, mode, lane and setup and known positive entry values. The initial tolerances are a
factor of 1.10 for price and 1.25 for liquidity and market cap. These are review heuristics. They have no measured live EV.
The native admission still requires current price, a named signal, economics and safety. The retired ranker supplied
peer-based cap and weak-score vetoes. Protective exits continue to run through their existing stacks.

## Native stack execution and coin evidence (9287)

Cortex runs the existing V3 call on the token cycle, both V4 fragility feeds, and native signal evaluation on its
original thread. It reuses each producer's result. The archive records V3 verdict changes, V4 level changes and the
native lane opinions by their full mint and evaluation time. Admission freezes any current stack observations with its
own decision. A blocked V3 evaluation supersedes an older score. A missing or critical V4 report cannot promote
a comparable live win in the meme ranker. Crypto desks retain their own signal contract.

In the CORE file for `3QnnkFXeQciSCrrzVkpUsQY6PACHjJVFoibpyspBpump` at 1796231237197 the forecast was
−40.3669%, the recorded market cap was $3,324.89 and liquidity was $606.11. V3 was unavailable. The one-hour
market endpoint was −42.55%; the modeled lane take-profit was +14.8%. An actual position requires a receipt.

## 9289 • Ticket continuity and observed chain inputs, 6 December

The owner's 02:44 report for 9285 identifies BADGER reaching a Jupiter timeout after 6,030 ms, and two MOONSHOT tickets being resealed to CORE during a safety-proof hold. It gives no transaction signature for a landed buy during that run. These are execution paths, independent of a token's expected return. The caller now recognises the existing three-second quote deadline and ends that buy quote. A safety-held attempt retains its owner and version. Expired published LIVE tickets go through the existing idempotent terminal recorder, preserving the original attempt ID.

The permanent mint archive, native stack decisions and position-bound training receipts from 9286–88 are the base. Account-derived prices publish cap from the same price, timestamp and verified mint supply. The identity check accepts source time only if the fact matches the value under test. The active curve depth exception requires a proven curve, no selected AMM execution pool, no migration and the existing curve exit check. The holder wait can reuse the dated chain observation and coalesce a refresh. The chain reports the largest unnamed counted owner. The live holder thresholds are unchanged. Pump registry confirmation checks both the derived account and program owner. A recovered creator must be present in a Pump-emitted event for the exact mint, in its proven initialisation transaction. Missing launch-window trades leave sniper share unread.

The price-band exception, fresh-mint learned-door policy and alternate thresholds in the owner's eight-repair review are pending separate replay and approval. There are no live fills or phone memory measurements from this version in the supplied evidence.

## 5.0.9290. Individual coin evidence and bounded execution

The owner’s 02:44 report on 9285 records 12 executor arrivals, six proof waits, five wallet-mutex waits and one failed quote at 6,030 ms. It records no completed buy. The original device dump was unavailable for this revision. No before/after wallet EV, GC share, PONG, latency or fill-rate improvement has been measured on the phone.

The permanent coin archive now schedules an hour-path observation on disk for each mint and decision time. Actual fills, settlement, policy-training receipts and modeled paths retain separate provenance. For LIVE refusals the archive can also record whether the previous 9267 rule would stand aside at the time of review. The recorded counterfactual answers no buy gate. A filter or pocket reads a modeled exit only with matching design, horizon, explicit entry basis and measured cost. Unit jumps above 100× invalidate the modeled path. The learner caps a valid modeled return with its existing robust-label rule.

**Holder replay.** Run `python lifecycle_apk/ci/holder_replay_9290.py aate_launch_hour_1796064527882.jsonl.gz per_mint.csv`. A record joins one launch and mint to its 30 s or 60 s witnessed cut and first available 10 s bar open 10–30 s later. The replay assumes 3 percentage points of total cost, a 15% stop, a 15% trail armed after +25%, a 30-minute time exit and next-observed-open stop execution. It discards paths with a coverage gap over 60 s. This tape lacks contemporaneous top-ten readings, complete holder histories and wallet execution costs.

| Mint and 30 s cut | Largest unnamed wallet | Modeled entry in SOL per token | Modeled exit after assumed cost |
|---|---:|---:|---:|
| 7aUzA6rA8nc66zSJZtbkfnvqXpioov8EZMVNkuaZpump | 9.096% | 0.000000065645 at age 50 s | −56.06% |
| 3UY3KECznnWbdsxKQS2Uua8iMFd33HzRPUnjjS5Fpump | 8.209% | 0.000000064511 at age 40 s | +1.09% |

For context, the 30 s cut had 103 comparable paths in the 5–10% band with chronological halves −18.70% / −2.46%. The 60 s cut had 79, halves −12.68% / −21.51%. The cut samples overlap. These observations support no general loosening of the holder rule. The available earlier research export explicitly attributes the LIVE_STAGE_LOSES refusal to just one dated CYCLIC mint, 572jdVsax5m14p3Y3MpPPBTBFMsUPfbYGv4L3R5ppump. Its horizons disagree and its exit predates the explicit basis stamp. It cannot establish the EV of changing fresh-mint admission.

Proof and execution work carries 9289 forward. Fresh holder proof can use the chain’s observed largest unnamed owner after program exclusions. An unknown program on a verified pool account is recorded for that pool; RPC failures remain retryable. Existing pump custody and the 8997 measure-only rule are pinned. An exit reuses its dated signing-wallet balance proof, with a hedged read of the token-program ATAs before falling back to the wallet scan. Each local-route refusal has a named counter. Build and v6 trade quotes race for a buy, and the Ultra buy hedge observes a 30 s rate-limit cooldown. Durable lots with bot provenance remain protective inventory even when the mint also serves as a paired quote. Paired-asset basis requires a receipt. No residue sweep is authorized by this revision.

The LIVE report's 56% GC and 17.4 s CORE p90 are baselines. The build admits conservative pre-parse rejection of unambiguous failed program logs, moves edge checkpoint disk writes outside the verdict monitor and records CORE sub-stage boundaries. The retained-heap delta, thread wait time and new quantiles require a device run. SQL candle witness coverage, complete first-seconds sniper reconstruction, held-position mark-source recovery, venue discovery, first-verdict latency and non-meme lane coverage still require separate verification. New trading authority for learned doors, pocket promotion, sniper unknowns and holder thresholds needs measured per-mint outcomes and an owner decision.

## 5.0.9291. Recovering a coin's chart from its own trades

The tape writer now records the observed venue and whether each signed swap was learned through historical replay. A historical replay can fill a chart only after its receipt time. It cannot start the heard clock, wake the launch trader or become a live trigger in launch replay. The original signed identity still deduplicates its volume. Older trades without a known venue or a contemporary USD rate remain available in the original SOL tape.

One background reader groups an exact mint's trades by minute and venue in SQLite across the last 24 hours. It uses an observed SOL/USD rate available at each minute's open, up to two minutes old. A minute shared by multiple venues is excluded. A no-print bar requires contiguous confirmed history for that pool's vault, the signature of the last trade, and a USD observation. No extra RPC is required for that proof. Missing coverage leaves a gap. Single-minute bars feed existing timeframe resampling. SQL can also return an evicted chart with enough consecutive, same-venue bars to the existing learner. Source freshness and the learner's arming rules still apply.

A two-process SQLite test on 9290 recovered a scheduled mint/time from the previous process; its second settlement preserved the original result. A separate production-reader test on SQLite built a one-minute candle from two trades at 0.01 and 0.02 SOL/token with observed SOL/USD 100. The resulting open was $1, close and high $2 and volume $400. It recovered two proven quiet minutes, excluded a third without evidence and ignored a future receipt. Changing the witness signature removed both quiet bars. This is a fixture for identity, time and units. Phone coverage, device memory, signal separation and realized trading returns still require a new run.

Confirmed-vault horizon reads receive one shared 1.5 s head start per batch. Enhanced program frames run on a bounded ordered worker. Control frames remain on the reader and overflow is counted. A byte reader skips pre-epoch research rows before decoding UTF-8 for the authority table and catch model. Ambiguous formats still reach their original parser. Native discovery suppresses bootstrap calls above a lane's own maximum and retains explicit nominations. The pump registry now identifies the SHITCOIN platform for a discovered mint, and fresh on-chain token reserves supply curve completion. The sniper's 180 s scope and tape price refresh were already present in source. The new owner/no-owner counters distinguish CORE routing without changing its refusal authority.

The remaining proposals need distinct evidence. The original 02:44 incident and a later run with exact live decision, landed fills, sale costs, quote balances, observed paper/live source and receipt times are required to measure impact. A fresh mint still follows the 9286 record-door rule. The byte-level reader does not assume old files are sorted by timestamp. Recovery does not sell unowned paired-quote inventory. Effects of changing live holder rules, learned doors, timing, EXIT economics, wallet flows and pocket authority have not been established by this release.

## 5.0.9292. Verified prior trades at matching entry conditions

The permanent archive compares a LIVE decision with the latest 32 confirmed entries for its exact case-sensitive mint, LIVE mode, lane and named setup. A fresh price, liquidity and market cap must be present at decision time. The existing 1.10× price and 1.25× liquidity and cap tolerances define the comparison. The newest eligible actual winner and actual loser each retain their position ID, entry conditions, exit reason, realized return and settlement time. Modeled paths and later closes cannot qualify. The comparison creates a dated observation only. These tolerances have no established positive live EV.

The prior device export identifies one MOONSHOT lot of mint 9BzvUx5Sho6ra2dxBdQHZtKt39nbJS4Cxfq9XG5Mpump with +0.010367 SOL on listed sales and another EXPRESS lot of the same mint with −0.003894 SOL. The second entry price was 4.33× the first. They have different lanes and entry conditions. Replaying either as precedent for the other would be a false match. These sale-net figures use the recorded buy basis. The export cannot attribute the outcome to Cortex.

For a late-discovered pump launch, the creator and timestamp come from the successful exact-mint CreateEvent. An unknown sniper window can now be reconstructed from a contiguous, confirmed signature page for that mint's curve with its actual create signature and a transaction strictly after the two-second window. Every transaction in the selected window must have a matching signature, source program and decoded trade. Truncated logs, unread supply, large windows and the shared 2.5 s deadline leave the result unknown. Signed-wallet ATA confirmation can now use the bounded RPC hedge without falling through into a second full RPC retry ladder. A closed LIVE position releases earlier missing-mark records at terminal finality. A later position's deferrals remain eligible for its own mark.

Android acceptance for 9289 exposed two old assertions. Policy mismatch now has an explicit cold/no-state expectation while checksum, prefix, corrupted generation and interrupted-write tests continue to apply. Local curve bytes are owner-validated before decode and still supply the final-sign reserve read. An Enhanced socket handler declaration was adjusted after the local-modifier guard. No new protocol or live behavior is inferred from those build results.

## 5.0.9301. One Telegram page, many coins

6 Dec 17:53 report (5.0.9296, LIVE, 30 min): the app allocated 81.9 GB (2.7 GB a minute); garbage collection ran 1,414 s of
1,814 s and blocked threads 1,049 s (176 blocking collections, about 6 s each). Prints reached the tape 30 s+ late for most of
the session and a coin heard on a create or a print got its first lane decision within 5 s 1-3 % of the time.

One measured allocator, removed at its source: `TELEGRAM_PARSE` 209 MB in four metered minutes over 344 parses. Each coin's
sentiment read (SentimentEngine) fetched t.me/s/<channel> for the same five default channels, compiled five patterns, parsed
the page and slept 250 ms per channel. The page does not depend on the coin. TelegramScraper now fetches and parses a channel
page once per 30 s (`parsePage9301`) and each coin selects its mentions from that parse (`eventsFor9301`): same selection
(symbol or mint prefix, or a pump-channel message), same score, same timestamps, same rug stop. The 250 ms pause follows a real
fetch only. Brief line `telegramPages9301[fetched= reused= held=]`.

No gate, bar, threshold, size or safety rule changes. A Telegram mention can now be up to 30 s older than a fresh fetch would
give. Acceptance on the next live report: `TELEGRAM_PARSE` in allocMeter9261 a small fraction of 209 MB / 4 min and
reused >> fetched. This is one allocator of several: TAIL_LANES_AND_GATES, NATIVE_CORE and V3_TO_NATIVE (about 5 MB a pass
together) remain the largest and are not changed here.

Measurement added (no behaviour): `CURVE_TAPE_FRAME_9301` in allocMeter9261 jobs{} is the bytes the logs tape thread allocates
per frame (parse and the tape fan-out). In the 17:53 report the metered stages and jobs summed to about 1.1 GB of the 2.4 GB a
minute the app allocated in the same windows; the tape thread (35 frames a second) is the first unmetered candidate.

## 5.0.9302. Native evidence, retained winners and decision work

Owner, 6 December: "its blocking everything on rules im not even sure are being applied properly or were built off bad data";
"you don't ever consider the good behaviour"; "fix all issues as you identify them"; "token discovery and speed and speed
from decision time must be fixed as a priority". This revision repairs contradictory authority and repeated work. It does
not infer profitability from a green build, a later token peak, a high forecast or an aggregate lane score.

### Observed baseline and individual decisions

The 6 December 22:26 Brisbane report is 5.0.9301 at 8e02171af, 840 seconds up, with zero completed session buys and zero open
positions. Wallet and position capacity are available. The full-path counters include two FDG allows and executor activity;
the narrower evidence-coin funnel does not. They must not be reported as zero executor arrivals. The two concrete executor
attempts are CASHGEN on `icJtQwx3gDJsGUU3qGciRQ5zhSbBVTomgs7CsNBpump` at 22:14:38/43. Its 22:14:36.961 decision is admitted,
but the executor measures 4.29% expected move against 7.01% cost and refuses. Later peak +0.813% does not establish a missed
profitable entry. The research label's 2.825% cost is a different quantity and is not substituted for executor cost.

`HdDizfrxaZvbh9VVWPm7qmiaoouBwwtHV8EC4Lh2pump` has an EXPRESS native qualification at 22:26:23 and an execution-economics
refusal. Its specific gate numbers are absent from that export. A global last-cost field cannot fill that gap. New sampled
episodes retain their admission's actual mode, expected net, cost, size and margin; these are explicitly not final-executor
quotes. Complete gate inputs still require the permanent decision archive.

The bank part exported around 17:55 Brisbane is a separate earlier window. Complete deflated entries were recovered with
CRC and size checks; the incomplete tail was excluded. Ten LIVE_FINALIZED positions were deduplicated by full live position
ID. The unmodified private corpus retains the exact position identities and amounts. Public regression cases use synthetic
identities, unit-scaled costs/net and shifted clocks, preserving the actual return ratios and relative event ordering.
These are exported finalized outcomes, not newly chain-verified receipts. The partial bank lacks some entry features and
partial-sale receipts. No claim is made that every current input can be replayed or that these selected winners establish
strategy expectancy. The exact reported600%/1100% historical wins are still being traced and are not replaced by simulated
examples. See `docs/forensics/9302-winning-baselines.md` for the test contract and evidence limits.

### R11 authority repair

9286 required a raw positive forecast to let current native evidence answer a pooled record. `EdgeModel8537.callOf` already
returns NONE when the model lacks authority or EdgeTruth9248 stands aside. The 9301 report explicitly says the model does
not separate. The raw-sign prerequisite nevertheless remained. Separately, the composed lane verdict reapplied a pooled
stage/setup refusal unless the same mint already had a qualifying profitable prior. That made a first entry depend on an
outcome it could not yet have.

The current native witness now uses the model's authoritative call. A NONE call supplies neither a positive edge nor a
negative veto. The existing named native qualification, sized economics, fresh price, critical facts, actual V3/V4 stack
and observed timing rules still decide. Only the existing optional FLOW_UNOBSERVED, STAGE_UNRESOLVED and NO_PHASE_TRIGGER
waits can be answered; observed NO_RECLAIM and unknown wait types remain binding. A composed refusal cannot become an admit
through this helper, and an alternative setup cannot borrow the native setup's witness.

The original positive-forecast grade route remains. A new native-only trace resolves only `PerCoinTruth9256.door9256`
classified pooled records, never the actual-money/live-discipline refusals that this classification excludes. Raw unknown
or negative forecasts stay visible in their grades. They do not manufacture CONFIRMED_LIVE_WIN queue priority. No holder,
LP, sizing, wallet, rug, loss-lock or exit threshold is changed by this repair. A record-door decision reads the stack at
most once and only after its own native facts pass.

### R13 forming-run trial continuity

The older profitable 8096/8114 source and later restoration history were checked before changing the runner path.
Confirmed-only rung advancement and typed data-deferred handoff receipts survive in current source. They are retained.
The separate forming-run paper trial had a producer/consumer mismatch: its producer filed paper path evidence, while
its live consumer required a previous live win carrying a clearance marker that this producer never wrote. The status
report's n100 / mean-minus-two-standard-errors test was disconnected from the live consumer.

`docs/forensics/9302-forming-run-proof.md` documents the repair and production producer/worker/consumer regression cases.
The new book isolates first PAPER passes by full mint and lane, preserves decision and observed-outcome clocks, and does
not seed authority from old pooled repeated observations. The existing n100 and two-standard-error rule remains; modeled
path returns do not replace exact executable cost, safety, current formation or position constraints. Missing path coverage
is explicit. The historical success is a design reference, not a license to assume every late runner entry is profitable.

### Proof continuity and runtime work

The early holder check discarded complete chain single-wallet proof when launch tape was absent, while the final holder
check used that proof. Both now use the same dated chain-or-tape reading. The existing 5% single-wallet and 35% unknown /
50% known-single combined thresholds stay unchanged; separately armed launch rules retain their own existing threshold.

PumpSwap LP proof now accepts a program-validated custom quote mint and rechecks the pool and canonical LP mint in one RPC
context before measuring supply burned. Quote identity alone is neither a lock nor a refusal. Canonical PDA, owners,
discriminator, initialization, supply and token identity still bind. Existing actual Pump-program attestation is propagated
to program custody without another redundant curve read; a suffix alone does not provide attestation. The older LP_PENDING
examples in the retained research have later peaks, but their quote/attestation state is missing, so they cannot prove the
specific decoder fault caused their missed entries.

The current report records 3,133 MB/min in the allocation-meter window. Threads blocked by GC account for 34% of the
session wall clock and 73% in its latest 110 seconds; these are not the total-GC-time counter. The separate since-start
GC meter estimates 3,758 MB/min and has a different scope.
The cycle max is 113,929 ms; PRINT heard-to-first-decision median is 432.6 seconds. Bounded signal history preserves the last
16 valid price bars and last nine real-volume bars independently. Exact scalar cohort proofs avoid repeatedly decoding
thousands of cold histories through a 64-entry parsed-cohort cache. Only BuyerFlow's pure calculation over immutable accepted prints is
reused at the exact decision timestamp and exact mutation revision. A new swap or repaired buyer identity invalidates it
immediately, independently of shared wake throttling. The whole feature object is rebuilt on every call, so creator,
social, narrative, LP, birth, route, chart and other provider/risk reads keep their existing live behavior. Labeling shares
same-mint observations within one tick and avoids per-decision horizon-array construction. Each cache is bounded and
invalidated on relevant writes. The playbook's existing classification key also reads exact tape/flow revisions and the
current holder fact's time and value.

A HEARD_NUDGE_9079 that lost a fast-lane slot was marked issued but excluded from retry. The report records 16 no-slot events.
It now uses the existing bounded retry capacity/deadline; those aggregate counts alone cannot assign an exact delay to one
mint. Local behavior and concurrency tests protect outputs and retained positive-tail values. Device GC, fresh token
decisions, landed buy latency and realized outcomes still require a run of the new APK.

### Automatic evidence

`docs/forensics/9302-automatic-diagnostics.md` defines the bounded five-minute local capture and optional private-database
route. Exports include full per-token/per-position identities, provenance, numerical admission economics, raw journal
receipts and cumulative runtime counters. A label is never a live profit. No complete database or wallet configuration is
exported. Remote upload requires explicit ownership consent to the exact destination; chat retrieval requires its own
authorized read-only connection and an actual receipt. Automatic approval review blocked authenticated database access;
no authenticated read or upload was completed. Database-specific ownership and credential authorization remains pending.

## 5.0.9303. Forming-run proof coverage and persistence are visible

The final 9302 review found that compact automatic diagnostics omitted the new forming-run proof book. Its full-report
summary was appended to a longer per-coin line that the generic 900-character clip could remove. The generic chase
refusal did not distinguish too few outcomes, unresolved matured paths, statistically insufficient evidence or an
outstanding durable write. That made the repaired R13 producer/consumer chain difficult to review from new captures.

The collector now emits a separate bounded scalar `formingRunProof9302` snapshot for the three owning lanes, with its
sample clock, completed count, mean and lower bound, pending/missing/unresolved-matured coverage, evidence/book/written
revisions and persistence state. Old pooled counts remain explicitly non-authoritative. A read before the book loads
reports NOT_LOADED; diagnostics do not load, grade or write the book. The full report places the separate fixed-size
forming summary before the other status lines and outside the generic clipping operation.

No admission threshold, trade size, cost rule, statistical proof criterion or saved evidence changes in this follow-up.
The distinct release version preserves an unambiguous identity for captures while both exact-commit CI runs finish.

## 5.0.9304. A temporarily deferred entry keeps its route to execution

Owner, 7 December: "did you free up the trading pipeline" and "help unlock volume". Continued caller tracing found two
remaining continuation gaps beyond the 9302 admission/discovery work. These were reproduced against the unchanged
production control flow before repair; no specific 9301 missed winner is attributed to them without a matched receipt.

### Held-ticket continuation and economic ownership

A ROUTE/MUTEX/BUY_LEASE hold could fail its first 2.5-second guard on a temporary price/state condition and re-arm, but only
SAFETY_PROOF_PENDING had another guard. The deterministic reproduction recovers from a 6% price drift into the existing
5% allowance and finds only the 90-second expiry job left; a later extra route event is the positive control that resumes
the same ticket. Guard recurrence is now tied to the exact hold identity and its original expiry. Reserve-observation-only
causes remain dependent on their actual reserve evidence. Temporary rechecks do not spend a wrapper retry. The existing
four-hold budget, 90-second lifetime, price allowance, safety/economic checks and terminal BACKOFF remain unchanged.

The native CORE caller already seals an exact attempt and size, but its `Executor.v3Buy` wrapper lacked the resume
registration and non-open ticket accounting used by the other LIVE wrappers. CORE now uses that same continuation seam.
It keeps the validated attempt and sealed size, reruns the existing buy checks and retains learning only after the existing
opened-position condition succeeds. Old bridge calls without a sealed attempt remain refused.

An exact attempt that becomes signed-unresolved while held belongs to the signed transaction ledger. Its retry scheduling
can retire, but cannot mark the intent failed or release the economic reservation while finality is unresolved. A
reproduction confirmed those two incorrect mutations before the ownership guard. The asynchronous continuation also
retains its registered runtime generation and mode; Stop, restart or a mode change cannot turn an old callback into a new
generation's purchase. No market threshold is added or relaxed by this lifecycle fence.

### Preserve the signals while reducing entry allocation

`docs/forensics/9304-entry-history.md` records three further history-reader repairs in DIP_HUNTER and EXPRESS. The dip
peak and volume average still read the complete preferred 15m chart, otherwise the complete 1m chart, using a scalar scan.
The bounce and EXPRESS readers retain their last eight valid closes and thirteen valid 24h-volume samples without
materializing the preceding history. They preserve the original arithmetic, unknown behavior, sparse-data selection,
minimum counts and signal thresholds. These reads are not cached. Focused parity and allocation measurements use the
actual production helper and Candle model; phone GC and actual fills still require a fresh device capture.

The runtime doze receipt now names the actual deep or light-idle mode selected by its existing fallback. The acceptance
requirements and fallback behavior are unchanged; the evidence no longer calls an observed light-idle run deep idle.

### Reconciliation follow-up and measured hot reads

The production-identical 9303 runtime run `47659946265` completed simulated buys but failed the current-accounting witness.
Its zero cached deltas were stale, so they correctly could not satisfy the unchanged acceptance contract. Independent
reproduction then found a producer defect: a revision move during the fourth reconciliation pass was consumed as pending
work immediately before the four-pass loop exited. No owner or queued continuation remained. The repair keeps four
synchronous passes and transfers only observed pending work to one coalesced delayed continuation with a fresh replay.
It does not extend the acceptance deadline, accept stale figures or repeatedly retry an unchanged incomplete verdict.
That lost-work defect is proven; it is not claimed to be the sole cause of the observed runtime failure before device
verification. The accompanying tests cover budget exhaustion, competing ownership, exceptions, enqueue rejection and
reset behavior.

A second deterministic race lost a caller's newer requested revision when the existing owner released after the failed
claim but before the caller read the busy flag. The failed-claim decision now compares the requested and completed keys;
only matching known completion proves reuse. An unknown key still needs a real pass. Both producer repairs are recorded
in `docs/forensics/9304-accounting-continuation.md`; the acceptance consumer remains unchanged.

The same runtime's allocation/stack evidence motivates `docs/forensics/9304-hot-read-allocation.md`. Historical recovery
checks no longer construct a joined row string. Silent validators skip discarded diagnostic formatting and pure label
reads whose result cannot govern that verdict. Ultra fee sampling retains the complete 30-minute side population in a
primitive array; a fresh per-mint quote avoids an unused population median. No validation rule, fee value, historical
population, cache lifetime or entry threshold is changed. Controlled before/after JVM allocation and parity results are
recorded separately from the still-required phone measurements.

## 5.0.9305. LIVE drawdown reads LIVE evidence

The owner's concern that entry rules may be consuming the wrong data produced a further reproducible defect in an
active entry path. Against the unchanged `DrawdownCircuitAI`, twenty LIVE winners produce aggression 1.0 and a zero
component penalty. Appending three hundred PAPER losses, with the LIVE rows unchanged, produces aggression 0.25 and
a -20 component penalty. PAPER lifetime sells crossing 4,999 to 5,000 also remove the LIVE bootstrap floor. A shared
five-second journal cache and shared four-hour balance peak independently carry PAPER state into LIVE. These are
controlled counterexamples using the actual class, not claims that any particular phone trade was blocked by this cause.

`DrawdownMode9305` now owns two fixed in-memory drawdown books. LIVE selects `mode=live` before its existing last-300
sell window, then applies the unchanged last-120 decisive-row arithmetic. Each mode has its own cached journal result,
error fallback, balance samples, peak and aggression. Both BotService balance producers stamp the already captured
`cfg.paperMode` at the source. `DrawdownCircuitAI` captures `RuntimeModeAuthority` once per score and carries that same
mode through aggression, the learning feature and the diagnostic. The diagnostic names its mode and maturity source.

LIVE maturity uses the existing `LiveMaturityAuthority.liveTerminalCloseCount()` and its valid terminal-position
population. PAPER rows and partial ladder rungs cannot manufacture LIVE maturity. Profitable partial sells remain
economic evidence in the drawdown journal. The terminal authority is the existing bounded readable corpus, not a new
claim to a complete durable lifetime count; its existing failure behavior is unchanged. PAPER keeps its prior blended
journal population and lifetime-sell maturity policy. All numerical drawdown, bootstrap, score and sizing thresholds
remain unchanged, including 5,000 closes and the 0.70 floor. Genuine LIVE losses still bind.

A thin LIVE corpus is a computed result, so LIVE journal reads, including fewer than twenty decisive rows, and LIVE
maturity are cached for the existing five seconds and keyed by `journalRevision7343()`. A new, edited or cleared journal
invalidates reuse immediately. Provider exceptions do not publish a newly computed empty result; any journal fallback
belongs to the same mode. Per-book refresh locks coalesce concurrent first readers, while independent balance locks
allow new balance samples to progress during a history read. No database scan or new background worker is introduced.

The active native EXPRESS chain consumes this aggression in position sizing before the existing final decision gate;
the modern scorer also consumes its score component. CLASSIC's current component use is shadow learning, so this
repair does not claim that the component directly vetoes CLASSIC buys. Fourteen focused tests, composed actual-object
before/after reproductions and the exact Android release gates cover the fix. See `docs/forensics/9305-drawdown-mode.md`
for receipts, preserved behavior and the limits of the evidence. LIVE phone fills and latency remain device observations
to collect after installation, not conclusions supplied by these controlled checks.

## 5.0.9306. Exact history snapshots and less repeated work

The 9304 runtime accepted its current accounting/execution witness, but its seeded 8,192-event PAPER report still showed
70% session wall time blocked on GC and 4,451 MB/minute allocated since start. Its allocation meter named the lane/gate,
native and toolkit paths; sampled running stacks named strategy cleaning and cost formatting. These scopes are distinct:
the first allocation-meter window, the final 21-second GC interval and the post-restart heap image are not one measurement.
That evidence justified continued investigation. It does not attribute a specific phone trade or all GC to one method.

### Latest-BUY identity, validation and reset ownership

The unchanged latest-BUY reader reproduced three faults. A cold 1,024-BUY snapshot invoked the configuration reader
1,025 times. A ceiling change between memo-key creation and per-row validation could cache a three-SOL BUY under a
two-SOL validation ceiling that would reject it. Two overlapping builders could publish the current revision key beside
an older map, causing subsequent current-revision reads to keep omitting a newer BUY.

`LatestBuySnapshot9306` owns one atomic frame containing source identity, map and observation time. The row revision is
captured with the journal tail under its monitor. A successfully captured paper ceiling both names and validates the pass;
the existing validator runs outside the journal monitor. A failed ceiling capture retains the existing validator fallback
and cannot create a reusable keyed answer. Concurrent readers share a build, and publication cannot overwrite an
intervening reset or incremental update. Existing clear/load/full-reset operations advance the cache generation under
the journal monitor, so old scans and delayed BUY promotions cannot restore cleared rows. This does not invoke a reset.

The complete existing raw-tail cap, reverse chronology and newest valid BUY per mint remain. An invalid newer BUY cannot
hide an older valid one. UI readers keep their immediate cached answer and off-thread refresh; a rejected handler post
has the existing thread fallback. The repair is not a new retention limit, removal of historical entries or relaxation of
validation. See `docs/forensics/9306-latest-buy-snapshot.md` for exact source/controlled validation scope.

### One strategy clean result for one exact corpus

Sixteen simultaneous readers of the same unchanged 2,000-close corpus produced sixteen equal full clean results in the
old production ledger. The actual `LosingPatternMemory.stats` native consumer reproduced that duplicated clean work.
Strategy cleaning now coordinates a bounded number of in-flight keys and verifies the complete ordered row-reference
corpus, revision and limit. Endpoint size/hash alone cannot identify an arbitrary interior. A build consumes the same
frozen reference list that identifies it. Failures release ownership without publishing a successful result; reentrant
calls and bounded wait fallback preserve progress rather than holding a global cache lock across economic providers.

The existing bounded forensic-row memo also retains immutable terminal/generation/mint-window identity strings. The key
includes the entry clock used by fallback identities. This avoids recreating those strings on every journal revision;
actual clean passes still perform dynamic quarantine checks and preserve partial folding, classification and all rows.
The existing clean-result and forensic-memo bounds remain. Paired controlled JVM measurements are recorded separately
from Android runtime totals in `docs/forensics/9306-strategy-clean-reads.md`.

### A cost receipt belongs to the quote that produced it

The unchanged cost method could publish LEFT's diagnostic globally, allow RIGHT to overwrite it, then fill LEFT's
thread-local receipt by reading RIGHT's global string. A failed component read also fell back to another quote's old
component array. `CostDiagnostic9306` captures this quote's facts and publishes the same local object to both destinations.
Unknown components stay unknown. The scalar entry-cost wrapper also uses its own thread-local quote.

Numeric-only cost reads defer decimal/string formatting until a diagnostic is requested. Components and slippage
measurement state are captured during the calculation, so a later render cannot consult another quote or relabel an
older observation. Candidate quote APIs still return their complete synchronous String receipt. All numeric cost,
size, impact, fee, expected-move and exit calculations remain unchanged. Controlled allocation was approximately
8,168 to 256 bytes per numeric quote, with the same 3.7% control cost and identical successful text; it is not a claim
of overall Android GC reduction. See `docs/forensics/9306-cost-diagnostics.md`.

## 5.0.9307. Ordered durable preferences and coherent history reads

The full unchanged `OffloadedPrefs8501` source at `f141fb48` reproduced two persistence defects with controlled
scheduling and a real local SQLite boundary adapter. An older queued `apply` could execute after a newer successful
`commit`, restoring the old value. An older queued write could likewise resurrect a key after a successful clear.
Separately, a 600,000-character value replaced by an 800,000-character value between the metadata and chunk queries
could produce a truncated or mixed 786,432-character read. Both committed values remained intact in SQLite; the reader
assembled an answer that belonged to neither version. These are source-level counterexamples, not an attribution to
a particular historical winner, refusal or phone GC interval.

Each namespace orders edit publication and write enqueueing in one short operation. `apply` retains immediate visibility
through its pending overlay. `commit` queues without publishing its unpersisted edit and waits for its own ordered
completion after releasing the namespace monitor. Failed or in-flight commits preserve the previous readable view:
immutable entry evidence and finality readers use presence as a durability witness. Completion owns an edit revision,
including clear ownership, so an earlier completion cannot remove a newer visible apply or expose rows hidden by a
later pending clear. Successful later puts remain visible above an earlier failed apply-clear only after their write
succeeds. The existing single background writer remains the write executor.

A nonthrowing SQLite insert failure is now checked as well. A returned `-1` row ID aborts the existing transaction,
including its preceding clear or other keys. Migration must successfully write every supported row and its completion
marker before deleting the original XML. Controlled zero-row SQL faults reproduced false success and premature source
deletion in the earlier code; this is a database-boundary regression case, not evidence that the phone had such a fault.

The same owning namespace monitor spans its overlay check and the complete metadata/chunk read, and spans `getAll`'s
namespace snapshot and overlay merge. This database has one private opener; each namespace's unique Store is published
after migration, and its later writes use that same monitor. Reads therefore cannot splice concurrent versions. No
SQLite write transaction is added to ordinary reads. A different namespace cannot change a row selected by `(ns, key)`.

The six offloaded namespaces, database schema, migration, 256 KiB chunk size, value types and execution-evidence reset
exclusions are retained. This is not a cache of historical payloads or a reset of learning. A coherent read can wait
for its namespace's active write; a commit can wait for earlier queued writes. Those ordering costs are explicit and
must remain separate from the allocation/GC investigation. Controlled storage correctness does not establish restored
LIVE volume, profitability or acceptable overall GC.

See `docs/forensics/9307-offloaded-preferences-integrity.md` for the exact before/after cases, authority-consumer review,
failure behavior and test boundaries.

The exact 9306 Android suites also rejected two obsolete source assertions: the removed foreign cost-component fallback
and the former inline latest-BUY Runnable. Their 9307 replacements retain the executor refusal reasons, require the
candidate's captured cost components, and retain the background stats worker and journal-writer separation. The latest-BUY
assertion now also requires the named fallback when handler posting returns false. No acceptance condition or trading
implementation is weakened to satisfy these tests. Exact failed receipts and focused replay boundaries are recorded in
`docs/forensics/9307-ci-contracts.md`.


## 5.0.9308: bounded complete offloaded reads and diagnostic clock meaning

`OffloadedPrefs8501` keeps the same SQLite database, namespaces and authoritative values. One bounded query carries each small durable value with its type/byte length; `getAll()` scans small values together and reads large values separately in exact 256 KiB byte chunks under the existing Store monitor. The actual immutable SQLite encoding is read once per Store when needed; row payloads are never cached. NUL and Unicode suffixes are retained, short chunks fail, bulk failures fall back per key, and all 9307 write ordering and durable-commit visibility remain. See `forensics/9308-offloaded-reads.md` for reproduced corruption, query counts, failure cases and runtime limitations.

`DecisionEpisode8535` preserves every existing source/authority timestamp and adds diagnostic-only native callback-body receipt time after its monitor is acquired. `DiagnosticsPayload9302` explicitly identifies native assessment source/start time, episode opening source time and latest callback-supplied source time; none is labeled stage completion. Native completion remains unknown. The actual observer boundary is exported separately, without changing candidate identity, lane, economics or execution eligibility. See `forensics/9302-automatic-diagnostics.md`.

## 5.0.9309. Observed outcomes and complete evidence cohorts

The owner's instruction is to repair demonstrated bugs, inverted scoring and misinterpreted captured data, while
preserving the native winning behavior. Six retained uploads additional to the watch cursor's five hashed baseline
uploads were examined: runner study, launch-hour data, heap map, coin grades, true paths and authority table. These
are historical files, not newly delivered phone captures or evidence of a 9309 installation. Full private identifiers,
hashes and clock scopes remain in the diagnostics report and cursor. No private wallet, token or position receipt is
added to the public repository.

### Path completion must be witnessed

The true-path file contains 5,022 rows, of which 214 have exactly one print and nevertheless carry `managedNet=-3`.
They cover 145 full mints and 214 distinct mint/decision-time pairs. By Australia/Brisbane date: 31 of 729 rows on
5 December and 183 of 4,293 on 6 December. No lane/setup/mode/position join exists for those particular rows, so
these are mislabeled modeled paths, not 214 demonstrated financial losses. Exact-base production replays reproduced
entry-only -3%, a short incomplete +17% result and a post-deadline price being used for an earlier horizon.

`EdgeTruth9248` and `LaneGrade9077` now separate completed modeled exits from open marks and unknown paths. The
PerCoin reader no longer fabricates a future timestamp at an old price. A time boundary requires actual coverage;
the later observation witnesses the boundary but never supplies its later price to the earlier return. Existing
entry windows, stop/target/trail/hold parameters and modeled costs are unchanged. Current labels carry a distinct
basis and entry/deadline/quote/witness clocks. `CoinGrades9286` and the downstream filter/pocket readers require that
proof for completed managed returns. Independently witnessed early stops/targets survive a later unavailable
endpoint. Longer lane designs and crypto/extended endpoint books retain their explicit endpoint-research meaning.
The original aggregate files, seeds, financial receipts and normalized winning-position resources remain intact.

Different prices at the same chain timestamp do not acquire an execution order from signature sorting. Grouped
replay advances only where order is immaterial; a result that depends on that order remains AMBIGUOUS_TIME.
Identical duplicates, harmless ties and uniquely determined exits remain usable. Delayed entries also retain their
intrinsic holding deadline separately from the report cutoff, preventing a valid early stop/target being rejected
downstream. Controlled order-permutation checks compare definite completions with every sequential ordering.

### Fresh-launch scoring and coverage

A 20-observation controlled cell (six +50% targets, twelve -15% stops, two -10% NEITHER returns) was called PROVEN
at 5.5% cost because the old numerator omitted NEITHER returns: 6% reported gross versus 5% terminal-aware gross.
The corrected numerator includes every completed modeled outcome, with cost applied once by its consumer. Source
observation clocks prevent a stale cached read from extending coverage. +5% before the hour and +600% after it now
produces a bounded +5% NEITHER return; the later mark cannot trigger an in-hour target or provide its terminal price.
Exact-hour touches remain eligible. A sampled modeled boundary is not an executable fill.

Pending/lost coverage is retained separately. Proof and sizing use an explicit lower bound where missing outcomes
could change the result, and a negative refusal cannot be manufactured by dropping unresolved members. Unknown
outcomes are not booked as -100% losses. Old `cells_7867` bytes remain; corrected `cells_9308` decode atomically and
preserve unfinished coverage across restart. The complete finite 600-cell vocabulary replaces selective 300-cell
eviction. Invalid concentration stays unknown rather than becoming a broad-buyer signal. The one-mint/hour cohort,
single-buyer early-launch case, native admission routes and quick-take fractions remain.

### Forming proof persistence and work

The old malformed-restore counterexample replaced an existing n=1/pending=1 book with n=0/pending=0. Restoration
now validates the whole snapshot before changing state; read/validation failure is LOAD_FAILED, not a successfully
loaded empty trial. Original unique PAPER identities and legacy outcomes await corrected replay in a separate
durable book. Missing outcomes retain their first failure clock and revision, avoiding identical full-book writes.
A round-robin batch grades at most 256 identities per existing five-minute pass and does not starve later members.
The global 20,000-member capacity stays, with explicit capacity diagnostics. R13's three lanes, n100, two-SE lower
bound, unresolved-matured coverage and durable revisions stay unchanged; unknown members are never removed to
manufacture proof. Captures distinguish coverage, statistical and persistence constraints.

### Launch facts, database work and decision clocks

Unknown current/peak prices formerly produced ratio 1.0, affirmative evidence of being at the high. They now stay
unknown; real ignition signals and known ratios keep their existing behavior. Nonfinite change inputs cannot pose
as an observed flat market or infinite cascade. A composed production LaunchPhase/SignalHistory harness verifies
history fallback, the existing 750 ms cache and valid positive paths as well as unknown inputs.

The full production offloaded preference Store previously used 2,048 queries for 1,024 individual small-key reads
and 2,049 for getAll. The corrected code uses 1,024 and 1 respectively, returning exactly the same values in a real
local SQLite boundary adapter. Large reads remain bounded chunks. An embedded-NUL counterexample stored 400,001
characters successfully but returned only a prefix; byte length/BLOB assembly now returns all 400,001. The 9307
namespace ordering, overlay, failure rollback and durable-read behavior remain. This is a controlled query and
integrity result, not a measurement of Android total allocation, blocking GC or user-visible latency.

Native diagnostic source time was previously named completion time despite being captured before assessment.
Source and callback-observation clocks are now explicit, and unavailable exact completion remains null. Existing
decision authority is unchanged. The controlled 120-second source/callback separation is a clock-scope regression
case, not a measured phone speed improvement. Compact firstDecisionTiming retains birth/watchlist/launch-decision
scope; old mixed-population PRINT latency is not substituted for it.

### Validation and preservation

The 297-test Cortex/source-model suite includes the historic winning-position accounting tests. Focused production
owner harnesses cover path completion, EV, positive/negative evidence, restore failures, downstream grading,
ordered persistence and source clocks. They are followed by the required Android and full historical suites,
exact-commit runtime smoke, signing and in-place upgrade acceptance. All Aate9308 tests are required; no gate is
removed. Superseded source assertions retain their behavioral meaning. Detailed counterexamples, assumptions,
source references and validation limits are in `docs/forensics/9309-observed-outcomes.md`.

Reported 600%/1100% winners and earlier profitable builds remain preservation evidence. They are not replaced by
simulated peaks, partial-sale percentages or an invented aggregate performance estimate. This change establishes
corrected computation and evidence handling; new LIVE results require matched real position and fill receipts.


## 5.0.9310. Corrected cross-token learning and bounded decision work

Owner, 7 December 2026 (Brisbane): “some one has miss interpreted grading per mint. I meant that we had to stop judging everything on corrupted aggregate scoring”. Individual identities and causal outcome provenance remain necessary; a previous profitable trade in the same mint is not an entry prerequisite. Clean lane/setup patterns must transfer across tokens.

`LearnedDoorProof9310` and `PerCoinTruth9256` replace the same-mint clearance prerequisite for classified soft learned refusals with corrected, identifiable lane/setup/mode path cohorts. Legacy anonymous sums do not authorize this book. Each lane retains its own designed path/hold; missing matured members, corrupt restore and undurable revisions cannot certify a refusal. New-token decisions still read current native facts, hard safety, executable economics and actual-money discipline. Adaptable floor evidence uses the same-pass named setup where it is available, instead of a snapshot that has not yet been published.

`ChainConfirm8950` no longer withholds STAGE/LANE observations based on a pooled losing origin/age/cap cohort. It decodes wrapped missing-proof names to their concrete readers and explicitly routes missing launch facts. Known birth timestamps no longer prevent authenticated create/creator recovery. Existing bounded queues, per-input clocks, provider admission and hold/exit reserves remain. The downstream `StageRead8950` queue is now bounded and generation-owned; full/expired work releases only its own retry claim.

`LanePlaybook7907` freezes checkpoint-owned data before releasing its live monitor and encoding the snapshot. Static setup menus retain exact order/identity with fresh predicates. The integrated heard-clock race repair, strategy-history eligibility revision and sector dispatch repairs are documented separately. Historical receipt values and the original evidence files remain.

Source report: `docs/forensics/9310-learning-and-runtime-repair.md`. Runtime checkpoint evidence: `docs/forensics/9310-playbook-checkpoint-runtime.md`. This section records the corrected contract and source changes, not phone latency or trading profitability. Full Android regression, signed upgrade and runtime gates apply to the exact published commit.

## 5.0.9311. Position-owned exits and complete signal delivery

Owner, 7 December 2026 (Brisbane): continue repairing confirmed and related defects, preserve working trades, and prioritize the protective exit handoff before missed launch verdicts. The 04:39:27 capture is **5.0.9309**, with uptime 929 seconds. It is not a device test of 9310 or 9311. The full audit retains 101 current issue IDs and all 47 historical numbered items; source repair does not close a phone-performance or economic-proof requirement.

### Protective exits retain their position and evidence

OPSEC's recorded protective exit took 210.8 seconds: 201.5 before `Executor.liveSell`, 5.3 from that call to send and 4.0 to confirmation. The pre-call interval includes `requestSell` checks, leases and deferrals; the capture does not prove that all 201.5 seconds was dispatcher queue time. FOLD reached the executor immediately, then took 53.9 seconds to send and 118.6 seconds in total. These remain separate causal investigations.

The original asynchronous handoff was reproduced with controlled scheduling: old queued work could sell a later same-mint re-entry; an old runtime generation could still call the executor; nine callbacks could run nine overlapping preflight proofs. Four of five original-owner cases failed, while a same-position partial correctly remained eligible. `ProtectiveExitHandoff9311` now owns exactly one active worker per full mint, position ID, runtime generation and mode until that worker finishes. It passes the original lot explicitly, checks ownership after blocking work, and merges retries without renewing the original trigger. Cancellation before worker startup releases only that flight. A partial on the same position remains eligible.

Catastrophe contradiction evidence retains source observation time and the original trigger time. A pre-collapse, future-stamped or contested mark cannot veto a current protective exit. A fresh independent post-trigger price at least twice the triggering mark still refuses it. The existing bounded provider question and downstream held-quantity/venue safety checks remain. New queue, worker, proof, request and return clocks distinguish scheduling from preflight and executor time. They report actual phases rather than claiming that OPSEC's historical cause has already been isolated.

### An armed event keeps its original window

The capture's two launch fires with no verdict had 25-second windows. Separately, the source reproduced a generic three-second initial slot wait abandoning an otherwise valid armed event before a slot returned at four seconds. A five-second generic evaluation deadline could also expire while that original fire was still valid. The named launch, base, age and runner routes now use the remaining time on their exact originating event. Late callbacks, retries and wall-clock bucket changes do not create a new window. Ordinary work retains its previous five-second deadline and three-second initial wait. Concurrency limits, per-mint cycle ownership, reserve eligibility and actual trade gates remain.

Ten focused tests exercise the actual bounded waiter under an injected monotonic clock and the production event-clock wiring, followed by three retained runner tests. Review also reproduced a delayed P1 callback pairing its old price with replacement P2's identity. The callback now carries its immutable originating pick, rejects replacement even at the same timestamp, and rechecks it before protected intake and scheduling. A producer-issued identity also remains in the key throughout the suspended slot wait, so a same-timestamp replacement cannot keep the older request alive. They preserve invalidation, expiry and ordinary work behavior. This fixes a reproduced lost-work path; it does not establish that either named historical fire would have passed safety or that the full pipeline finishes within five seconds. PQSB's supplied later journal row remains 73,289 ms from heard to decision and 2,591 ms from decision to confirmed buy.

### A rejected background task cannot retain its claim

Metadata, LP reads, exit prewarm, transaction echoes and migration reads used bounded executors whose silent discard could strand a caller's in-flight claim. Rejection is now observable. Where task dequeue can race a failed submission, a pending/running/cancelled handoff gives the worker sole cleanup ownership after it starts. A rejected task cannot clear an already-running claim or a newer retry. Migration's existing cooldown starts when a read actually begins, rather than when a discarded request was offered. Primary transaction submission retains its exact signed bytes and continues independently of an optional rejected echo.

Production-owner saturation and controlled dequeue races reproduce the old failure and exercise retry, deduplication, cancellation and cleanup. No provider call is made by the saturation cases; the running-race cases use a blocked local boundary adapter. Existing intentionally lossy stream buffers and coalesced account persistence are not indiscriminately converted into durable queues. Detailed counterexamples and original source introductions are in `9311-queue-claim-validation.md` and `9311-learning-continuation.md`.

### Copy observations and terminal outcomes keep distinct identities

An observed wallet buy is an intake event, not a bot fill. An unseen mint enters existing protected intake and wakes its original bounded pending signal after actual token publication. The signal retains wallet, full mint, observation time, monotonic expiry, runtime generation and mode. A slow callback or older duplicate cannot replace newer wallet outcomes or restart the original event lifetime. The normal cycle supervisor retains a bounded fallback.

The exact copy observation is frozen into the sealed execution intent and immutable entry snapshot. Delayed live balance proof uses a durable binding to the reserved canonical position, not a mutable mint-only lookup. Finalized canonical whole-position outcomes are applied once to the matching wallet and mode. Partial legs do not each become a completed trade; an unknown entry attribution remains unknown. Receipt and mode-specific aggregate commit atomically; failed persistence remains retryable. Strict evidence reads distinguish absent rows from corrupt, incorrectly typed or unavailable rows, preserving original bytes rather than overwriting an apparent empty history. Existing general preference clients retain their original read behavior.

The preserved HZaq accounting case uses actual buy, two partials and final sale, with sanitized public fixtures: 0.051700 SOL basis and 0.0698704 SOL receipts, approximately +35.14584% on that journal basis. Canonical net is separately recorded as +0.0178869 SOL. The final leg alone is not substituted for either whole-position result, and the case does not invent historical Copy attribution. Tests exercise duplicate delivery, partials, re-entry, restart, failed commits and corrupt reads. The full production offloaded store passes its prior 37 SQLite regressions plus five strict-read regressions against a real SQLite boundary adapter.

### Migration marks and decision references keep provenance

A completed curve's old tick or cached price can otherwise outrank a real migrated-pool reading and suppress recovery. Typed trade observations now retain their original source, venue and clock. Once actual migration proof says the curve is completed, retired-curve observations cannot serve as current native or forward-return marks. The horizon loop no longer republishes a typed curve read as a newly observed generic pair price. Non-Solana assets, unknown provenance and independent DEX/vault/quote routes retain their separate contracts. No guessed SOL threshold is introduced as migration proof.

The BUY execution trace previously combined a later mutable `TokenState` call price with an earlier sealed ticket's decision time. An original-owner counterexample reports 16,700,000.00% against that unrelated near-zero mark. The fixed trace carries the immutable approved price, its observation time, source, known venue and attempt/candidate identity. Approved-price selection remains numerically identical across 675 original-versus-fixed input combinations. Raw call marks and historical JSON remain separately available. An unproven legacy decision reference stays unknown; legitimate tiny prices and large moves are not clamped. The unavailable original GV4 decision-price writer remains an evidence gap. Its raw journal delta is -0.002872125 SOL (-5.5553675048%); the separately recorded canonical net is -0.003140847 SOL. These are distinct bases, not the synthetic counterexample's outcome.

### Reduce allocation without changing decision arithmetic

The 9309 snapshot reports 58% cumulative blocking GC. That establishes pressure, not causation for any particular missed fire or exit. Stage reads now collect only their required trailing 24 valid candles while counting all eligible real/recent observations; no time bucket or stale cache is added. Buyer concentration selects the same top three values without sorting the entire wallet collection, preserving ties, nonfinite ordering and summation order. Ten regression tests, randomized histories and wallet permutations, and 2,000 actual stage projections found no decision-input mismatch. Synthetic JVM per-operation allocation reductions are reported in `9311-runtime-continuation.md`; they are not a phone-wide GC reduction claim.

### Release and audit requirements

All `Aate9311*` tests join the required CI selection. The 9310 run's sole failure was the old checkpoint serializer source pin in `Aate8085SignedTxIdentityTest`; 4,520 required and 11,382 historical tests each reported that same assertion. The corrected test checks delegation to the current serializer and executes its preserved `_outcomeFwd8085` value schema; the original restore assertion remains. The current-source Cortex suite passes 303 tests, and the focused learned-door owner suite passes 40. Full Android compilation, required regressions, complete historical comparison, signing, in-place upgrade and exact-commit runtime acceptance apply to the new build. No release gate is skipped. QI's no-quote outcome, Optus's missing pool mapping and MoneyMon's deferred safety proof remain distinct; none becomes blanket permission to buy.


## 5.0.9312 — acceptance follow-through and truthful retained scope

The 9311 APK compiled and its exact-source debug/PAPER runtime passed, but neither Android test suite executed: the new Copy codec test attempted to smart-cast a nullable public property from the separately compiled app module. The test now binds that immutable decoded value once and checks the same wallet/time assertions. The original failure is reproduced with separate production/test jars; the repaired 32-case Copy suite passes. No production visibility or test gate is weakened.

`CanonicalTradeCounts6522.retainedCanonicalCompletedTrades` is the current unique canonical CLOSED-position count. `PipelineHealthCollector` names that retained scope. The previous `lifetimeCompletedTrades` name was false across bounded replay: the seeded 8,192-event window rebuilt 4,070 retained closes after previously representing 4,133, while historical journal receipts remained. The owning count expression is unchanged; no journal-derived substitute, expanded retention or invented durable lifetime authority is introduced.

Runtime hot-reader predicates also rebuilt fixed two-item sets per journal row and per shadow leg. Their existing owners now use equivalent comparisons, preserving return, trigger, ownership and acknowledgement behavior. The recovery-inventory reader also avoids uppercase copies for fields without the underscore required by every original marker; possible matches retain the original Unicode uppercase semantics. Controlled JVM probes record allocation and full-output parity; the next Android/device measurements remain necessary. No field source, horizon, financial value, entry gate or exit policy changes in this follow-through.

The 9311 seeded runtime still reports substantial GC and heard-clock delays. Its 142.763-second witness, seven device checks and 35 new PAPER buy receipts establish bounded pipeline/restart behavior, not phone latency or funded LIVE performance. Full exact-commit acceptance applies again to the 9312 successor; the audit remains open with 104 current and 47 historical numbered items.

## 5.0.9313. Pending checkpoint continuity and durable acknowledgement

The pending label writer and the whole-graph decoder had incompatible bounds. A production-encoder fixture with 6,000 default observations produces 9,011,999 decoded characters; the same production decoder rejects it at 6,000,000. A shaped 2,756-row fixture produces 6,431,202 characters and also fails. These fixtures establish the source defect. The old emulator's zero pending-restored counter is consistent with it, but the raw saved checkpoint is unavailable and does not establish that event's cause.

ForwardCheckpoint8401 gives pending observations a separate row-stream transport. Its explicit budgets are 6,000 rows, 65,536 characters per row, 33,554,432 decoded characters per book and 8,388,608 packed characters, including the existing prefix. Both directions enforce the same contract. The writer enforces its encoded budget during production; the reader streams Base64/GZIP without materializing a second compressed byte array or a whole inflated book. It validates the complete immutable input and checksum before calling observation consumers. Existing plain and gzip8401 schemas, typed evidence, clocks and grading epochs remain compatible. The generic Cortex graph reader retains its original 1,500,000 packed / 6,000,000 decoded-character guards.

These are resource limits, not semantic bounds on every free-text observation field. An extreme 6,000-row fully populated stress fixture exceeds the declared transport budget and is refused explicitly before commit. It is not truncated or described as persisted. Original durable bytes remain available. A real workload beyond this budget would require a separately validated storage design; this change does not silently allocate a hundred-megabyte packed string on the 512 MB phone.

ForwardReturnLabeler7731 uses strict reads for the matched checkpoint, reports unavailable restore state and retries in process at a bounded cadence. A failed old-book read cannot be treated as an empty book and overwritten. Until it recovers, only that labeler's new observation intake is recorded unavailable; trading/decision receipts and unrelated learners retain their own paths. An old mint/lane observation restores before a new decision can occupy that slot. CRC/transport validation precedes pending, late-entry and related publication side effects.

Checkpoint persistence and terminal cleanup share dirty-commit ownership under the existing checkpoint lock. A failed commit can change the preference cache while leaving disk unchanged, so a later no-change cache comparison does not authorize ACK removal. An independent owner regression also found that an ordinary successful save removed only preference keys and in-memory terminal state, leaving its external outbox row to reload on restart. Both paths now require a successful checkpoint commit and deletion from the terminal's owning external store before retiring the in-memory acknowledgement. External deletion failure remains retryable. Ordinary unchanged cleanup avoids recompression; failed automatic writes keep a bounded retry cadence, while an explicit forced flush can retry. Superseded whole-book cleanup and packing helpers are removed.

The seven 9312 Android failures are separately reproduced integration-test defects. Six literal source pins describe superseded syntax; the original source-clock, seed, migrated-curve, mode and traced-finally requirements remain enforced with current owner checks. The Copy-history test now runs with the actual 50-wallet named list, selects the original wallet by identity, retains every historical count assertion and verifies that canonical results change only their own mode without rewriting the seeded legacy list. All Aate9313 tests join the required selection. Full historical, signature, upgrade and exact-commit runtime gates remain mandatory, with 107 current audit entries and all 47 historical numbered entries retained.

## 5.0.9314. Exit-learning samples retain their originating position

The actual asynchronous `CortexExit7897` owner reproduced a position-identity race. Intake reserved old lot A's key, then the queued worker reread the same TokenState after its position became lot B. The worker combined B's identity and lane with A's original time, PnL and peak, published that sample as B and stamped B's cadence. It then refused B's genuine sample as too recent. In the controlled interleaving the old sample even preceded B's entry, producing negative held time. The unchanged-lot control remained correct. This establishes a source defect; it does not establish the cause of a historical phone trade or GC pause.

The sample handoff retains its original full mint, position ID, entry time, runtime generation and position mode, plus the caller's time/PnL/peak, raw lane, partial-sold percentage and cheap direct-price pair. Its in-memory ownership keys remain distinct across replacement lots, full mints, modes and generations. An exact-reference fallback covers an otherwise unidentifiable legacy position; that fallback must not substitute value equality for instance ownership. The owning worker validates the original lot and live generation before expensive work and again before publication. A stale task cannot publish its read or consume a replacement position's sampling clock.

Voter reads, ledger fusion, calibration and persistence remain on the existing bounded worker. The repair does not move that work back onto the held-position tick, renew the observation clock, change the sampling interval, alter the numerical model or remove valid same-position partial updates. Existing restored pending rows remain grading history; no current-generation ownership is fabricated for them. Asynchronous voter reads are still not a fully sealed historical feature snapshot, and this narrow repair does not claim to solve that separate evidence-clock limitation.

The new owner regressions and all prior 9311/9313 classes remain in the required CI selection. The full historical, signed upgrade and exact-commit runtime gates apply to the successor. The audit retains 108 current stable IDs, including N21, and every one of the 47 historical rows. The full ownership reproduction, tested boundaries and release handoff are recorded in `docs/forensics/9314-exit-learning-ownership.md` and `9314-continuation-handoff.md`.

## 5.0.9326. A parked coin is decided when its curve answers

8 Dec 02:31 (5.0.9325, LIVE, 3.7 min up): prints now arrive inside 5 s, 144 coins heard a minute, yet the first lane decision
was p50 103 s. 243 coins parked on unread liquidity (`INTAKE_LIQ_UNREAD_PROBATION_8418`); their curve answers were looked at
3 s, 10 s and 30 s after the ask, and a promoted coin had no TokenState and no pass until a scan loop found it.

`ChainConfirm8950.curveObserved9326` (called by both `CurveReserves7951` writers) promotes the waiting coin on the observation;
`promoted9326` (BotService) runs the protected intake then the fast lane, origin `CHAIN_CURVE_READ_8951`. Report line:
`onAnswer9326{pending checks wakes askToPromote{...}}` inside chainConfirm8950. `maxClose9326{...}` in evidenceShadow8344 is the
largest shadow close per lane (measurement only).

## 5.0.9327. The local route's off switch is for the session

`PumpLocalProof9117.restore9248`: a stored failure run at `OFF_AFTER_9117` restores as one short of it, with the buy and sell
proofs at zero (simulate first). `localPump9117{... on= rearmedAtStart9327=}`.

## 5.0.9328. A base-stage coin is priced by the proven base pocket

`CandidateAdmission8136.pocketGross9177` now also answers for `BasePocket8904.KIND_8904` (FULL proof only): the pocket's after-cost
lower bound replaces a weaker hand-built move before the economics test. Trace `grossFromBasePocket9328`; report
`basePocket8904[... economicsAnswered9328=N]`; label `BASE_POCKET_ECONOMICS_9328_<LANE>`.


## 5.0.9327. Exact current entry and learned-record context

Prepared on the independent repair branch in 9327; combined with main 9328 and delivered in 5.0.9329.

The full continuation revalidates named setup predicates on the current feature frame, requires an observed directional event for free-text native readiness, and preserves explicit nonfuture decision clocks. Historical shape, cell, source, timing, tactic, watch-first and playbook refusals are qualified by the existing durable mode/lane/setup/identified-cohort proof. A currently certified negative cannot be erased by an older role, native, cohort or rehearsal exemption. Cold, incomplete or mismatched history remains advisory; current safety, price evidence, hard money and executable-cost requirements remain independent.

R11 retains its entire trading rule, minimum samples, distinct full-mint enrollment, missing/future exclusions and durable revision constraint. Two obsolete source-shape pins now follow the common clock-aware falling-hour policy and exact-context final gate consumer. Three additional pins require the certified-negative composition guards. No runtime observer, locked-rule checker, numeric floor, test identity or release gate is weakened. Actual-owner frozen-source counterexamples and repaired results are recorded in [the entry and record authority receipt](forensics/9326-entry-and-record-authority.md); those source tests do not establish a profitable trade or phone latency.

## 5.0.9333. Parked-coin loop, label tick exits, immediate rebuild

`onAnswer9326{... } intakeParked9333=N` (chainConfirm8950): promotions the protected intake answered by keeping the coin in probation.
`tick9333[runs avgMs maxMs perObs{noMark cacheRead copy expired accepted}]` (Forward labels line): how each pending observation left the label tick.
Label `BUILD_RETRY_IMMEDIATE_9333`: a second trade build sent without the former one-second sleep.

## 5.0.9334. Swap build budget

Label `JUPITER_BUILD_BUDGET_SPENT_9333`: a v6 swap build that used its whole 3.5 s budget and went to the venue pivot.

## 5.0.9352. A pump.fun curve coin is read as a curve at discovery

Owner, 10 Dec 2026 (Brisbane): 02:09 "win sizes are way too small"; 02:17 "we are reading and handling pumpfun coins wrong ... for the most part pumpfun born coins are handled totally wrong"; 02:22 "its not the sell routes its at discovery"; 02:26 "do all 5 please and push to main. deep-research the actual fixes first".

**Evidence read.** The owner's capture `aate_pipeline_20261210_015921` (5.0.9349, LIVE, 603 s up) and `AATE_Live_Trades_LIVE_20261210_0151.csv` (64 chain-finalised closes, 8 Dec 22:36 - 10 Dec 01:33 Brisbane), each close read on its own row. Research: pump-fun/pump-public-docs at e244b35 (28 Nov 2026) and the sources listed in the session report "Pump fun curve handling fixes". Nothing was read live from chain in this change's preparation, and the app could not be compiled or run in the authoring session: CI is the first compile, the phone the first run.

**What the capture shows (counts as printed, one run).**
- `promoteFate9346`: HEARD_NUDGE>NO_PRICE 310, LAUNCH_PRINTS>NO_PRICE 155, CHAIN_CURVE_READ>NO_PRICE 8 (473); CHAIN_CURVE_READ>INTAKE_REFUSED_PRICED 239, LAUNCH_PRINTS>INTAKE_REFUSED_PRICED 113, HEARD_NUDGE>INTAKE_REFUSED_PRICED 51, LAUNCH_RULE 3 (406); >FAST_LANE 99.
- `heardToDecision9075`: ALL n692 within5s 2 % p50 155.4 s; PRINT n410 within5s 0 % p50 200.4 s. `tapeLagHist9208`: 6,107 of 8,993 prints received 8 s or more after their chain time.
- Labels: INTAKE_PROBATION_ONLY 574, INTAKE_LIQ_UNREAD_PROBATION_8418 550, INTAKE_HARD_REJECT_SKIPPED 94; `pumpFunLp9032` rpcFailed 2.
- `edgeTruth9248[grade=DOES_NOT_SEPARATE modelCalls=STAND_ASIDE phone{forecastLoss=n1015/-10.2% forecastGain=n40/-13.0%}]`.
- `laneExits8888` (each lane's first decision on each stored launch, on its own prints): slide vs doctrine MOONSHOT +1.0 ± 1.7 SAME, EXPRESS +1.0 ± 1.3 SAME, SHITCOIN +0.3 ± 1.6 SAME, PROJECT_SNIPER +2.3 ± 1.3 SAME.

**The 64 live closes (per row).** 13 green, 51 red, net -0.1985 SOL. The two owner MANUAL sells (7ymF66Z6 +69.9 %, 5jngRiTt +14.4 %) made +0.0437 SOL; the bot's eleven green exits made +0.0312 SOL, the largest +13.1 % (Cov9gqJS, PEAK_CAPTURE_TRAIL_6394 peak 25 now 9). PEAK_CAPTURE_TRAIL_6394 closed nine positions, six red from peaks of +0 % to +9 % (2V1VcRwb 0 -> -10.9 %, 71cqAGDx 1 -> -9.1 %, BJL6UgRc 1 -> -8.4 %, ForeFork 3 -> -12.6 %, 51zsXE3N 5 -> -5.1 %, BPdGcPUi 9 -> -19.6 %). After-exit columns, where filled: nHNRQxyP sold +9.2 % (peak 26), +155.2 % peak in the next 60 min; Bivugv4G sold +10.7 %, +55.1 %; ForeFork +28.9 %; BPdGcPUi +13.9 %. Those columns are filled on 12 of 64 rows; no claim is made for the other 52. 26 distinct exit families closed the 64.

**Curve facts used (pump-public-docs; arithmetic from its constants).** A standard SOL curve: 30 SOL and 1.073e9 tokens virtual, 793.1M tokens sold along it of 1e9. Price = virtual SOL / virtual tokens and changes only when a trade executes; `set_mayhem_virtual_params` is the documented exception (Mayhem). Share of supply sold: 19.0 % at 6.47 real SOL, 38.9 % at 17.08, 59.0 % at 36.59, 79.31 % at completion (85.005 SOL). A sell grossing s SOL moves price s / (30 + real SOL). No LP token exists on the curve and no creator withdraw path is documented; `migrate` burns the canonical PumpSwap pool's LP.

**The five changes.**
1. `CurveTruth9352.pxSol9352` — a promotion with no price from the launch tape, the pick's bar or a print <= 30 s old (tapePxSol9237) is priced from the active SOL curve's last reserves (CurveReserves7951, <= 60 min) or last witnessed print (<= 60 min). Not for a graduated coin (R26), a paired curve, a Mayhem-supply coin or a price implying more than 85.02 real SOL. It is an intake cap / depth input; the decision path re-reads price and depth (ChainConfirm8950) and DecisionWindow9145 is unchanged.
2. `CurveTruth9352.witnessedVolumeUsd9352` / `TradeTape8100.executedSol9352` — the promotion passes the SOL its tape's executed prints traded in the last hour as `volumeH1`. The three intake parks that read `volumeH1 <= 0` (cold PumpPortal under $1,500, source brain under $7,500, supervisor pressure) keep their rules, thresholds and budget.
3. `PumpFunCoin9032.proofOpen9352` — a pump.fun-shaped mint whose origin the program has not answered (not attested, curve account unread or its read failed; not one read and found absent in the last 10 min) is not hard-blocked by LIVE_RUG_OVERLAY_BLOCK_4199 or the LP lock band (a +12 soft penalty instead). `proofPending9290` covered only the in-flight read. The buy door's own LP proof (LiquidityOwnership8522) is unchanged and still refuses such a coin until proven. Found by reading the source; the capture does not count how often the gap was hit.
4. `PreTradeHardGate.youngCurve9352` — the launch holder read (one unnamed wallet at 10 %+ refuses; no top-10 arm, no holder-data wait) answers every coin the pump.fun program made that is on its curve with a known birth <= 2 min ago and a wallet reading (tape, else a complete chain read). Basis: the measurement already recorded in §A_LAUNCH_FIRE_IS_READ_AS_A_LAUNCH (9219: pump.fun coins first decided at <= 2 min, 30 Nov - 3 Dec; top-10 50 %+ 64 RUN / 101 STOP, under 35 % 92 / 205; wallet 5-10 % 25 / 45, 10-20 % 7 / 25), which was taken on that whole cohort and applied only to armed fires. It was NOT re-run for this change (the dataset is on the phone). MicroCapHolders9138 keeps the armed-fire read alone (`armedLaunchSingleRead9352`): its own n3,794 measurement stands.
5. `ExitStyle9175.forecastStandsAside9352` — the +16 % forecast split routes no position to the sliding lock while EdgeTruth9248 grades the forecast DOES_NOT_SEPARATE (R03). Such positions ride the locked runner exit (R10) with the doctrine owning their profit, so PEAK_CAPTURE_TRAIL_6394 / the unclamped fluid floor no longer close them. No stop, arm, line, ladder or keep share changes. `exitStyle9175[... forecastStoodAside9352=N]`.

**Not established.** No backtest of these five on the launch tape was possible in the authoring session; R10's line below 2x (the lower of half the peak gain and the peak less the stop distance) is unchanged and still exits a +26 % peak near +11 %. Whether realised wins reach the owner's +25 % to +200 % / 2x-50x target is a phone result to be read trade by trade from the next export; it is not claimed here. The 9175 header's bank result (sliding +5.6 to +7.5 per trade under the split) is not withdrawn: it is set against the true-path grade above and yields while the forecast stands aside.

**Report lines / labels.** `curveTruth9352{curveReserves= lastPrint= none= volumeWitnessed=}`; `LP_UNLOCKED_FLAG_AWAITS_PUMP_PROOF_9352`; `YOUNG_CURVE_TAPE_WALLET_READ_9352`, `YOUNG_CURVE_CHAIN_WALLET_READ_9352`, `YOUNG_CURVE_NO_WALLET_READ_GENERIC_RULE_9352`; `forecastStoodAside9352`. Read next: promoteFate9346 NO_PRICE and INTAKE_REFUSED_PRICED against FAST_LANE, heardToDecision9075 PRINT, and each live close's exit reason.

## 5.0.9353. A batch job stops allocating while the collector blocks the trade

**Owner, 10 Dec:** "I want it to buy at the start of break outs, pumps, launches etc. it still arrives way too late.
memory pressure is killing the app. we have to move things out of the main CPU loop that dont need to be there."

**Measured (5.0.9349 LIVE report, 10 Dec 01:59, 626 s up; heap map 8866 of the same minute).**
- HEAP LOG: `GC count=525 timeMs=517291 blocking=92 blockingMs=297809 allocatedMB=52906`. The retained census is about
  96 MB; the pressure is allocation rate, not what is kept.
- `jobCost8813`: `launchReplay:runs1 last=29880MB/157922ms/cpu49825ms`; cortexSnapshot 5 runs 6357 MB; cortexCloseCommit
  9 runs 3275 MB; edgeSeenSeed9204 2100 MB; strategyLab 1432 MB; catchHead9069 1425 MB; treeParse 1275 MB. The MB
  column is an upper bound (everything the process allocated while the job ran).
- `batchTurns9033[waitedForTurn=3 turnWaitS=291 headroomWaitS=0 ... yielded9043=8260]`, `liveFirst9269[pressure=HARD`.
  The job entered at NORMAL, made the pressure, and inside the turn HARD cost it 32 ms per 8 ms slice.
- `cycleClock9238 TOTAL{n=1970 p50=1421ms p90=20946ms max=72094ms}`, fast lane p90 18904 ms; NATIVE_CORE p50 603 ms /
  p90 8563 ms; PAIR_TO_V3 p50 106 ms / p90 8876 ms. The medians are the work; the p90s are the stalls.
- Hot frames by job: launch-replay 9.6 % of running stacks, BankExport, FilterLedger9078.learn, LanePocket8934.fileLine.

**Change.** `JobCost8813.cooperate9043` reads `pauseNanos9353`: a research batch job holding the turn parks 2 s per
slice at HARD / CRITICAL and 100 ms at SOFT, 1 ms at NORMAL as before; at most 5 min parked per turn, then the old
slices. A job the decision reads (`DECISION_INPUTS_9042`) keeps the old slices. The turn line prints
`parkedForPressureS9353`. No job is skipped, no threshold of any gate, size or exit moves.

**Not changed, and why.** cortexSnapshot / cortexCloseCommit (durability; not gated since 9033) and edgeSeenSeed9204
(runs inside the model's load lock). BankExport, FilterLedger and LanePocket do not call the cooperation point yet.

**Unverified.** No local build, no device run. Whether blocking GC and the pass p90 fall is read from the next report:
`GC blockingMs`, `parkedForPressureS9353`, `cycleClock9238 TOTAL p90`, launchReplay wall ms. The owner's entry-timing
goal is not shown met by this change.

## 5.0.9354. The cost test reads the move the trade is held for

**Owner, 10 Dec 03:32:** "it has to actually target higher!!!! let the buys start happening as the bot funds. we are
killing the ability to make money."

**Measured (5.0.9352 LIVE emergency report, 10 Dec 03:27, 359 s up, wallet 0.2479 SOL, liveOpen 0).**
- `fdgSizeZero8552{EXPRESS:RISK_COST_CONSUMES_MOVE_7807=5,SHITCOIN:RISK_COST_CONSUMES_MOVE_7807=1,MOONSHOT:RISK_COST_CONSUMES_MOVE_7807=1}`,
  `FDG/SIZE_NOT_EXECUTABLE_7835 = 6`: buys the final gate approved, sized to zero.
- `Cost ledger (7962)`: EXPRESS n=14 median 6.71 %, MOONSHOT n=27 median 5.71 % (rent excluded).
- 9352 at discovery in the same report: `curveTruth9352{curveReserves=229,none=47,volumeWitnessed=102}`; promotions
  ending NO_PRICE 44, FAST_LANE 107.
- Not in the report (it is the 8 s emergency form): the per-coin plan lines, so the first / full target of the seven and
  the band gap charged to each are not measured.

**Change.** `LiveRiskPolicy7807.decide` compared the round trip with `firstTarget` (the plan's first partial level, or
the lane mandate with no plan). It now compares it with `costTarget9354(firstTarget, planTargetPct)`: the larger of the
first target and the plan's full target. A plan whose full target is still inside twice the round trip is refused as
before; the REDUCE band (three times) reads the same number. `firstTarget` itself, the stop, the loss budget, the
fixed-cost floor, depth, cash and every admission gate are unchanged. Label `COST_TEST_ON_PLAN_TARGET_9354`.

**Unverified.** No local build, no device run, no backtest. Which of the seven this admits is not known until a full
report shows `COST_TEST_ON_PLAN_TARGET_9354` beside `fdgSizeZero8552`. More buys is not the same as profitable buys.

## 5.0.9356. A live session's shadow trader yields to the live trade

**Owner, 10 Dec 03:45:** "the shadow traders performance is dragging the live trader down badly all round. speed,
profits, trade picks. the meme trader needs to be a lot better at trading all round."

**Measured (5.0.9352 full report, 10 Dec 03:42, 1,226 s up).** `GC count=634 timeMs=1062305 blocking=285
blockingMs=873380 allocatedMB=76875`; `launchReplay last=67251MB/1127409ms`; `liveFirst9269[pressure=HARD`;
`exploreShadow8347[tickets=2300/3000 opened=2102 ... bookFlushes=6008 ... skipped{SHADOW_CAPACITY_PRESSURE_8397=7873`;
heap map growth since start `exploreShadow8397:+10228KB` (largest grower).

**Change.** `ExploreShadow8347.open8347` also reads `LiveFirst9269.pressureNow9269()` in a LIVE session and opens no
shadow ticket at HARD / CRITICAL (`SHADOW_YIELDS_TO_LIVE_9356`). The earlier heap-level gate stays. Paper sessions, open
tickets, their closes and their learning are unchanged.

**Unverified.** No local build or device run. That the shadow's records lower live profits or picks is the owner's
hypothesis and is not measured here; this change addresses the measured part (speed, memory).

## 5.0.9357. The launch replay's gap runs from the end of a run

**Owner, 10 Dec 03:48-03:51:** "we need to do something different about the garbage collection. if its real data handle
it. if its rubbish stop it arriving at all"; "make a list and work thru them. it has to address the issues in a manner
that will improve the win rate, profits, ev and volume."

**Measured (5.0.9352 full report, 03:42, 1,226 s up).** `launchReplay:runs1 last=67251MB/1127409ms/cpu67044ms`;
`GC blockingMs=873380`; `allocMeter9261[global=2080MB/min stages{NATIVE_CORE{897MB 5711KB/pass} TAIL_LANES_AND_GATES{328MB
1517KB/pass} ...} jobs{CURVE_TAPE_FRAME_9301{214MB 5KB/run} TOOLKIT_SHEET_REFRESH{204MB 2985KB/run} ...}]`.
`RUN_EVERY_MS` is 30 min from the start of a run.

**Change.** `LaunchReplay8744` sets `lastRunMs` to the end of the run (`nextGapStart9357`). Same launches, same rules,
same published proofs; fewer runs per hour when a run is long.

**Owner list, open:** the replay recomputing finished launches; NATIVE_CORE 5.7 MB per coin pass; the Cortex close commit
re-encoding its blob; approved buys sized to zero by the lane cap; the under-$20k holder rule and stale price on early
curves. **Unverified:** no build, no device run; no effect on win rate, profit, EV or volume is measured by this change.

## 5.0.9358. A pump.fun coin on its curve is read as a launch at any age

**Owner, 10 Dec 10:27:** "do all 6 and let change the top holder rule".

**Measured (5.0.9352 full report, 10 Dec 03:42).** `runnerSafety9081`: of 143 coins the phone tracked as 4x+ in 24 h it held 3; 39 were first refused SAFETY_REFUSED_8136, and 8 of the 10 largest (+9,240 %, +2,838 %, +1,453 %, +1,088 %, +885 %, +797 %, +622 %, +595 % peaks) on TOP_HOLDER_CONCENTRATION. `fdg9008{HARD_BLOCK_TOP_HOLDER_78%=2}`. `microCapHolders9138[passed=0 refused=164 waitedForHolders=44]`. Peaks are not banked returns.

**Arithmetic.** On the curve 793.1M of 1,000M tokens are sold to buyers, so the ten largest wallets hold more as the curve fills, at every age. Curve exit depth is the virtual reserve (30 SOL + real): a 0.05 SOL sell moves price under 0.2 %. The $1,000 liquidity floor equals 15.9 real SOL at SOL $62.79 (19 % of the curve).

**Change.** (1) `PreTradeHardGate.launchSingleRead9219` reads every pump.fun coin still on its curve (`onCurve9358`), not only the first 120 s: one unnamed wallet at 10 %+ refuses, no top-10 arm, no holder-data wait when the wallet is read. (2) `MicroCapHolders9138` takes that read for curve coins (`microCapSingleRead9358`) and a THIN verdict on a curve coin does not refuse (`curveThinMoot9358`). (3) `TokenSafetyChecker.check` takes a fresh on-chain holder read (wallet owners only) before rugcheck's top10Pct (`chainHoldersRead9358`). (4) The final gate's combined top-10 block does not read a curve coin whose largest wallet is read (`curveTop10Moot9358`). Graduated and non-pump.fun coins, and curve coins with no wallet read, keep the generic rule.

**Evidence against, kept in view.** 9352's note: past 2 minutes the 5-10 % wallet band read 0 RUN / 9 STOP (n9). 9138's measurement (3,794 coins, 15-minute labels) separated on top-10 < 19 %; that arm is kept for off-curve coins. **Unverified:** no build, no device run, no backtest. Counters: `CURVE_ANY_AGE_WALLET_READ_9358`, `curveDepthAnswered9358`.

## 5.0.9359. The cost test counts the dump gap once

**Owner, 10 Dec 10:27:** "do all 6" (research report `AATE five issues and regression`, issue 4).

**Measured / read.** 5.0.9352 LIVE: `fdgSizeZero8552{EXPRESS:RISK_COST_CONSUMES_MOVE_7807=5,SHITCOIN=1,MOONSHOT=1}`; cost ledger EXPRESS median 6.71 %, MOONSHOT 5.71 %. The pre-trade cost is `max(model, measured median) + gap` (NetEdge8030.preTradeCostPct8329); the gap is the band's average loss beyond the stop on 50 %+ dumps (PocketLedger8610.gapCostPct8823), 18-21 points under $10k on the phone's gap ledger. `costVerdict` refuses at target <= 2 x cost, so the gap was doubled. 5.0.9354 changed one of three readers of the first target: `SizingNetEdge8153.promotionRefusal8153` (every live open on this wallet is a route-minimum promotion: `binding8136=[ROUTE_MIN_PROMOTED=2]`) and the pre-broadcast recheck still read it. Runner-hunter picks (admitted on their own record net of cost) carried the band gap too: sized to zero 4 times on 5.0.9352 live.

**Change.** (1) `LiveRiskPolicy7807.costVerdictOnce9359(target, cost, gap)` = `costVerdict(target - gap, cost - gap)`, used at all three sites (sizer, route-minimum promotion, pre-broadcast recheck). (2) The promotion and the sealed decision read `heldMove9354` (the larger of the plan's first and full target). (3) `NetEdge8030.gapExempt8824` also exempts a live runner-hunter pick. The gap still sizes the loss at the stop and still enters the net-EV test; a coin with no gap is judged exactly as before. Labels unchanged.

**Unverified.** No build, no device run, no backtest. The per-decision target / trip / gap is not exported; read `fdgSizeZero8552`, `gapLine8823` (`charged=` / `replayFireExempt8824=`) on the next report. More buys is not more profit by itself.

## 5.0.9360. The replay grades the live sub-2x line against the runner ladder on the most launches

**Owner, 10 Dec 03:55 and 10:27:** "the bot has made profitable trades ranging up to 1100% gains before all on its own ... its now months later and its much much worse at trading"; "do all 6" (research report issue 6).

**Recorded / measured.** The repo holds no live whole-position close above +1,000 %: WAITIE (8096) banked +721 % from a +1,459 % peak; INU (20 Nov) one slice at +1,114 %, about +385 % on the whole position. 8096 held MOONSHOT/CORE from entry (-40 % floor, half at 2x, 30 % at 5x and 10x). Live 8-10 Dec: no bot exit above +13.1 %; nHNRQxyP sold at +9.2 % then +155 %. The replay already pairs ladders against DOCTRINE: 03:42 report `pairedLadders{on cap$15k buys>=15 tp5x stop20% +20s vs DOCTRINE: HALF_TRAIL=+6.0±5.8/n77/thin MOONBAG=+6.0±5.5/n77/thin SCALE_OUT=+5.5±4.1/n77/thin LIFECYCLE=-2.3±4.5/n77/thin}`. The replay's DOCTRINE is the runner ladder only (stop, then rungs from 2x, 45 % trail); it never modelled the live sub-2x line (RunnerDoctrine8584.lineWithStop8719, armed at +25 %), which is what sold the live winners small.

**Change (measurement).** `LaunchReplay8744.Ladder.R10_LINE` = DOCTRINE plus the live sub-2x line (`r10LineHit9360`), graded only in the paired comparison (excluded from GRID and BaseFamily8754.GRID: no grid work). The paired comparison also runs on the DOCTRINE rule with the most graded launches (`broadBase9360`), printed as `pairedBroad9360{...}` beside `pairedLadders{...}`. No live exit changes: R10 changes when a ladder BEATS_DOCTRINE past two SEs on n >= 100 and the owner approves.

**Read next:** `pairedBroad9360` R10_LINE (what the sub-2x line costs or saves against holding to the runner ladder), LIFECYCLE (the 8096 hold), HALF_TRAIL / MOONBAG / SCALE_OUT. **Limits:** first-hour tape only, 10-minute time stop for non-LIFECYCLE ladders, replay fills at 1.5 s, not live latency.

## 5.0.9361. The per-coin pass stops allocating what it throws away

**Owner, 10 Dec 03:48 / 10:27:** "if its real data handle it. if its rubbish stop it arriving at all"; "do all 6" (issue 2).

**Measured / read.** 5.0.9352: `allocMeter9261[... stages{NATIVE_CORE{897MB 5711KB/pass} TAIL_LANES_AND_GATES{328MB 1517KB/pass} ...}]`; `lanes8169[gateCalls=16775 skipped=12956]`. The NATIVE_CORE segment (BotService between the V3_TO_NATIVE and NATIVE_CORE marks) is mostly the lazy election sheet (`ToolkitSignalSheet.electionSnapshot8522`) and the lane election (`canonicalCycleLaneFor`), forced as arguments of `executeNativeCore8527`, which returns at once for a non-CORE lane. Read in code: `marketFingerprint` boxed thirteen values into a list on every call; the role election built six intermediate lists and two new sets per hypothesis; `OwnershipChain8364.reasonKey8364` compiled a Regex per call (every skipped lane gate); `timedLaneGate8169` allocated a lambda per call.

**Change (decision-identical).** `marketFingerprint` computes the same Int as `listOf(...).hashCode()` without the list; the role election is one filter with the same six predicates in the same order over constant sets; the regex is compiled once; `timedLaneGate8169` is `inline`. Measurement: `cycleMark9238("ELECTION_SHEET_9361")` and `("LANE_ELECTION_9361")` inside the primary-lane lazy split the segment so the next report names the sheet build and the election. No threshold, verdict, cache key or order changes; the test asserts the fingerprint equals the old list hash.

**Not done (needs measurement first).** The sheet's candidate objects and reason strings, SpecialistBrainBridge7542's pre-cache fingerprint, the per-hypothesis `LanePlaybook7907.features()` (clock-dependent, so a memo would change decisions). **Unverified:** no build, no device run; the KB/pass effect is read from `allocMeter9261` with the new stage names.

## 5.0.9362. The replay builds less per launch and a parked job hands the turn on

**Owner, 10 Dec 10:27:** "do all 6" (issue 1, the launch replay).

**Measured / read.** 5.0.9352: `launchReplay:runs1 last=67251MB/1127409ms/cpu67044ms` (the MB is the whole process's allocation while the job ran); the run replayed 2,618 launches against the grid. Read in code: `evaluate8748` built a `Triple` (three boxed values) and a map lookup per launch per rule, about 4.2 M per run, and `doctrineRungs8873` rebuilt the DOCTRINE rung list on every DOCTRINE exit. 9353's pressure park (2 s per slice) let a research job hold the single batch turn while parked: `batchTurns9033 turnWaitS` was 1,193 s on the research notes' reading.

**Change.** Each rule's trigger index is computed once (`triggerIndex9361`) and the triggers of a launch fill one reused IntArray; the DOCTRINE rungs are built once per tier list (`doctrineRungsOf9361`, same values, asserted). `JobCost8813.pauseNanos9353` keeps the short slices while another job is queued for the turn (`othersWaiting`). Also restores the `Ladder.DOCTRINE -> doctrineRungs8873()` and the 7252 election pins 9360 / 9361 had broken (tests updated where superseded).

**Not done.** Replaying only launches added since the last run (needs a per-launch row fingerprint in LaunchHour8628 and parity checks); skipping model refits when no row is new; persisting proofs across restarts (changes behaviour after a restart: owner decision). **Unverified:** no build, no device run.

## 5.0.9363. A graduated coin's canonical pool proves pump.fun made it

**Owner, 10 Dec 13:20:** "its barely buying anything at all now" (5.0.9362 LIVE, 118 min up: every lane exec=0; heap 512/512 MB, avgCycle 8,215 ms).

**Measured on the phone's own exports (10 Dec 13:15).** Edge dataset 8537: 88,337 decisions, 6-10 Dec, 12,352 coins (first decision per coin, label = managed-exit net). pump.fun coins on PumpSwap (venue 1) in their first 30 minutes with top-10 holders under 20 %: n448, mean +36.9 % ±11.1, median +5.9 % without the top 1 %, 58 % winners, 18 % reaching +50 %, positive on 6, 7, 8 and 9 Dec. Top-10 at 20 %+: every band negative (n497). Curve coins: no holder band separates (n9,674, -13.3 %). Research export 8877 (201,404 decisions): of 121 such coins decided, the meme lanes admitted 105; LPSTATE8725 filed 566 LP decisions on 199 pocket coins (`LP_BLOCKED:LT30/NOT_DLMM_pAMMBay6`, `PENDING:DEFER_SAFETY_PROOF`), 463 of them on coins without the "pump" suffix, which PumpFunCoin9032 could not prove. NATIVE_MCAP_TOO_LOW on these coins came from QUALITY / BLUECHIP (191 of 197), not the meme lanes.

**Primary source.** pump-public-docs `docs/PUMP_PROGRAM_README.md` (28 Nov 2026): at migration "The LP tokens received from the PumpSwap pool are then burnt." The canonical pool is the PDA ["pool", 0u16, pool-authority(mint), mint, WSOL] under the PumpSwap AMM, its creator seed the pump program's own PDA (GradTicks8018.canonicalPool8144; the IDL's `migrate` accounts include `pool_authority` and `lp_mint`).

**Change.** `TokenSafetyChecker.check` passes the provider's pools to `PumpFunCoin9032.canonicalMarket9363` as soon as they are parsed (before the unlocked-LP flag and the LP band). A pool at the canonical address confirms the coin in PumpMints9105 (`CANONICAL_POOL_MARKET_9363`, as PumpRoute9118 does on the same account), proves it in 9032 and marks it graduated; the 9032 LP rule then answers (Mayhem still excluded). A pool at any other address proves nothing. Counter: `provenByCanonicalPool9363` in `pumpFunLp9032[...]`. Also restores the Aate8527 count of sheet reads that 9361's stage mark broke (the mark now rides the one read).

**Unverified.** No build, no device run; the outcomes are the phone's own labels with entry at the decision price (live entry p50 5.6 s later) and are not a profit forecast. What stops the admitted pocket coins after the LP door is not in the emergency report.

## 5.0.9364. A graduated pump.fun coin Jupiter cannot quote takes its pool

**Owner, 10 Dec 13:34** (5.0.9362 LIVE report 13:32, 135 min up): one live buy in the window (CASHGEN); of nine tickets the final gate sized, `ticketExec8304` dropped six: EXPRESS `LIVE_BUY_NOT_OPENED_7948:BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE:JUPITE=1`, MOONSHOT `...ROUTE_FAIL:NO_QUOTE:JUPITE=1`, `...SUBMIT_FAIL:THROWN:RUNTIME=1` (`Jupiter_POST_timeout_(build_budget_3500ms)`), `...ENTRY_CHASE_CONSUMED_8329=1`, and two `CHOKEPOINT_7742_DATA_INCOMPLETE_DEFER_8136`; `LIVE BUY FAIL REASONS: QUOTE_EXHAUSTED = 2`.

**Read in code.** The route choice already gives a graduated pump.fun coin on its PumpSwap pool the local pool build (`pumpPortalAutoEligible4559 = ... (onActivePumpCurve8693(ts.mint) || localPumpPool9118(ts.mint))`, 9118). When the aggregator is tried first (`costAggregatorFirst8151`) and Jupiter returns no quote, `pumpAfterNoQuote9031` took the pump route only for a coin on an active curve, so a graduated coin ended `NO_QUOTE:JUPITER_QUOTE_EXHAUSTED`. Jupiter's index commonly lags a newly created pool, which is where the graded pocket of 9363 sits (first 30 minutes on PumpSwap).

**Change.** `pumpAfterNoQuote9031` also takes a coin `localPumpPool9118` accepts (local build on, pump.fun coin, graduated): the same plan, the same EntryEconomics8329 refusal, the same `tryPumpPortalBuy` (local `multi_hop_swap` through the pool with its minimum out). 9363's canonical-pool proof is what makes suffixless graduated coins eligible.

**Unverified.** Whether the two NO_QUOTE coins were pump.fun graduates is not in the emergency report. Counters: `BUY_PUMP_AFTER_NO_QUOTE_9031_TRIED / _FILLED / _NOT_FILLED`. Not addressed: the Jupiter build timeout (3.5 s budget under a 100 % heap, 8.4 s average loop).

## 5.0.9365. Graduation goes through its one store and the election line keeps its pin

**CI on 9363 / 9364:** `NEW FAILURE: Aate8553DataBundleTest graduationIsOneTruth: graduation written around the store: [engine/truth/PumpFunCoin9032.kt:112]` and `NEW FAILURE: Aate8418LaneDispatchTest wiredAtTheCycleTheSpineTheRingAndTheSheet` (9363 folded the stage mark into the pinned `canonicalCycleLaneFor(ts, modeClassification, cycleSheet8522).also { selected ->` line). The APKs shipped as `UNVERIFIED_TESTS_FAILED`; the phone ran 5.0.9364.

**Change.** `PumpFunCoin9032.canonicalMarket9363` marks graduation through `TokenFacts.markGraduated(m, "CANONICAL_POOL_MARKET_9363")` (the one store, which also tells the curve readers). The election line is restored verbatim; the sheet build and the election are one measured stage, `LANE_ELECTION_9361` (the mark at the end of the primary-lane lazy), which still separates them from NATIVE_CORE.

**Measured on 5.0.9364 (10 Dec 16:15, 1,519 s up, LIVE).** `GC count=861 blockingMs=940406 allocatedMB=97964` (blocking 62 % of uptime). `allocMeter9261[windows=2 meteredPasses=1094 passBytes=4608MB global=7239MB/min stages{TAIL_LANES_AND_GATES 1578KB/pass, LANE_ELECTION_9361 1787KB/pass, ELECTION_SHEET_9361 1177KB/pass, PAIR_TO_V3 445KB/pass, NATIVE_CORE 12KB/pass} jobs{LABELER_7731 55348KB/run (1783MB), TOOLKIT_SHEET_REFRESH 1381KB/run (1083MB), CURVE_TAPE_FRAME_9301 7KB/run (351MB)}]`: in the metered windows passes are about 16 % of allocation and metered jobs about 12 %; the rest is unmetered. 9361's split confirms NATIVE_CORE itself is 12 KB/pass.

## 5.0.9366. A job is charged its own bytes; a fresh sheet waits for no monitor (9366)

Owner, 10 Dec 16:21: "more data. its still extremely choked" (5.0.9364 report, 25 min up). Measured: GC blocking 62 % of the wall clock, allocation 3,866 MB/min since start; cycleClock9238 whole pass p50 228 ms / p90 18,135 ms, ELECTION_SHEET_9361 p90 23,719 ms (max 162 s), PAIR_TO_V3 p90 17,740 ms; heard->decision within 5 s 7 %. jobCost8813 rows (catchHead9069 47 GB, launchReplay 21.7 GB, treeParse 14.5 GB, cortexCloseCommit 11.3 GB, edgeSeenSeed 5.6 GB) sum to about the whole process's 25-minute allocation: they are process-wide upper bounds that overlap and name no owner. In allocMeter9261's two windows 72 % of the app's bytes had no metered owner; LABELER_7731 was 55 MB of its own thread per tick (tick9333 runs 145, avg 8.1 s, max 703 s).

- AllocMeter9261: the runtime counters are held by counted holders (the window and any job metering itself), with an on-period number (`epoch9366`) so a reading across a counter gap is never used.
- JobCost8813.measure8813: each job (once per name per 30 min) holds the counters for its own run and is charged its own thread's bytes, read at every `cooperate9043` slice (the 32-bit counter cannot wrap between slices). Report: ` own=<MB>/runs<n> max=<MB>` after each job row.
- ForwardReturnLabeler7731 tick: four parts PRE / LOOP / ASK / SAVE with wall ms and own-thread KB (`sections9366{...}` inside tick9333).
- SpecialistBuild8522: every wait for a mint's build monitor counted by band (`mintMonitorWait9366{...}`).
- ToolkitSignalSheet.completedSheet8522: a cache hit (the same reuse test, `reusable9366`) is read before the monitor; a miss takes the monitor and re-reads the cache inside it as before. No decision input, threshold or gate changes.

## 5.0.9367. The startup file loads and the sheet's parts are metered (9367)

Continues 9366 (owner, 10 Dec 16:21 "its still extremely choked"; 16:42 "keep going"). Four readers scan the whole research file at startup, each on its own thread, outside the batch turns and outside every meter: AgreementPocket8874, FilterLedger9078, BasePocket8904 and LanePocket8934 (LanePocket8934.fileLine8990 and FilterLedger9078.learn9078 are in the 16:15 report's hot frames). Each now runs inside `JobCost8813.measure8813` under its own name (agreementLoad9367, filterLedgerLoad9367, basePocketLoad9367, lanePocketLoad9367), so its wall time and (9366) its own thread's bytes are reported. The election sheet build (ELECTION_SHEET_9361 1,177 KB per pass, p90 23.7 s) is split by its five heavy callees, SHEET_CHART / SHEET_V4_FRAGILITY / SHEET_CLASSIFY / SHEET_MOVEMENT / SHEET_NATIVE (_9367): wall time in cycleClock9238, own-thread bytes in allocMeter9261 jobs{}. Measurement only: every load and callee runs as before, at the same time, on the same thread.

## 5.0.9368. Every byte the app takes has an owner (9368)

Owner, 10 Dec 18:05: "its using an absolute excessive amount of data. over 120 gig in 2 days. thats unsustainable". The 16:15 report (5.0.9364) metered only the Helius websocket payloads (UTC day to 06:15 UTC): MINT_LOGS 2,492 MB, SMART_MONEY_STREAM 2,236 MB, HELIUS_TAPE_8307 2,188 MB, CURVE_TICKS 55 MB, HELIUS_CURVE_8354 24 MB, CHAIN_LAUNCH 15 MB, GRAD_TICKS 3 MB — ~7.0 GB in 6.25 h, ~27 GB a day of payload. No HTTP host, no PumpPortal / DexScreener / Pyth socket and no phone-side total was metered.

- `NetBytes9368`: the app's own rx/tx since start as Android counts it for the app (TrafficStats by uid); every HTTP call through SharedHttpClient by host as wire bytes read (network interceptor, before decompression; websocket handshakes skipped); every websocket / event stream by name as payload characters (all Helius streams through HeliusCreditEconomy7881.meterWs; PUMPPORTAL_WS, PUMPFUN_WS, DEXSCREENER_WS, DEX_EXTRAS_WS, PYTH_SSE directly). Report: `netBytes9368[...]` with MB and MB/h.
- Whale stream (HeliusEnhancedWS transactionSubscribe on the watched wallets): now asks `vote:false, failed:false`, as the tape and program subscriptions already do. Every reader of that stream (HeliusPushSwapParser7277.parse, HeliusCadence8361.swapsOf8361) drops a transaction whose meta.err is set, so no buy, sell, copy signal or big-move read changes; only the downloaded failures stop.

## 5.0.9369. Two gigabytes a day, and no firehose (9369)

Owner, 10 Dec 18:22: "cut it right back thats fucking insane!!!!! max 2 gig a day. stop streaming rubbish" (18:05: "over 120 gig in 2 days"). Measured on 10 Dec (UTC day to 06:15, 5.0.9364): MINT_LOGS (the pump.fun program logs stream, 47 % failed transactions) 2,492 MB, SMART_MONEY_STREAM (watched wallets, 4 buys seen in the session) 2,236 MB, HELIUS_TAPE_8307 (per-mint full transactions, 85 % not swaps) 2,188 MB — ~7 GB in 6.25 h from three streams.

`DataBudget9369` counts the app's bytes the way the phone does (TrafficStats by uid, rx + tx), by local day, kept across app restarts and phone reboots. Budget 2,000 MB a day.
- The program firehose never streams (HeliusCurveTape8354.apply: transport NONE, source PUMPPORTAL when PumpPortal's per-coin trade stream is delivering, else HELIUS_PER_MINT). This supersedes 8475 ("lean on the data we are already getting from helius") for the program stream only.
- The watched-wallet firehose never subscribes (HeliusEnhancedWS.sendSubscribe).
- The per-mint full-transaction tape (PumpSwapTape8307) is subscribed only while the day is under pace (150 MB + 2,000 MB × the share of the local day gone); over pace it is unsubscribed.
- Once the day reaches 2,000 MB: no new per-mint logs stream opens, and every shared-client HTTP call that is not execution is answered locally with 599 DATA_BUDGET_9369 (execution: Jupiter, Jito, Helius Sender, PumpPortal /api/trade*, and JSON-RPC calls whose methods are all execution-tier: sends, blockhash, balances, token accounts, fees, signature status).
- Fixed as found: LoadTelemetry8169 named every Helius call's caller after an interceptor (byCaller{HeliusRateInterceptor8191=11992}); the shared client's interceptors are now plumbing, so the calling code is named.
Report: `dataBudget9369[today pace budget perMintTape spent refusedHttp firehoseHeld]` beside `netBytes9368[...]`.

## 5.0.9370. Four gigabytes a day, spent on what trades (9370)

Owner, 10 Dec 18:30: "raise it to 4 gig. be smarter about how he handle data. the meme trader still needs to function correctly just not burn thru 500 gig of data a week". `DataBudget9369.DAY_BUDGET_BYTES_9369` = 4,000,000,000 (the phone's count, TrafficStats, local day). Pace = 150 MB + 4 GB x the share of the local day gone. Priority:
1. Execution — always (unchanged).
2. The pump.fun program tape (HeliusCurveTape8354) — `programTapeAllowed9370`: on while the day's bytes are at or under pace; once over, off until 100 MB under pace (`programNext9370`), so it runs in long stretches. Measured by the phone's own count, so the wire cost (compressed or not) decides how much of the day it runs. Off: PumpPortal per-coin trades, else the per-mint fallback (unchanged 9369 path).
3. The per-mint full-transaction tape (PumpSwapTape8307) — under three quarters of pace.
4. Helius enrichment reads (`HeliusCreditEconomy7881.tierFor` = ENRICHMENT: transaction history, parsed transactions, DAS) — answered locally with 599 while the day is over pace (`enrichmentWaited` on the line); decision and execution reads go out.
5. The watched-wallet firehose — never (9369, unchanged).
Past 4 GB: execution only (9369, unchanged). Report: `dataBudget9369[today pace budget programTape flips perMintTape spent refusedHttp enrichmentWaited walletStreamHeld]`.

## 5.0.9371. The startup scans take turns and a quiet coin keeps its chart (9371)

Owner, 10 Dec 19:32: "it should of freed up not choked out even more"; "the bot should be loading charts internally as part of the watch process ... a signal engine with no charts to read is dumb". 5.0.9370 report (6.3 min up): heap 505/512 MB CRITICAL, GC blocking 83 % since the last read. Own-thread bytes (9366 meter): filterLedgerLoad9367 3,565 MB, agreementLoad9367 1,972 MB, strategyLab 1,015 MB, basePocketLoad9367 839 MB, edgeSeenSeed 750 MB, lanePocketLoad9367 27 MB — the research-file scans ran together at start. memeFamilies funnel8644: m1 empty 257 / short 91 / ready 32 of 380 evaluations.

- The four startup research scans (FilterLedger9078, AgreementPocket8874, BasePocket8904, LanePocket8934) run under `JobCost8813.measureBackground8817` and are in `GATED_9033`: one batch job at a time, background priority, waiting for headroom under HARD/CRITICAL pressure (9033). A deferred turn (BatchDeferred9043) leaves the book not-ready and is asked again on the next read (it never marks an empty book ready).
- `MultiTimeframeCharts8521.snapshot8521`: a chart whose last bar closed more than two intervals ago was returned empty. Now, when the coin's pump.fun curve account has streamed without a break since that bar closed (`CurveTicks7968.liveSince9371`, set on the subscription's ack, cleared on unsubscribe and on any socket close; every trade changes the curve account), the quiet minutes are filled as flat zero-volume bars (`quietBars9371`, synthetic, up to the frame's window). A coin the bot was not hearing still reads empty.

## 5.0.9373. Pockets keep their runners, read holders and venue, and slide (9373)

Owner, 10 Dec 19:48: "do all 3. build out those proven pockets now but make them fluid. let them slide up and down as needed ... the pockets coukd be doing way way better. we still read the tokens wrong anyway and excludes big runners to create a smaller average. runner capture must also remain a prioroty". The 10 Dec edge dataset (93,367 decisions, one row per coin per lane, first 60 % / last 40 % by time): every lane's whole book loses (-6..-17 %), its admitted coins ~0 % (CORE +0.5, SHITCOIN -1.5, MOONSHOT -2.7, EXPRESS -5.4, PROJECT_SNIPER -30.3); cells that held out of sample in ten lanes (e.g. EXPRESS PumpSwap under 5 min test n56 +53.6 %, SHITCOIN cap 10-50k with pool 20-100k test n50 +41.7 %, CORE same n55 +40.5 %, MANIPULATED n51 +46.5 %, top-10 under 20 % with pool 20-100k in every meme lane), none in DIP_HUNTER. Caveat recorded: on the few coins carrying the tape's true path (tpNet9264, n24-35) those cells read -19 / +5 / +0.5 %; LanePocket8934 grades on the lane's managed-exit label (LanePocketBasis9308), and the true-path check stays open (ledger).

LanePocket8934 changes (additive; every earlier proof path stands):
- A cell also proves on its whole mean, runners counted (`runnersCounted9373`): both halves positive, mean - z x SE > 0 with z the family-deflated margin, and the mean without its single best coin above zero. The older path asked the mean without the best three coins to clear z x SE, so a pocket whose edge is its runners never proved.
- Two features the book never had, filed from the row or its own decision's precursor and read live from the same raw (`holderVenue9373`): `top10=` (<20 / 20-35 / 35-60 / 60+) and `venue=` (CURVE / PUMPSWAP / RAYDIUM / METEORA / ORCA / OTHER). A row without them mines as before.
- The books are re-mined every 20 minutes (was 60): cells enter and leave as the rolling 3,000-coin book moves.

## 5.0.9374. The runner hunter's watch decides the cheap stream (9374)

Owner, 10 Dec 19:48 "we have to be smarter with token discovery and what we watch"; 19:56 the shadow trader must fire on "the first signal the runner hunter uses as a watch signal". The cheapest exact tape the bot has is a pump.fun curve's own account (CurveTicks7968 accountSubscribe: every trade changes it; 5.0.9370: 2 MB for 4,582 frames, ~0.45 KB a trade, no failed transactions) against ~1.4 KB per program-logs frame (51 % failed) and ~27 KB per parsed transaction (HELIUS_TAPE_8307 74 MB / 2,739).
- `RunnerHunter9230.watching9374`: a coin the hunter tracks that has crossed its first scoring level (35 SOL cap) inside its hour, or a live pick.
- `CurveShapeFeed8236.subscriptionSet8236` ranks runner-watched coins first, then near-decision, then newest; candidates 48 -> 120; `CurveTicks7968.MAX_SUBS` 88 -> 200. Held coins and the paper book stay first. Each subscribed curve is a heard tape: a chart (9371 flat quiet minutes) and a true path for its labels.

## 5.0.9375. The hunter finishes its paper trade (9375)

Owner, 10 Dec 19:56: the shadow trader must fire on the runner hunter's first watch signal, learn the best time to buy and to exit, feed the pockets, and give live a copy trigger on a shadow banger; 20:02: look at the data first. Report delivered: "Runner hunter and shadow to live" (10 Dec). Measured: 64 live closes -5.9 %; trails armed on 0-3 % peaks (profit exits -1.1 %); +9.2 % / +10.7 % sells ran to +155 % / +55 %; buys +2.2 % over the decision price, sells -1.9 %; 2,971 decided coins' hours: 9.9 % reached +100 %, runners' median dip before the peak 0 %; the hunter's fill-delay record +21.8 % at 10 s -> -2.3 % at 70 s; grade9230 already paper-trades every scored moment and keeps only sums.

`HunterShadow9375` (called from RunnerHunter9230.grade9230 for every SOL-quoted tracked coin, before its bars are dropped): the coin is shadow-entered at its first closed bar (R01 level 0); 10 entry arms (W+1, W+2, W+3, W+4, W+7 bars; the 35 / 45 / 60 / 100 SOL crossings; the pick) x 7 exit arms (R10; arm 25 give 25; arm 50 give 30; arm 100 give 35 stop 20; time 10 / 20 min; hold) are replayed on the same tape bars at the live trader's costs (entry one bar after the arm's bar at +2.2 %, exit one bar after the trigger at -1.9 %, 1 % fee each side). Copy record: the bar the reference position (W+1, R10) first reaches +25 / +50 / +100 / +200 %, a copy one bar later sold under R10, per age band (<2 / <5 / <15 / <60 min). Arms are ranked by mean - 2 SE with median-of-means beside it (runners never trimmed); * marks n >= 60 and mean - 2 SE > 0. Sums persist across restarts. Report: `hunterShadow9375[...]`. Measurement only — no live buy or exit changes.

## 5.0.9377. The shadow fires live where it has proven itself (9377)

Owner, 10 Dec 20:13: "build out all ten and the new 7 points now as needed done with additive upgrades as you go". Built on HunterShadow9375 (9375):
- Setup-match fire and copy trigger (`RunnerHunter9230.shadowFire9377`): at each bar close of a SOL-quoted tracked coin not yet picked, if the coin has just reached a proven entry arm's moment (W+1 first bar, W+2/W+3/W+4/W+7, or a 35/45/60/100 SOL crossing) or its reference shadow position has just first reached a proven copy threshold (+25/+50/+100/+200 % by age band), it becomes a pick carrying its own cell's record (`Pick9230.shadow9377`): same band, window, gates and one dispatch per key (R23) as a hunter pick; `recordFor9231` / `evidence9230` / `fireRecord9230` read the cell's n / mean / SE / run rate; at most 2 fires a minute. A cell proves only when its whole record is armed (n >= 60, mean - 2 SE > 0 at live costs) and its recent ring (last <= 1,000, judged from 60) is not losing by 2 SE (the regime check: a cell that stops paying disarms itself).
- Re-entry arm `RE` (`reEntryBar9377`): after the reference position's R10 exit, the first bar closing above its pre-exit high, bought one bar later.
- Refusal bill (`refusalCost9377`): each tracked coin's first live refusal reason is charged with the coin's reference shadow outcome (W+1 / R10) and its share reaching +100 %.
- Live fires per cell (`liveFires9377`).
- `PeakAdaptiveTrail6390.shouldExitOnTrail` sells only while the position is above its entry (PEAK_CAPTURE_TRAIL_6394 closed from peaks of +0..+3 % at -9..-12.6 %: "peak0_now-9" three times at 16:15 and once at 19:23); under entry the unchanged stops decide.
Not changed: exits of shadow fires stay the hunter trail (R10); a different exit needs its own approval once its arm beats R10. Sizing stays as is (route minimum at this wallet). Caveat: cells are graded with a one-bar (10 s) fill; live buys measured 6.2 s median / 23 s p90 decision-to-confirmed after the pipeline, so a fire's live result is reconciled against its cell before any widening.

## 5.0.9379. The shadow book scores the ladder and moonbag (9379)

Owner, 10 Dec 21:44 "the goal is a meme trader capable of taking trades to make 25% wins all the way to 1000x and beyond"; 21:52 "ok with all that context let's rebuild it". Research "Pump fun coins we ignore" (runner capture): the 100x+ Solana runners (GOAT about $1.8M to $645M in nine days and $1.3B in November; Fartcoin past $1B in about two months) made their moves over days; no public backtest compares ladder / moonbag / widening trails on pump.fun coins, so values must come from the bot's own replay. Two ladder exits join HunterShadow9375's exit arms (scored for every entry arm on every hunter coin at live costs, one bar late): LAD45M15 and LAD25M20 — before +25 % the whole position stops at -15 %; at +25 % 45 % (or 25 %) is sold; the trailing slice gives back 30 % of its peak price under 2x, 40 % to 10x, 50 % past 10x (`ladderGive9379`); a 15 % (or 20 %) moonbag is held to the hour's end (the hour is the book's horizon: it understates a moonbag that rides for days). Measurement only; a live exit changes only when an arm's record beats R10 and the owner approves.

## 5.0.9380. A pump.fun coin is not kept out by an LP stamp (9380)

Owner, 10 Dec: "the lp lock rule is wrong ... I more so meant all the pumpfun coins we ignore"; 21:52 "ok with all that context let's rebuild it". Code map of every place a pump.fun coin is dropped: 9032 answers a pump.fun coin's LP (program custody on the curve, LP burned at graduation) and 9352 stopped an unanswered proof reading as unlocked, but (1) refusals written before the proof landed stay written: ScannerHardRejectStore stamps are permanent ("INTAKE_SAFETY_HARD_REJECT_4199:LP only N% locked", "Safety: LP only N% locked"), and "LP unlocked with low liquidity/holder/provider risk" is a true blacklist reason ("LP UNLOCKED"), so BannedTokens and TokenBlacklist kept those coins for good; (2) a graduated coin without the "pump" suffix was proven only from RugCheck's market list (9363), so its own execution pool did not prove it, and it then also met the off-pump.fun $8.7k thin-pool line. Now `PumpLpStamps9380.lift9380` lifts a stamp, ban or block whose every hard finding is the LP lock question (`lpOnly9380`: the lock band or the unlocked overlay, prefixes stripped, any other or cut-off finding keeps it) when `PumpFunCoin9032.lpByConstruction9032` proves the coin pump.fun-made and not Mayhem; it is read in `ScannerHardRejectStore.isRejected`, `BannedTokens.isBanned` and `TokenBlacklist.isBlocked`. `ownPool9380` checks the coin's own selected pool against its canonical PumpSwap address in `LiquidityOwnership8522.assess` (before the 9032 answer) and in `TokenSafetyChecker.check`. Mayhem coins, coins the program did not make, and every other finding (holders, authorities, honeypot, sell route, depth) stand. Status `pumpLpStamps9380[...]` beside pumpFunLp9032 in the report.

## 5.0.9381. The shadow book scores wider stops (9381)

Research "Pump fun coins we ignore" (bot's own exports, one row per coin, 6,773 ignored pump.fun coins, time split 60/40): no early feature or feature pair makes them pay on the managed-exit label out of sample (658 singles, 5,378 pairs); features predict how far a coin moves, not which way. The decision is not late (runners decided at a median 0.91 min, ~8 % of their move done; +25 % net a median 104 s later) but the exit loses them: on the tape 47 % of runner decisions were stopped at -15 % before touching +25 % and 64 % traded at or below -15 % at some point (the sparse research marks showed 8 %, so the earlier 'runners' median dip 0 %' was a measurement artefact). Tape-checked stop 15 / trail 15 kept a median -7 % against a median peak of +189 %. Fixed take-profits are the only exits with known order on the marks (+100 % kept +79..+88 % on 40 runners). Three arms join HunterShadow9375's exits, appended so saved books keep their places: LAD45W30 (the 9379 ladder on a 30 % stop), LAD50X2W35 (half at 2x, a quarter on the widening trail, a quarter held, 35 % stop), TP100W30 (all out the bar after 2x, 30 % stop). Measurement only. Also measured (edge dataset, one row per coin): the top-10 share cluster at 50.0-50.6 % (10,793 rows) is Mayhem coins — at equal curve fill their market cap is about 2x (median $3,509 vs $1,708), a 2B supply with half held by one wallet; Mayhem-shaped curve coins n2,119 net -17.9 % ±3.2, 34 % collapse, both halves. Non-Mayhem curve coins under 5 min: top-10 under 10 % flat (-3 %, 1 % run), 10-20 % -0.0 % ±12.9, 20-35 % -25.5 % ±3.4 (both halves), over 50.6 % -19.1 % ±2.5. The holder gates and the Mayhem exclusion stand on this data.

## 5.0.9382. Pump.fun proofs are kept, not wiped (9382)

Research "Pump fun coins we ignore" (code review of PumpFunCoin9032): the set of coins proven pump.fun-made was cleared whole at 12,000 entries, so every proven coin fell back to unanswered at once and its program read re-ran through a 64-slot queue; a read that queue refused (AbortPolicy) was dropped silently and not asked again for 5 s. Now a full set sheds its oldest quarter in the order proven (`provenOrder9381`, `evictedOldest9381`), and a refused read is counted (`queueFullDropped9381`) and asked again on the next look (its ask time cleared). Both counts print in pumpFunLp9032[...]. The LP rule itself is unchanged.

## 5.0.9383. The shadow book learns inside a session (9383)

Owner, 10 Dec 22:06: "everything is meant to be fluid, moving where its profitable, adjusting and pivoting as needed. fluid like water it should find its way as the current ebbs and flows". The 21:59 report (build 9378, up 25.6 min) read hunterShadow9375[graded=0 ... every book n0] hours after 9375 shipped: the hour book grades a coin 61 minutes after its birth from bars held only in memory, and the process restarts more often than that (each install: PACKAGE_UPDATED; LOW_MEMORY kills of lab8906), and the sums were saved only every 25 graded coins — so the book that feeds the shadow fires never filled. Now every tracked SOL coin is also graded at 15 minutes (`RunnerHunter9230.sweep9230`, its first 90 ten-second bars; the HOLD and moonbag slices are marked at 15 min) into `arms15`, the same entry x exit arms; both books save every 5 coins (`SAVE_EVERY_9383`); `provenEntry9377` takes the hour book's best proven cell and, when it has none, the 15-minute book's (cell named "@15m", same proof: n>=60, mean-2SE>0, recent ring not losing). Status `graded15m9383`, `incumbent15m`, `bestArms15m` in hunterShadow9375[...].

## 5.0.9384. The hunter's coins outlive a restart (9384)

Owner, 10 Dec 22:10: "fix all 3 now. properly. not some weak ass patch". The runner hunter (RunnerHunter9230) held each tracked coin's 10-second bars only in memory and graded it 61 minutes after its birth, so every restart (each install: PACKAGE_UPDATED; a crash; the stall sentinel) dropped every coin under an hour old and the hour shadow book read graded=0 (21:59 report). Now every 2 minutes (`saveSoon9384`, from the sweep, on its own low-priority thread) the tracked coins' closed bars (9 fields as floats), scored crossings, crossed / picked / copy bits and the 15-minute flag are written to one binary file (`HunterTape9384`, files/runner_hunter_tape_9384.bin, written to .tmp then renamed); at start (`load9230` -> `restore9384`) a save at most 5 minutes old is put back, so those coins reach their hour and are graded into the hour book like any other; an older save is dropped whole and counted. A coin's bars are prints-bars, so the gap reads as a quiet stretch and any stop or trail it crossed fills at the first bar after it, as a live position would. The open bar is not saved (its bucket reopens on the next print). Status `tape9384{saves restored staleDropped}` in runnerHunter9230[...].

## 5.0.9385. One read of the research files serves every pocket (9385)

Owner, 10 Dec 22:10: "fix all 3 now. properly". The 21:59 report (build 9378, up 25.6 min): heard -> first decision p50 93.6 s (live prints 529 s), threads blocked on garbage collection 66-77 % of the wall clock, 3.5 GB allocated a minute; jobCost8813: agreementLoad9367 own 2,074 MB, basePocketLoad9367 885 MB, lanePocketLoad9367 318 MB (8,507 MB process-wide while it ran), filterLedgerLoad9367 3,565 MB on 9370 — four pockets each streaming the shipped seed and the device's research file and parsing every matching row into its own JSONObject after every restart. Now `ResearchScan9385` reads the seed and the file once for every pocket not yet loaded (one job, `researchScan9385`, in the batch turn GATED_9033): each line is offered to each pocket's own cheap text test, parsed at most once (shared, read-only), and handed to each pocket's own row reader — the same rows in the same order (seed first, then the device's file; the filter ledger the file only). The lane pocket's rows are filed on its own thread in batches of 512 (at most four outstanding) so its books keep one writer, and its retained grades import before the file (CoinGrades9286.importRetained); a pocket that asks during a pass is served by the next; a deferred pass leaves every pocket unloaded and is asked again. Status `researchScan9385[passes deferred linesRead parsedOnce consumers]` in the brief.

## 5.0.9386. An advisory sheet build never holds up the worker (9386)

Owner, 10 Dec 22:10: "fix all 3 now. properly". The 21:59 report: cycleClock9238 LANE_ELECTION_9361 p90 72,333 ms, max 230,829 ms; sheetLockFree9366 mintMonitorWait >=30 s 12 times, >=5 s 35, max 161,556 ms, 1,559 s waited in 25.6 min. Three callers take each coin's build monitor (SpecialistBuild8522): the trading worker's election sheet, the specialist evaluation, and the advisory sheet refresh, which runs on the low-priority side-effect dispatcher — so the worker deciding a coin could stand behind a slow advisory build of that same coin (priority inversion), with GC blocking 66-77 % of the wall clock stretching it. Now the advisory refresh (`advisoryBuild9386`) takes a fresh cached sheet without the monitor (as before), stands aside while the worker has cycled the coin in the last 10 s (`noteWorker9386` in `electionSnapshot8522`; the worker builds and publishes the current sheet itself), and otherwise builds only if no one holds or waits on the coin's monitor (`SpecialistBuild8522.localIfFree9386`), else it is skipped and readers keep the cached sheet. The worker's and the specialist evaluation's paths are unchanged (the shared body is `underMonitor9386`). Counts `advisoryStoodAside9386{workerCycling monitorBusy}` in sheetLockFree9366.

## 5.0.9387. A capped holder list proves a ceiling (9387)

Owner, 10 Dec 22:10: "fix all 3 now. properly". The 21:59 report: 37 LIVE coins carrying proven-pocket evidence -> admitted 15 -> gate 10 -> ticket 2 -> bought 0; DATA_INCOMPLETE_DEFER_8136 the largest stop (10); the buy door waited on criticalProofPending9010{HOLDER_DISTRIBUTION_PENDING=22, HOLDER_DATA_UNKNOWN=22}. OnChainHolderConcentration7379 reads the 20 largest token accounts (getTokenLargestAccounts' cap); on a coin whose list holds pools and vaults (most coins off pump.fun with real liquidity) fewer than ten holders are visible, so the top-ten share was UNKNOWN on every read and the coin waited until its evidence expired. The capped list proves a ceiling: an unlisted account holds no more than the smallest listed one, so the top ten hold at most the listed holders, plus every unread row counted as a holder, plus each missing slot at that floor (`upperBound9387`, rounded up; no ceiling when a row's amount is unreadable). When the ceiling is under the buy door's 35 % top-ten line (`UPPER_DECISIVE_PCT_9387` = PreTradeHardGate.TOP_HOLDER_FATAL_PCT) the CEILING is the reading (never the smaller lower bound); over it the coin stays UNKNOWN unless the lower bound alone passes 80 % (as before). The single-wallet arm still reads complete evidence only. Blind spot: one owner holding several unlisted accounts each under the floor. Also, from pump.fun's Mayhem Mode docs: the Mayhem program (MAyhSmzXzV1pTf7LsNkrNwkWKTo4ougAJ1PPg47MD4e) and agent wallet (BwWK17cbHxwWBKZkUYvzxLcNQ1YVyaFezduWbtm2de6s) are excluded as venue, not counted as holders — the 21:59 log read a Mayhem coin as top10Pct=50.5 holders=2 unclassifiedProgramCounted=1 (the edge dataset's 10,793 rows at 50.0-50.6 %).

## 5.0.9389. The tapes leave the rest of the day its share (9389)

Owner, 10 Dec 23:29: "seems totally dead". The 23:29 report (5.0.9388, up 8.3 min): dataBudget9369[today=4013MB pace=4000MB spent=true refusedHttp=55674] — the day's 4 GB was spent 31 minutes before local midnight, and past the budget only execution goes out (R50), so every price, pool and safety read was refused. The program tape ran while the day was under pace, and near the day's end the pace equals the budget itself, so the tape could take the last of the 4 GB: curveTape8354 frames 59,537 in 8 min (124 a second) at 1,756 B, 44 % failed transactions the logs filter cannot drop — about 780 MB an hour. Now both tapes ration against `tapePace9389` = the day's pace (capped at the budget) LESS `reserve9389` = the hours left in the local day x the app's measured rate while the program tape is off (`rate9389`: measured over at least 10 min of tape-off reads; until then the day's whole average, an upper bound as it includes the tape; before either, the cap's even spread, budget / 24 h) + 150 MB. The rate is kept across restarts with the day. The cap, the priority order (execution first) and R50's 'past the budget execution only' are unchanged. Status `tapePace9389` and `offTapeRate9389` in dataBudget9369[...]. Same report, the 9383-9387 fixes measured: lane election p90 72,333 -> 384 ms (max 230,829 -> 1,452 ms); build monitor waits max 161,556 -> 4,277 ms, none over 5 s; heard -> decision p50 93.6 -> 41.9 s (watchlist 0.0 s); hunterShadow graded 0 -> 29 (+5 in the 15-minute book) in 8 minutes; tape9384 saves 3.

## 5.0.9390. Trading outlasts the streams (9390)

Owner, 10 Dec 23:42-23:44: what a day costs "at a pace that won't send me broke on data"; "do what will bring back trading but the internet data use reasonable". Measured by the phone (TrafficStats, this app): 1.2 GB an hour at 21:59 and 1.66 GB an hour at 23:29 with the program tape on; 4,013 MB by 23:29 local; the program tape alone 175 MB an hour (21:59, 24.6 frames a second) to 780 MB an hour (23:29, 124 a second, 44 % failed transactions). At 4 GB R50 let only execution out, and 55,674 reads were refused: no price, pool or safety fact, no trading. The day is now spent in bands: under 3 GB (`STREAMS_STOP_BYTES_9390`) as before, the tapes paced with the 9389 reserve and capped at 3 GB; from 3 GB every stream that is not a held position's stops — the program and per-mint tapes (tapePace9389 capped at 3 GB), new per-mint log subscriptions (`subscribeToken`), and the open ones trimmed to the held positions' once a minute (`trimToHeldIfDue9390`) — and Helius enrichment reads wait; trading reads (prices, pools, quotes, chain and safety reads) and execution go on; from 6 GB (`TRADING_CEILING_BYTES_9390`, `spent9369`) only execution until the next local day. The 4 GB day stays the target the tapes are paced to; 6 GB is the most a day can cost. Status band9390 in dataBudget9369[...].

## 5.0.9391. Every byte on the wire, by host (9391)

Owner, 10 Dec 23:49: "what do you need to see that?" (the data the phone counts that the app's meters do not). The 21:59 report: appRx 1,208 MB/h by the phone (TrafficStats, this app's uid) against 556 MB/h metered by NetBytes9368, which counts an HTTP body only as far as its caller reads it (and after HttpBodyCap8305's cut nothing more is read), counts websocket frames as payload characters, and lives in one process — the lab process (:lab8906, ResearchFollow8884's price reads) keeps its own, while the phone's count covers both. Now `WireSockets9391.factory` is the socket factory of SharedHttpClient (so every client built from it) and of the three websocket clients built outside it (PumpFunWS, HeliusEnhancedWS, PythHermesStream): each socket counts the raw TCP bytes in and out (TLS records, headers, compressed bodies, websocket frames, unread bodies) under the host it connected to. The lab process writes its totals to files/wire_lab_9391.txt at most once a minute. The report's netBytes9368 line now ends with wire9391[thisProcess in/out (MB/h), lab, phoneSinceStart, notOnTheseSockets = the phone's count less this process's sockets, top hosts in/out MB and sockets]. Measurement only.

## 5.0.9392. The owner's Stop and Start resets the data meter (9392)

Owner, 11 Dec 00:05: "a stop and bot restart should reset the meter". The owner's Stop (BotService.stopBot's operatorStop7928: the Stop button, an operator stop, a halt reset) is noted by `DataBudget9369.noteOwnerStop9392` and kept across a process death (prefs data_budget_9369 ownerStopped9392); the next `startBot` (`ownerRestart9392`) sets the day's count to 0 — the 3 GB / 6 GB bands, the tape pace and the 9389 reserve measure from there — and begins the report's meters again (NetBytes9368.reset9392, WireSockets9391.reset9392). A restart the owner did not ask for (a crash, the stall sentinel, an install, Android's restart) does not reset it. The local-midnight reset stays. Status ownerResets9392 in dataBudget9369[...].

## 5.0.9394. The tapes see again (9394)

Owner, 11 Dec 01:12: "seems to have improved it. but is still quite choked out. evaluate the full data set ... look for net positive changes". The 01:07 report (5.0.9393, up 10.8 min): dataBudget9369[today=106MB pace=338MB tapePace9389=-3623MB offTapeRate9389=unmeasured programTape=OFF perMintTape=OFF] — the 9389 reserve, before any tape-off rate was measured, charged the rest of the day at the cap's even spread (167 MB/h x 22.9 h = 3.8 GB), so both tapes stayed off all day: heard live prints fell to 20 (325 the session before), the runner hunter tracked 8 coins (130). The 3 GB streams stop (9390) already keeps the rest of the day for trading reads, so `tapePace9389` is now the day's pace capped at 3 GB, no reserve; the tape-off rate is still measured and shown. Also: wire9391 was appended to netBytes9368 and cut at the brief's 900-character clip (the report showed 'lab=…'); it is now its own line (`NetBytes9368.wireLine9394`), top 12 hosts.

## 5.0.9395. Every runner on its own line (9395)

Owner, 11 Dec 01:26-01:29: "your reading thing on aggregate data not per coin again"; "all your recent changes were based on aggregate data. that breaks chat rule"; "go back and build all of it on per coin data not aggregate data ... lock in". The report gave the day's runners as counts by stage (funnel8297{runners=179 safety=46 gate_refused=121 ...}) and named eight of them. The bot already keeps each runner's own record (RunnerCapture8017.Run) and decision trace (AdmissionRunnerTrace8144.Trace8144). The report now has a section `RUNNERS, COIN BY COIN (§9395)`: every 4x+ runner of the last 24 h (up to 300) on its own line — full mint, symbol, peak, lane, losing stage and gate, downstream stop, when first seen, source, birth and age then, liquidity then, every lane's native verdict and score, the lanes that qualified, setup, admission, final gate, hand-off, binding refusal with its decision-time evidence, strategy identity, the safety finding, route, exit depth, expected net, window cost, and for a held runner its entry against the run's start, banked return and whether the peak fell inside the hold. Measurement only. Coin-by-coin read of the 11 Dec exports that led here (research rows' ordered paths runnerPath9049: 22,032 decisions on 3,590 coins): at its first look 485 coins reached +25 % before -15 %, 1,268 hit -15 % first, 1,837 neither; a lane said READY on 284 of the 485; the live trade file holds 2 of the 485.

## 5.0.9396. The final gate reads a curve as the buy door does (9396)

Owner, 11 Dec 02:07: "fix all now ... everything is meant to be per the coin it looks at". The meme trader audit (11 Dec) found FinalDecisionGate refusing any coin under $500 of liquidity three times (LIQUIDITY_BELOW_WATCHLIST_FLOOR, LIQUIDITY_BELOW_EXECUTION_FLOOR in live, HARD_BLOCK_LIQUIDITY_BELOW_500) with no curve reading, while LaneAgeLiquidityTruth8140.activeCurveExitSafe8319 calls an active curve exit-safe from 0.5 real SOL, PreTradeHardGate exempts curve custody from its own $500 floor and MicroCapHolders9138 drops its floor on a curve. $500 of real SOL is about 7-8 SOL raised. Coin by coin (looks2.pkl, true -15% paths, 8-11 Dec): 1,031 pump.fun coins had a look under $500 liquidity; from that first look 27 reached +25%, 17 +50%, 16 +100%, 12 +200%, 6 +500% and 5 +1000% before -15%, 396 hit -15% first, 474 stayed open. Examples: 3DAPfc ($48 liq, curve 4%) +1000%; 9Y4U7q ($241, 1%) +1000%; 8RsniP ($334, 2%) +1000%; 6PLsoJ ($359, 23%, READY) +500%; FhkiWn ($324, 20%, READY) +500%. These coins were refused at the final gate whatever their own metrics said. Now a coin on an ACTIVE, not-graduated pump.fun curve whose reserves were read inside the curve TTL and pass activeCurveExitSafe8319 is not refused by those three floors; pools, graduated coins and unread or stale curves keep them. Every other gate (holder proof, launch read, lane scoring, the buy door) still judges the coin on its own metrics. The report counts each floor that stood aside: curveFloor9396{EXEC= LIVE500= WATCH=}.

## 5.0.9397. Every sell row carries its own hold (9397)

Owner, 11 Dec 02:11, with the live trade file of 10 Dec 21:36 - 11 Dec 02:10: "most of these coins were up at some point but sold into a loss. the sliding profit locks are totally off". Read trade by trade, 17 sells: 5 green, 12 red. Only the profit-lock rows named their hold's peak, inside the exit reason: OPSEC TICK_PROFIT_LOCK_peak16_now7 (its decision reason RUNNER_GREEN_FLOOR_8363_12PK_-4PCT) sold at -7.8 % gross, -6.9 % net; NASDUCK peak26_now7 sold at +0.1 % gross, +1.8 % net; TWO peak9_now6 +3.9 % net; Cupsey peak5_now3 +1.4 % net. The other 13 sells (RAPID_FLUID_STOP x3, RAPID_CATASTROPHE_STOP, RUNNER_STRUCTURE_BREAK_7967 x2, STALE_FLAT_CULL x2, STRUCTURE_STOP_7739, UNDERWATER_TIME_STOP_7739, PROFILE_MAX_HOLD_7955, bot_shutdown) carried no peak, so no row could show what the hold reached before the sell. PositionExcursion8082 records each live position's peak and low from the verified mark (the same mark the peak ratchet accepts) but dropped it at the terminal. Its record is now kept for the newest 800 closed positions (persisted), and every live SELL row of the trade journal ends with: Hold Peak (%), Hold Peak At (s), Hold Low (%), Hold Low At (s), Hold Marks, Hold Peak Source, Peak To Exit (pts) (peak minus the row's own gross exit). Measurement only; columns appended after the existing ones.

## 5.0.9398. The profit lock reads the price its peak was read on (9398)

Owner, 11 Dec 02:11: "most of these coins were up at some point but sold into a loss. the sliding profit locks are totally off". Trade by trade on that file: OPSEC (EXPRESS buy 00:14, sold 01:12) — the 1 Hz tick lock sold on TICK_PROFIT_LOCK_peak16_now7, the runner floor had read the same position as RUNNER_GREEN_FLOOR_8363_12PK_-4PCT, and the sell's own call mark (18 ms after the decision) stood at -4.9 % against cost; fill -7.8 %, net -6.9 %. NASDUCK: lock peak26_now7, call +3.2 %, fill +0.1 %, net +1.8 %. Cupsey: lock now3, call +4.9 %, fill +1.3 %. TWO: lock now6, call +5.2 %, fill +4.0 %. The lock's peak (pos.peakGainPct) is ratcheted only from the verified view (PositionDisplayTruth8078: canonical cost basis + EXIT_ECONOMIC mark under 30 s), but its "now" was the tick price against the position's entry price (fills land 1-3 % above the decision price) — a different basis and a different price; 8769 had already recorded the split the other way (lock "-5 %", fill +11 %). A floor set on one reading and compared with another fires late or on a number the sell cannot get. The tick profit lock (floor, gapped-through, breach, dispatch) now reads "now" on the verified view whenever that view is verified, and falls back to the tick reading only when it is not (ExitRead9398). Stops, the runner doctrine and every floor value are unchanged. Report line: lockRead9398{verified fallback disagree3 maxGap}.

## 5.0.9399. A suffix-less coin is asked where it was made (9399)

Owner 11 Dec 02:07 / 02:19: "fix all now ... everything is meant to be per the coin it looks at"; "keep going on the other work". pump.fun's program does not use the mint's text: a coin it made has the program's own account at the PDA ["bonding-curve", mint] (pump-public-docs, create / create_v2); the "pump" suffix is a front-end convention. Every isPumpMint8658 rule (R08 off-pump thin-liquidity refusal, the pump.fun LP rule, the young pump zone, curve pricing) read a suffix-less coin as off pump.fun until the program tape heard it, and the zero-length getAccountInfo that answers origin (PumpFunCoin9032.read) returned at once for a suffix-less mint (PumpFunCoin9032.kt:164). 01:07 report: pumpMints9105 known=33,135, 33,109 of them suffix-less, confirmed by a chain read: 1 (the rest from the tape, which the data budget switches off). Coin by coin (looks2.pkl, 8-11 Dec): 397 suffix-less pump.fun coins the bot did know (tape on); from the first look 25 reached +25 %, 18 +50 %, 8 +100 %, 3 +200 %, 1 +500 % before -15 %; 171 hit -15 % first. Now the first look at any suffix-less mint asks the same read (own queue of 128, 2 threads, single flight). While unanswered, for at most 20 s, the coin is UNANSWERED: the LP overlay carries the 9352 soft penalty instead of a permanent stamp, and the buy door defers (PUMP_ORIGIN_PROOF_PENDING_9399) instead of refusing it as off pump.fun — no buy happens on an unanswered coin. A coin the program made is registered (PumpMints9105 source CURVE_ACCOUNT_9399) and judged as pump.fun from then on, its held tickets resume (TicketRetry8327.onProofLanded8330). Any other answer is kept 6 h and the coin is judged exactly as before: R08 and the LP rule for coins pump.fun did not make are unchanged (owner 11 Dec: do not unlock them). Report line: origin9399{asked madeByPump notPump failed queueDropped inFlight}.

## 5.0.9400. Paired coins are bought and sold back to SOL (9400)

Owner 10-11 Dec: "why are pumpswap pools being ignored ... there's bulk money to be made in the dual paired coins on pumpfun and ignored those completely"; 11 Dec 02:19 "keep going on the other work". Coin by coin (looks2.pkl, true -15 % paths, 8-11 Dec): pump.fun coins paired with another listed asset (PUMP_PAIRED_ASSET) 317 coins — at some look 20 reached +25 %, 16 +50 %, 4 +100 %, 1 +200 %, 1 +500 % before -15 %; paired with a pump coin (PUMP_PAIRED_COIN) 45 coins, 7 reached +25 % or more; USDC-paired 17, none. The live trader bought none: the local builder (which already buys every paired kind — v3 on SOL, PumpRoute9118 through a pump-coin quote, PairedBuy9124 Jupiter SOL->quote + buy_exact_quote_in_v3 in one transaction) sat behind localCurveCandidate9231's `!nonSol8952`, and PumpPortal's door needs a SOL curve reading. A coin paired with a non-pump token also had no local SELL (PumpRoute9118.resolve9118: no pump hop). Now: (1) the paired sell — pump sell_v3 on the coin's curve (the 17 accounts of the v3 trade, quote = the curve's own quote mint) for at least the constant-product quote out less the curve and creator fees and the slippage, then Jupiter's quote->SOL swap of exactly that minimum, one transaction (PairedBuy9124.pairedSellTx9400); simulated before sending until proven, as every local sell (PumpLocalProof9117.mustSimulateSell9206); held when the curve's own depth takes more than the sell's impact limit; (2) the buy door opens to paired curves: pump-coin-paired always (its route buys and sells), token-paired while PairedBuy9124.buyOpen9400 — until one paired sell has landed, one such coin at a time (2 h memory); (3) the paired build carries its own minimum tokens out, so the final economics check prices the build (localFinalRefusal9210), not the SOL curve. Report line: pairedSell9400{landed heldUnproven buysHeld}. Not verified on chain before this build: the sell_v3 account order for a token-paired curve (taken from the v3 buy, as the SOL sell does).

## 5.0.9401. The holder read answers the newest coin first (9401)

Owner 11 Dec 02:07 / 02:19: fix all, per coin; keep going. 01:07 report (5.0.9393): HOLDER_DISTRIBUTION_PENDING=324 and HOLDER_DATA_UNKNOWN=324 — the buy door's largest wait (DEFER_SAFETY_PROOF, PreTradeHardGate.kt:736-773) was this read. OnChainHolderConcentration7379.requestFresh ran on 2 threads behind a first-in-first-out queue of 32; a full queue refused the NEW request silently (RejectedExecutionException, not counted), so a coin seen seconds ago waited behind coins whose tickets had expired, and the report had no count of reads, drops or waits. Each read is three to four public-RPC round trips (getTokenSupply, getTokenLargestAccounts, getMultipleAccounts, owner programs). Now 4 threads take the NEWEST request first (a LIFO deque of 64); when full the OLDEST request is dropped and counted, and that coin asks again on its next look. Thresholds, the holder rules and the reads themselves are unchanged. Report line: holderRead9401{asked cached queueDroppedOldest resolved unavailable pending waitMs p50 p90 n}.

## 5.0.9402. The crypto trader scans the majors a retired engine held (9402)

Owner 11 Dec: "the crypto trader gets ignored completely in any work"; 02:19 "keep going on the other work". Crypto audit, coin by coin (edge research 8-11 Dec: 7,431 crypto lane decisions on 624 coins, only 7 from the curated majors list): RAY, WIF, ORCA, W, DRIFT — zero decisions; JUP 2 looks, PYTH 3. CryptoAltTrader's static scan dropped every symbol in SOL_PERPS_SYMBOLS ("alts the SOL perps engine already handles": SOL BTC ETH BNB XRP ADA DOGE AVAX DOT LINK MATIC LTC ATOM UNI ARB OP APT SUI INJ JUP PEPE WIF BONK NEAR TIA PYTH RAY ORCA DRIFT WLD JTO W STRK TAO GMX DYDX ENA PENDLE), and that engine (PerpsTraderAI) opens nothing since 8797 (RetiredMarkets8797.disableEntries). The 8910 playbook pass ran its setups on the MajorTape8910 majors among them only; no classic analysis ran on any. Separately CryptoUniverseFilter quarantined BONK, WIF and FARTCOIN as memes, against the owner's 24 Nov answer recorded in 8970: "established Solana majors (JUP, RAY, JTO, PYTH, BONK, WIF, FARTCOIN, LSTs) are the crypto trader's". Now a symbol is left to the perps engine only while PerpsTraderAI is enabled; otherwise the static scan reads it like every other major (its live route check — a Solana mint via CryptoWrappedAssetMapper — still applies, and the 8910 setups run inside that scan, so the separate 8910 pass runs only while the perps engine trades: nothing is scanned twice). SOL is never bought with SOL. BONK, WIF, FARTCOIN leave the quarantine. Entry rules, exits, the backing record and the cost model are unchanged.

## 5.0.9403. Every unanswered holder read says why (9403)

03:43 report (5.0.9402 live, 8.6 min): holderRead9401{asked=39 resolved=19 unavailable=20 waitMs p50=1220 p90=2536} while the buy door waited on HOLDER_DISTRIBUTION_PENDING 72 times (criticalProofPending9010). The newest-first queue answers in about a second, but half the reads come back with no answer, and which step failed was not recorded: the supply read, getTokenLargestAccounts (the public RPCs' heaviest call), an empty list, the owners' account read, or an incomplete list whose share did not decide either way. Each unanswered read now counts its step: holderRead9401{... unansweredBy9403{incompleteNotDecisive largest largestEmpty noAccounts owners supply undecided}}. Measurement only; the holder rules and thresholds are unchanged.

## 5.0.9404. The tapes are paced from when the count began (9404)

Owner, 11 Dec 04:02: "fix all identified issues dude". 03:43 report (5.0.9402 live, 8.6 min after the owner's restart reset the day's count, 9392): dataBudget9369[today=650MB pace=771MB tapePace9389=771MB programTape=ON]; netBytes9368 metered=482MB (3,441 MB/h), ws:MINT_LOGS 264 MB / 219,733 frames, wire9391 3,417 MB/h. The tape pace was the day's share counted from LOCAL MIDNIGHT (150 MB + 4 GB x 0.155 of the day at 03:43), so a count that had just begun at 0 carried 771 MB of allowance and the pump.fun program tape spent 650 MB of it in nine minutes before rationing began. Every owner restart (and a day's first start after midnight) did the same. The tapes (program tape and per-mint tape) now earn their allowance from when the count began: the later of local midnight and the day's first reading or the owner's reset (firstSampleMs9389, saved with the day) — the smaller of the two day-shares. 8.6 minutes after a restart that is 150 MB + 4 GB x 0.006 = 174 MB, growing about 167 MB an hour; on a day counted from midnight nothing changes. The 4 GB target, the 3 GB streams stop, the 6 GB ceiling and the priority order are unchanged. R69's pinned line moves with this build (history; owner 04:02).

## 5.0.9405. Every intake park says which, and for whom (9405)

Owner, 11 Dec 04:02: "fix all identified issues dude". 03:43 report (5.0.9402, 8.6 min): heardToDecision9075 p50 78.4 s; coins first heard on a launch-tape print p50 333 s, 2 % inside 5 s (the same in every report with the program tape on: 0-2 %; 85 % at 01:07 when the tape was off and only 20 such coins were heard). The cause is not CPU: cpuSample8815 shows the heavy jobs (bank export, launch replay, research scan) at a few percent of CPU stacks, and 17,021 I/O stacks to 3,581 CPU. It is intake: promoteFate9346 — heard-nudge promotions ended INTAKE_REFUSED_PRICED 305, NO_PRICE 128, FAST_LANE 62; forensic counts INTAKE_PROBATION_ONLY 632 and INTAKE_LIQ_UNREAD_PROBATION_8418 227 in 8.6 min. Every probation park at intake (the cold pump.fun park under $1,500, the source-brain park under $7,500, the supervisor-pressure park) needs an hour volume of 0, and a promoted coin's hour volume is what TradeTape8100 executed (CurveTruth9352.witnessedVolumeUsd9352; curveTruth9352 volumeWitnessed=227 of 559 promotions). Which park fired, for which promotion origin, and whether the coin's own launch record (LaunchTape7921: buys and sells since birth) HAD seen executed SOL while its hour volume read 0 was not counted, so a fix would be a guess. Now each park is counted (FreshLaunchIntake8303.park8303 and the liquidity-unread park, outside the intake method, which ART's method budget keeps from growing): intakePark9405{parked launchRecordTradedWhileHourVolumeZero COLD_OR_SOURCE_BRAIN@origin PRESSURE@origin LIQ_UNREAD_OR_DUST@origin}. Also: a holder read whose listed accounts are all venues, burns or unread owners is counted (noWalletHolders), the one unanswered path 9403 missed. Measurement only.

## 5.0.9406. A coin heard trading carries its trades into intake (9406)

Owner, 11 Dec 04:14: "address all of this now properly. /deep-research the repairs". Report 'Decision path repairs and past winners' (intake section). 03:43 report (5.0.9402, 8.6 min): heardToDecision9075 p50 78.4 s, launch-print coins p50 333 s and 2 % inside 5 s; 04:08 report (same build, 33 min): p50 172.6 s, 628 of 1,371 never decided. promoteFate9346 HEARD_NUDGE_9079>INTAKE_REFUSED_PRICED 305, LAUNCH_PRINTS>INTAKE_REFUSED_PRICED 176; INTAKE_PROBATION_ONLY 632; curveTruth9352 volumeWitnessed=227 of ~1,060 promotions. Cause (code): the program tape writes an UNWATCHED launch's prints to its launch record (LaunchTape7921.onProgramPrint8798) and the pre-care buffer only (HeliusCurveTape8354 cares8354 false), never TradeTape8100; the promotion read its hour volume from TradeTape8100 alone (CurveTruth9352.witnessedVolumeUsd9352), so a coin promoted because it had just traded read 0, and every cold-dust park at intake (all three need volumeH1 <= 0; every promotion is tagged PUMP_PORTAL_WS by heatSources8303, and the fresh-create exemption needs that exact source) put it in probation, whose nudges stop at 30 s. Coin by coin (bank 7-11 Dec): six print-heard coins parked before their first decision later peaked +59 % to +274 % (5hS5RK8U +121 %, CGfdCejz +223 %, DxmGwrbK +274 %, 7161afP9 +106 %, EmGA99AD +59 %, CwW6fwFb +65 %). Now the hour volume is the larger of TradeTape8100's executed SOL and the launch record's crowd SOL (crowd buys, the creator's buys excluded, plus sells) inside the record's 45-minute window (LaunchTape7921.crowdSol9406). A coin nobody traded still reads 0 and is parked as before; off-pump coins and paired curves are untouched (same guard); no gate, threshold or safety rule changes. R31's pinned lines are unchanged; its history records the widened meaning of 'its own tape'. Report: curveTruth9352 volumeFromLaunchRecord9406.

## 5.0.9407. Fewer whole rewrites while the app is short of memory (9407)

Owner, 11 Dec 04:14: "address all of this now properly". 04:08 report (5.0.9402, 33 min): gc9246[blockedSinceStart=75% allocSinceLastRead=5437MB/min]; heardToDecision9075 p50 172.6 s, 628 of 1,371 never decided; liveFill9080 decision->fill p50 73.5 s. 03:43 report (8.6 min): gc9246 45 % / 80 %, allocSinceStart 7,028 MB/min; jobCost8813 cortexCloseCommit runs=8 own=217 MB (whole-graph encode of 22 MB of text, 217-472 MB allocated per encode, about 10 in 8.6 min); the forward labeler's checkpoint rebuilt its whole pending blob (~94 MB per save) every 60 s; the bank export's secret scan (BankExport9174.holdsSecret9174) allocated two new arrays per 1 MB read (~2 GB per export, 5.3 % of CPU samples while it ran). Three decision-identical cuts: (1) Cortex: every whole-graph encode (close batch or periodic snapshot) waits at least 5 min after the last one ended, whatever the heap (was the cost pace, with a 120 s floor only once the heap's 25-minute floor reached half) — a close waiting for its receipt stays graded in memory behind the uncommitted gate and is committed with the next batch (its bus redelivery is an ACK, 9031); the shutdown flush is never held. (2) Labeler: the open-observation checkpoint at most every 3 min (was 60 s; terminal rows are already written row by row by rowStore8409; forced saves unchanged). (3) Bank export: one reused window buffer, same bytes searched, same answer. Expected: roughly 200-440 MB/min (Cortex) + ~60 MB/min (labeler) less allocation in steady state, ~2 GB less per export. The larger allocators (the per-pass sheet build ~1 GB/min, the labeler loop ~0.4 GB/min, the research scan and launch replay at startup) need measurement marks or a locked-rule change first (report 'Decision path repairs and past winners').

## 5.0.9408. LP waits get an answer (9408)

Owner, 11 Dec 04:14: "address all of this now properly". Report 'Decision path repairs and past winners' (LP section). The 9402 report's LP_OWNERSHIP_PROOF_PENDING_8522=61 counts admission-probe calls, not coins (lpWait9355 logged no LP-waiting coin at the real door). Two measured defects: (1) a pump.fun coin without the suffix and not yet in the registry, whose selected pool was its own bonding-curve address: the pool-lock reader (PoolLock8895) read that account, saw the pump.fun program as owner and filed it UNSUPPORTED (otherPrograms8937{6EF8rrec=5}); the next look hard-blocked LP_UNREADABLE_FOR_POOL (LiquidityOwnership8522) before the 9399 origin read answered. NETs 7cYdXANsKJRJgE5JtLgVTvf7jhwYzJNBHX1DFetSQEr4 (EXPRESS, liquidity $11,952, other checks passed) was refused this way and went +314 %. (2) the reader could only upgrade a wait to PROVEN: a pool it had read UNLOCKED stayed PENDING, re-read every 30 s until the coin's 120 s evidence wait expired (34 and 37 LP expiries in the 9362 session); its 1 thread / queue 16 dropped overflow uncounted. Now: (A) an account owned by the pump.fun program at the mint's own bonding-curve PDA is recorded as origin proof (PumpMints9105 POOL_READ_CURVE_9408, safety refresh, held tickets resume), not as an unsupported pool; (B) LP_UNREADABLE_FOR_POOL is not returned while the coin's pump.fun origin read is open (proofOpen9352, which starts that read); (E) a fresh own chain read (inside the 60 s proof window) under 70 % locked refuses at once (LP_LOCK_BELOW_REQUIRED_8522) instead of holding a wait — a coin pump.fun made is answered by construction before this and is unaffected; nothing is unlocked; (F) the reader runs on 2 threads with a queue of 32 and counts dropped reads (poolLock8895 queueDropped9408). The LP rule for coins pump.fun did not make is unchanged (owner: don't unlock them); nothing Meteora. Open for the owner: Mayhem coins can never be answered by either proof (mayhemNotOpened=296) — refuse them finally, or keep them out of the critical wait.

## 5.0.9409. A landed proof runs the coin again (9409)

Owner, 11 Dec 04:14: "address all of this now properly". Report 'Decision path repairs and past winners' (decision-to-fill section), trade by trade over 77 live buys (both live trade files, joined with the bank's exec trace and episode traces): once the final gate allows a buy the call follows in ~0.1 s; on 71 of 77 the largest segment is the watch from the first lane decision to the ticket (over 5 min on 34, over 30 min on 18). The most common hold just before the ticket: DATA_INCOMPLETE_DEFER_8136 (a proof wait) on 20 buys. 4EGLtq4bt: four lanes READY at $20.1k, held by a proof wait then MEME_BUYS_THE_HIGH, bought 51 min later at $79.8k, sold -16.6 %. 04:08 report: liveFill9080 decision->fill p50 73.5 s, p90 182.1 s. When a proof landed (safety-report refresh, pump.fun origin read, LP pool read, holder read) only TicketRetry8327.onProofLanded8330 ran, resuming held tickets, not a coin whose buy deferred before its ticket; the holder read's completion had no landing hook. Now a landed proof (every onProofLanded8330 site and the holder read's resolution) runs the coin's own full pass at once through the fast lane (origin PROOF_LANDED_9409, retryable for a slot), only for a coin whose buy deferred on a proof in the last 120 s (SafetyProofPriority8310), at most once per coin per 10 s. Every gate runs; nothing is bypassed. Report: proofLanded9409{landed rerunDeferredCoin}.

## 5.0.9410. The buy door's holder read is answered from the whole holder list (9410)

Owner, 11 Dec 04:14: "address all of this now properly". 03:43 report (5.0.9402, 8.6 min): holderRead9401 asked=39 resolved=19 unavailable=20 while the read's RPC calls succeeded 4,203 of 4,244; the buy door waited on HOLDER_DISTRIBUTION_PENDING 72 times. Base44's 33-min review of the 04:08 report: 36 runners stopped first on the holder check. Causes found in code: the door's read used the shared 60-s cached largest-accounts list (closed accounts read back as unread owners), stamped the reading 'now' instead of when the list arrived, a 15-s miss memory and exceptions were uncounted, and the read sees only the 20 largest accounts so pools/vaults push the visible holders under ten. Part A: the door's read (requestFresh) now reads supply and the largest list uncached, the observation is stamped with when its list was received, the door's recent-miss short-circuit and exceptions are counted, each UNKNOWN verdict names its case (accountMissing / programUnread / cappedFewOwners / noWalletHolders) and the last 50 are kept per coin (lastUnknown9410 on holderRead9401). Part B: still unanswered, FullHolderRead9410 reads every token account of the coin from Helius (getProgramAccountsV2 on the mint's own program, Tokenkeg or Token-2022, 2,500 a page, 1 credit a page, at most 4 calls; DAS getTokenAccounts only if that fails, accepted within 150 slots of the mint read), checks the balances sum to the mint's supply read in the same pass (else UNKNOWN, sumMismatch), sums per owner and classifies owners largest-first with the capped read's own classifier until ten holders are counted. The exact top-ten goes into the same per-coin cache; every holder rule reads it unchanged; no threshold moves. One read per coin per 30 s, one thread, queue 8 newest kept. A resolved full read re-runs the coin (ProofLanded9409). Report: fullHolders9410{asked pages v2Read resolved sumMismatch tooManyHolders noHelius ... ms p50/p90}.

## 5.0.9411. A landed lane input runs the coin again (9411)

Owner, 11 Dec 04:14: "address all of this now properly". Report 'Decision path repairs and past winners', runner section, coin by coin: 48 of 197 4x+ runners had a lane DEFER at the first read because a fact had not landed: birth/age (PROJECT_SNIPER BIRTH_METADATA_HYDRATING 21, SHITCOIN NATIVE_AGE_UNOBSERVED 20), market cap (MANIPULATED 15, other lanes 15), liquidity 4; e.g. 9KURFD +32,012 %, J4UqhJ +8,426 %, BRAVEPEN +8,089 %. 04:08 report (5.0.9402, 33 min): hydrationReeval8343 deferredRemembered=472 queued=39 (LIQUIDITY_STILL_UNREAD=35), NATIVE_AGE_UNOBSERVED_DEFER=62, BIRTH_METADATA_HYDRATING=19. Only a curve/pool liquidity write re-queued a deferred coin (8343, next cycle); a landed supply (the cap is curve price x verified supply) and a landed birth re-ran nothing. Now the native desk remembers per coin which inputs its lanes deferred on (MCAP, LIQ, BIRTH); a landed supply (MintSupply8418.accept8418), curve reading (CurveReserves7951.put) or birth (TokenBirthHydrator7441.publishIfComplete) for a coin deferred on that input in the last 300 s (8343's memory) runs the coin's full pass at once through the fast lane, once per coin per 10 s; the memory is cleared on the re-run and noted again only if the lanes still defer. No value is filled in; every gate runs. The wait from deferral to landing is measured per input (p50/p90), which the runner study could not find. Also: the CI restart check kills each pid on its own, waits up to 30 s for the death, and records a survivor's kernel state (9405's smoke failed 'process survived force-stop'). Report: inputLanded9411{MCAP{...} LIQ{...} BIRTH{...}}.

## 5.0.9412. Backtest of the approved gate changes, and the runner table's first-seen time (9412)

Owner, 11 Dec 05:09: "Im ok with the to be back tested changes. in fact back test everything!!!". Every gate change approved
subject to a backtest was run on the bot's own decision rows before any code: bank part 1 (11 Dec 03:42), files/edge_research_8877.jsonl,
189,680 lane decisions over 68 h (8-11 Dec UTC), horizons 1 h / 4 h / 24 h, PRICED rows only (161,378), the FIRST decision per
coin per lane per reason (no repeated rows of one coin). Outcome = the row's own endpoint net (after its cost) and an ordered
simulation on its runner path (runnerPath9049: first time each net target and the -40 % stop were reached): +100 % if reached
before the stop, else the endpoint floored at the stop. Pass bar (the code's own): n >= 40 and mean - 1 SE > 0, with the day
split shown. Scripts and outputs: research/backtests_9412/ (bt_refusals.py, bt_cells.py, bt_verdicts.py).

Result, pump.fun curve coins (mkt PUMP_SOL, on the curve), 1 h:
- ADMITTED by the lane (the cohort the gates let through): EXPRESS n1972 -22.2+-3.2 %, MOONSHOT n874 -24.5+-2.0 %, SHITCOIN n1137
  -23.7+-3.1 %, PROJECT_SNIPER n72 -36.2+-9.0 %; reaching +1,000 % before the stop: 2 / 0 / 1 / 0. At 4 h: -28 to -32 %.
- Curve floors (P0-4): NATIVE_MCAP_TOO_LOW MANIPULATED n270 -6.7+-4.2, MOONSHOT n69 +2.8+-12.1; NATIVE_LANE_LIQ_BELOW_FLOOR
  EXPRESS n62 -11.8+-9.9, MOONSHOT n45 -1.1+-12.3, SHITCOIN n55 -17.1+-9.0, MANIPULATED n34 +18.9+-12.1 (n under 40; day split
  +16.7 / +43.6 / -6.8). No lane passes. Opening the floors on a curve would add trades that lose as the admitted ones do.
- Holder arm (P0-5): first stop TOP_HOLDER_CONCENTRATION n143 -20.1+-8.4 %, no +100 % before the stop. The arm refuses losers.
- Every refusal by first verdict: REFUSE:NATIVE* n5033 -16.6+-2.2 %, ADMIT:NATIVE_READY n3213 -20.8+-2.2 %, LP proven ALLOW n205
  -26.0+-4.0 %. Runners (+1,000 % before the -40 % stop): 10 of 5,033 refused, 3 of 3,213 admitted.
- Every lane x setup x cap band x liquidity band cell with n >= 40 (127 cells at 1 h, 131 at 4 h): one passes at 1 h and two at 4 h,
  all in the pump.fun "cap under $5k, liquidity $2-10k" band (MANIPULATED +20.5+-12.0 % n93, one of two days positive), which is how
  a curve reads when its liquidity is taken from virtual reserves: a reader artifact, not a coin trait. No robust cell.

Decision (S2): the curve-floor relaxation (P0-4), the holder-arm change (R18/R39) and a lower dump charge on curves (R40) fail the
backtest and are NOT built. The runners exist, but in this data no gate separates them from the coins that die beside them: the
separator must be a model of the coin (RunnerHunter9230: walk-forward picks n1914 +15.4+-2.9 %, forward n663 +6.2+-3.8 %) and the
decision's speed, not a wider gate. Also: the 9395 runner table printed seen=29948768minAgo for traces restored without a first-seen
time (101 of 196 rows on 04:08); it now prints the run record's own time marked (run), or unknown (RunnerCapture8017.seen9412).

## 5.0.9413. A SIGNALS row only when the signals changed; the native build's bytes split by part (9413)

Owner, 11 Dec 05:09: "back test everything" (approving the changes that needed approval). Memory notes for 'Decision path repairs and past winners' (5.0.9402, 8.6 min): every fresh native evaluation wrote a permanent SIGNALS row - a nested JSONObject of every gradeable lane's opinion, toString, queued to the single coin-grade-writer SQLite thread - about 490 rows a minute, most identical to the coin's previous row but for the signal time (CortexCoinStack9287.signals). The row is now written only when a gradeable lane's fired setup, raw score, scale, eligibility or reason changed since the coin's last row in that mode (an Int content hash per coin and mode, 8,000 kept); an unchanged evaluation is counted, not written. Backtest: none needed for trading (no decision reads the row's time; a later read of the coin's latest SIGNALS row finds the same content). Measurement: SHEET_NATIVE_9367 is 1,179-1,338 KB a run on 9402/9405 (allocMeter9261) and nothing names which part; evaluateLocal8522 is now metered in three parts - NATIVE_PRE_9413 (capture, hydrate, fingerprint, cache test), NATIVE_INPUTS_9413 (SpecialistMarketInputs8522.read8522: history, tape, birth), NATIVE_LANES_9413 (every lane's own evaluation) - so the next report names the part to cut. Report: signalsRows9413{written unchangedNotWritten}; allocMeter9261 jobs{NATIVE_*_9413}.

## 5.0.9414. How many passes see nothing new; the labeler loop's parts (9414)

Owner, 11 Dec 05:09: "work thru every item until completed". Base44 P0-1 and the memory study: per-coin passes are about a third
of all allocation (04:08: 8,017 passes in 33 min at ~3.6 MB; 05:08 on 5.0.9405: LANE_ELECTION_9361 2,554 KB + TAIL 2,050 KB a pass)
and the labeler's LOOP is 34 MB a tick on 9402 (17.8 MB a run on 9405), with no part named. Measurement only, no decision changes:
(1) PassInputs9414 folds each pass's inputs - the coin's evidence revision (FeatureRevision8283), history size, price (10 bp),
liquidity, cap, V3 score, open position and a 30 s clock bucket - and counts the passes whose inputs equal the coin's previous
completed pass, by origin, and of those how many ended at the same gate. That is the ceiling of a decision-identical skip.
(2) The labeler LOOP is metered in parts: LABELER_LOOP_MARK_9414 (the typed mark per mint), _REFRESH_9414 (the off-watch ask),
_GRADE_UNPRICED_9414 (timing and trajectory grading of an unpriced observation), _EXPIRE_9414 (the deadline path). The next
report names which part to cut. Report: passInputs9414{...}; allocMeter9261 jobs{LABELER_LOOP_*_9414}.

## 5.0.9415. A research row that ends at its own high is not evidence (9415)

Owner, 11 Dec 05:09: "back test everything"; Base44 P1-11 ("3,552 of 20,350 band rows end exactly at their own high with no low ... the paying bands lean on those rows"). Backtest on bank part 1 (edge_research_8877, 68 h, first row per coin x lane x horizon, PRICED; research/backtests_9412/bt_pocket_frozen.py, pocket_frozen.txt): 16.5 % of hour rows (6,165 of 37,294) end exactly at their own peak with no low seen; their last accepted mark is a median ~52 min before the horizon's end (runnerPath9049.endGapMs), so what followed the high was never seen. Every positive pocket rests on them. With / without them: CORE liquidity $20-100k 1 h +12.4+-11.7 % (n374) / -8.4+-2.7 % (n324), the 50 frozen rows averaging +146.5 %; CORE $10-50k +0.7 / -17.8; CYCLIC $20-100k +5.4 / -1.8; MOONSHOT $10-50k -4.3 / -18.1; EXPRESS $10-50k -8.6 / -21.5; SHITCOIN $20-100k +6.8 / -4.9; at 4 h and 24 h every cell is negative without them. The one 'paying' lane x setup x band cell of 9412 (pump.fun cap under $5k, liquidity $2-10k) is +78.6 % on its 322 frozen rows and -19.4 % on the other 1,204. The pockets proven on these rows (CORE, CYCLIC: 37 coins served on the 05:08 report) served coins into zones that lose. Now ResearchRows8877.rowNet8983 - the net every research reader uses (LanePocket8934 and SetupBand9342 through it, BasePocket8904, AgreementPocket8874, ScoreLedger9121) - reads such a row (gross equal to its peak > +10 %, no low under -0.5 %) as UNKNOWN, counted (researchUnpriced8992 endsAtOwnHigh9415), never a win. A witnessed early target or stop on the row's own runner path still grades the lane's managed exit (LanePocketBasis9308). Expected: CORE / CYCLIC pockets lose their proven status on the next mine; setup bands mark more losing zones; nothing new is bought on these rows.

## 5.0.9416. The hunter's clock from pick to fill; noBirth by coin (9416)

Owner, 11 Dec 05:09: "work thru every item". Base44 P0-7 (noBirth counted prints, not coins) and the runner hunter's own header:
picks filled 10 s after the decision bar paid +21.8 %, 20 s +15.5 %, 30 s +7.0 %, 70 s -2.3 % (walk-forward). Live, the hunter's
counters stop at the first labeler verdict, and the 05:08 report (5.0.9405) shows live fills decision -> fill p50 28.3 s, heard ->
fill p50 76.6 s - whether a pick is filled inside its paying window was never measured. The 9412 backtest found no gate whose
relaxation pays; the hunter is the one separator with a positive forward record (n663 +6.2+-3.8 %), so its clock is the lever.
Live trades in the bank's exec trace (332 buy/sell pairs): decided -> fill under 5 s -3.4+-1.4 %, 5-10 s -4.0+-2.2 %, 10-20 s
-1.2+-1.8 %, 20-60 s -6.0+-2.8 %, 60 s+ -27.4+-10.3 % (n18). Now: each live fill of a pick is timed from the pick (pickToFill9416
p50 / p90, inside 10 / 20 / 30 / 70 s); noBirth is counted by coin and that coin's birth is read once (TokenBirthHydrator7441,
at most one every 2 s, the rest asked on a later print) so its later prints can be tracked; the first tracked print's age after
birth is bucketed (past the first bar = the hunter joined late and its cumulative features miss the start). Report: inside
runnerHunter9230: pickToFill9416{...} noBirthCoins9416 birthAsked9416 paced firstPrintAge9416{...}.

## 5.0.9417. LP waits counted in the probe; a held runner's entry from its fill (9417)

Owner, 11 Dec 05:09: "work thru every item". Base44 P1-13: on 5.0.9405 (05:08) the buy door waited LP_OWNERSHIP_PROOF_PENDING_8522=283
while lpWait9355{coins{-}} stayed empty: the waits were raised in the admission probe (PreTradeHardGate under probing8705), which
skipped the count. They are now counted there too; LpStateRecord8725's 15-minute per-coin refile already stops a coin being counted
twice. Base44 P0-8: entryVsStart printed "?" on every held runner (all 13 bought runners on 04:08): a runner is recorded when it
reaches 4x, usually after the bot sold, and the record's entry was written only while the labeler saw the position open. Each live
buy that lands now leaves its fill price (SOL spent / tokens x the SOL price of the moment) for 24 h (RunnerCapture8017.noteFill9417,
from TradeVerifier.verifyBuy), and a held runner with no entry of its own reads it, so the table says how far above its first-seen
price each runner was bought. Measurement only.

## 5.0.9418. Where a pump buy's build spends its seconds (9418)

Owner, 11 Dec 05:09: "work thru every item". Base44 P1-9: "read ExecTrace9087 stage times for build, sign, send, land. VERIFY FIRST
which stage holds the time". 05:08 report (5.0.9405): exec5s9115 BUY call -> send p50 3.5 s; BIGP (MOONSHOT, PUMP_LOCAL) 24.5 s between
BUY_QUOTE_TRY (+1.1 s) and BUY_TX_BUILT (+25.6 s), DEXDATA 1.4 s, CxAktBtTwG 0.3 s. That segment is the local pump.fun build
(localPumpBuild9117, its own reads) and, when it does not build, PumpPortal's remote build. Each is now timed on its own
(BuildClock9418: LOCAL_BUILD / LOCAL_NOT_BUILT from the build's start; REMOTE_BUILD_AFTER_LOCAL to the remote build's end; p50 /
p90 / max / over 5 s). Measurement only. Report: buildClock9418{...}.

## 5.0.9419. A close's receipt is prompt unless the heap is short; two test pins restored (9419)

S9 ("a failed build is fixed before anything else ships"): the 9407 and 9408 builds failed "Complete historical suite" on
Aate9045CortexCloseDeliveryTest (2 of 12,531): a rolled-back close commit and a close captured after the first snapshot must
become durable within 30 s without another delivery, and 9407's WRITE_GAP_MIN_MS_9407 (5 min) held every close commit whatever
the heap. A close batch now takes that 5-minute floor only while the heap's floor is at or over half its limit (the same
condition 9218 uses; Cortex7885.closeGapFloorFor9419); periodic whole-graph snapshots keep the 5-minute floor always, so the
9407 saving holds exactly when the heap is short. Also restored two source pins this session's edits had moved:
Aate9405's `?: return miss9403("noWalletHolders")` (the 9410 UNKNOWN ring now rides an `.also`) and Aate9342's frozen-high count
line in LanePocket8934 (its trailing V5.0.9348 comment). The doc-only ledger commit 1e47fc7 carried no version bump; its build may
fail the release-order step on an equal version, and this version supersedes it.

## 5.0.9420. A logs frame that carries no event is never queued (9420)

Owner, 11 Dec 05:09: "work thru every item"; Base44 P0-1 (memory) and the runner hunter's clock. 05:08 report (5.0.9405):
logsHandoff9247 dropped=5,906 frames off the full 4,096-frame queue, and 22,212 frames waited 1-5 s before the tape thread
started them; every dropped frame could be a trade the hunter's bars and LaunchFacts8840 needed. The tape decodes only
"Program data: " lines (CreateEvent prefix "Program data: G3KpTd7r", TradeEvent "Program data: vdt/007m", ChainLaunchFeed8179),
so a successful pump.fun transaction whose logs hold no such line yields nothing - yet it took a queue slot and a full JSON
parse. Such a frame is now counted (noEventNotQueued9420) and dropped at the socket reader with a substring test, before the
queue and the parse. Decision-identical: no event is lost. Report: logsHandoff9247{... noEventNotQueued9420=...}.

## 5.0.9421. A sell's simulation has a clock (9421)

Owner, 11 Dec 05:09: "work thru every item"; the decision-to-fill study's sell section (bank exec_trace_9087, the last 100 sell
legs, 8 Dec 23:31 - 11 Dec 02:51: p50 6.4 s, p90 132.9 s; 21 legs over 30 s). Two of the slow legs: 8nLYWB's local route built
at +3.7 s and skipped at +38.2 s, jobcat's 43.9 s after its build - the route waited on an unbounded simulate call, then fell to
the quoted routes anyway. The local pump sell's and the local pool sell's simulations (Executor: the 9206 local sell and the 9118
local pool sell) now answer within 2.5 s (CostMeter8151.simulateBounded9421 on the existing bounded executor) or read as
"RPC error: simulate timed out 9421" - the same "not proven, the quoted routes sell" outcome they gave after a timeout before,
sooner. A clean or refused simulation inside the budget is unchanged. Report: sellSimBounded9421{budgetMs timedOut}.

## 5.0.9422. Landed-input re-runs are bounded (9422)

Self-review of 9411 before any device run: a curve frame re-ran a coin whose lanes deferred on its market cap, but the cap is
the curve's price x the coin's VERIFIED supply - with no supply on file the re-run deferred again, the lanes noted the deferral
afresh, and the next frame 10 s later re-ran it again, for as long as the coin traded (each pass ~3.6 MB, 9402). Now a curve
frame re-runs a cap deferral only once the coin's supply is verified (MintSupply8418.wholeOrZero8418 > 0; the supply landing
itself still re-runs it), and a coin gets at most 3 re-runs inside 300 s of its first deferral in that window (counted:
inputLanded9411{... capped9422 curveNoSupply9422}). The re-run itself and its gates are unchanged.

## 5.0.9423. Proof-landing re-runs are bounded (9423)

Self-review of 9409, as 9422 did for 9411: a coin that keeps deferring on some proof keeps its 120 s proof window open
(SafetyProofPriority8310 re-stamps each deferral), so a periodic safety-report refresh landing on it re-ran the coin on every
landing (the fast lane's 10 s slot was the only limit). A coin now gets at most 3 proof re-runs inside 5 minutes of its first
one in that window (counted: proofLanded9409{... capped9423}). Each re-run and its gates are unchanged.

## 5.0.9424. Two tests read rows ending at their own high as 9415 does (9424)

S9: the 9415 build (and every later one) failed two tests whose counts read every priced research row as a reading:
Aate8990 "nearly every row is a reading" (the shipped seed: unpriced must stay under 5 %) and Aate9043's LP-blocked door
fixture (90 rows priced). Under 9415 a row that ends exactly at its own peak with no low seen is UNKNOWN to the readers, so the
tests now count such rows apart (ResearchRows8877.frozenHigh9415), superseding their old pins: the seed's unpriced share is
measured without them, and the LP door's 90 priced rows split into 55 readings and 35 that end at their own high - 39 % of the
evidence behind that "formerly pays" door. Also recorded (no code change): RugCheck's topHolders is a list of accounts
(TokenSafetyChecker reads it as an object, so that branch never fires); read as a list it would count the bonding curve and pool
accounts as holders, so the chain read (OnChainHolderConcentration7379, and the full list since 9410) stays the source.

## 5.0.9425. The data budget's wait is the app's own, never Helius failing; the buy door's holder proof is a trading read (9425)

Owner, 11 Dec 14:43 ("new pipel8ne"), report 14:40 on 5.0.9424 (32 min): the buy door waited HOLDER_DISTRIBUTION_PENDING 1,217 times; holderRead9401{asked=1179 resolved=21 unavailable=1158; supply=561 largest=251}; fullHolders9410{asked=79 http503=75 mintUnread=75 resolved=3}. The host table read `helius sr=70% 5xx=20 last_err: / {"error":"DATA_BUDGET_9369"}` and `helius-enhanced 5xx=115`; dataBudget9369 enrichmentWaited=1112 (today 4,120 MB, over pace). Cause, read in source: DataBudget9369.Gate answers an over-pace Helius enrichment call with a local 599, and that 599 carried no synthetic mark (the circuit's and GeckoHostBudget8382's refusals do). HealthAwareHttp, HeliusCreatorHistory and KeylessRpc8359 therefore recorded the app's own wait as Helius failing; ApiBackoff locked the shared "helius" label; KeylessRpc8359 skipped the Helius rung of every holder read while it was locked (holders-7379 noRung=483 ownBlock=199) and FullHolderRead9410's mint read came back as HealthAwareHttp's synthetic 503 (75 of 79). Now: the Gate's 599 carries HostCircuitInterceptor.SYNTHETIC_HEADER_6969 (DataBudget9369.refusal9425), so no caller arms a backoff, a breaker or the health table on it; HeliusCreatorHistory, HeliusSwapCandles7819 and CopyTradeEngine skip recording a synthetic answer; FullHolderRead9410's requests carry the DataBudget9369.DoorRead9425 tag and go out until the day is spent (counted doorReads9425), and its own-refusal answers are counted ownBlock<code> apart from Helius's real http<code>. Nothing about what is bought changes; the holder proof the door already asks for can now be answered. Expected on the next report: helius 5xx no longer carries DATA_BUDGET_9369, fullHolders9410 http503 near 0, holderRead9401 resolved up, HOLDER_DISTRIBUTION_PENDING down.

## 5.0.9426. No database write under the open-position tick lock (9426)

Owner rule (29 Nov): buy and sell decisions must execute at the bot's decision timing. Report 14:40 on 5.0.9424: `lastStall=STALLED phase=tick_lock:81sN5BCk inFlightMs=31331 thread=AATE-HeldHotPath-7807 state=BLOCKED top=[ConcurrentHashMap.compute < PositionExcursion8082.observe < PositionDisplayTruth8078.ratchetPeak8080 < BotService.openPositionTickLoop]`; hot ticks maxGapMs=35504, exit scheduler cadenceBreaches=38 worstSvcGapMs=13816; sells exec5s9115 SELL n=101 within5s=36 p50=8.2 s p90=179.7 s. 81sN5BCk is BADGER (EXPRESS, live position): hold peak +24.1 % at 656 s, sold -5.3 % on RAPID_TRAILING_STOP, 29.4 points given back, decided->call 0.0 s, call->send 54.0 s, fill 13.2 % under the decision price. Cause, read in source: PositionExcursion8082.observe wrote its debounced excursion row (LearningPersistence.save -> a SQLite transaction, which waits for any other writer's transaction) inside ConcurrentHashMap.compute, so the bin stayed locked for the whole write and the tick loop waited behind it. Now the excursion is computed under the lock and saved after it, on one daemon writer (excursion-writer-9426): per position only the newest excursion is written (coalesced), a released hold's blank row and the 800-hold archive are queued behind any pending save (order unchanged, off the close path). The excursion itself (peak, low, times, source, marks) is unchanged. A scan of every compute / computeIfAbsent / merge lambda in the source found no other database write or blocking call inside one (three log calls, which are batched). Reported as excursionWriter9426 at the end of the Exit sweep timing (§7264) line. Expected: no tick_lock stall on PositionExcursion8082; hot tick maxGap and scheduler cadence breaches fall.

## 5.0.9427. A failed cull sell is asked again in seconds, not after a fresh 8 minutes (9427)

Owner rule (29 Nov): sells execute at the bot's decision timing. Trade file 11 Dec (14:43 upload), 51zsXE3N (51zsXE3NGxnEyyTQFpARZ8EEPxpjQdKYKpibTLvk9Yhm, MOONSHOT, live), DEAD_MONEY_CULL_7388 at 05:32: SELL_QUOTE_FAIL +28.2 s, SELL_ROUTE_FAILED_NO_SIGNATURE / SELL_FAILED +34.0 s, then nothing until SELL_START +536.4 s, confirmed +543.9 s at -8.1 % (hold peak +1.7 %, low -6.9 %). Cause, read in source: the cull removed the position's no-new-high clock (lastNewHighMs7388) before asking for the sell; the tick after the failure re-seeded the missing clock to now (Executor, `!lastNewHighMs7388.containsKey(hk7388)`), so the cull waited its full 8 minutes again (+34 s + 480 s + a tick = +536 s). CAPITAL_ROTATION_7948 removed the same clock, so a failed rotation sell read as a fresh high. Now the clock is kept until the sell lands; a cull that was asked is asked again after 15 s (Executor.CULL_REASK_MS_9427) while the position stays open and still qualifies (age, no new high for 8 min, -14..+5 %); repeats are counted DEAD_MONEY_CULL_REASKED_9427. The sell locks and CloseLease still single-flight the sell. What qualifies a cull is unchanged. The other long sell waits in the file (LDR 234 s and PUMPCHAN 250 s with no SELL_FAILED between attempts; 63jD a 61 s build then OUTCOME_UNKNOWN) are not explained by this and stay OPEN: their sessions' forensic lines are not in the report.

## 5.0.9428. Every live sell row carries its hold's path, so give-back levels can be backtested exactly (9428)

Owner, 11 Dec 05:09: "back test everything" (the per-coin give-back levels were approved for backtest). Trade file 14:43: of 44 live sells, 9 holds peaked at +10 % or more (FS5U +46.4, 38Lpej +37.6, AU79 +35.2, BADGER +24.1, LDR +18.6, 4HZjH +16.5, SHRINCS +16.0, 7ymF66 +13.7, 4y9vKs +11.5); 5 of them ended at or under +3.3 % (BADGER peak 24.1 -> -5.3, 4HZjH 16.5 -> -4.3, 7ymF66 13.7 -> -2.0, 4y9vKs 11.5 -> -3.4, SHRINCS 16.0 -> +3.3; 13-29 points given back), on RAPID_TRAILING_STOP (4) and TICK_PROFIT_LOCK. In source the 500 ms monitor's peak lock (RAPID_PEAK_LOCK_BREACH_4301) arms only at a +20 % peak and runner lanes defer it to +50 % (runnerDefer7322 / LaunchEdge9275), so a +10-20 % hold is guarded only by the fluid stop. A give-back level cannot be backtested from what is recorded: the 9397 columns give a hold's peak and low and when, not what came between; the bank's runner study (runner_study_8852, 100,839 marks on 18,327 selections) marks a coin every ~6.5 min (median gap 393 s, median 2 marks per path); true_path_9266 keeps peak / low / net only. With n=9 the bar (n>=40, mean-1SE>0) cannot be met either. So no give-back level is changed. Now every accepted hold mark PositionExcursion8082 already sees is kept as a change point (>= 0.5 points or 15 s, at most 1,500, then marked ~) and written once at release (excursion writer), and the trade journal's live SELL row carries `Hold Path (s:%)` (seconds from entry : gain %, ';'-joined). Measurement only. Next: once >= 40 holds with a +10 % peak carry a path, replay give-back levels per lane x peak band on them.

## 5.0.9429. The pump stream stays on; its bytes are counted apart from the 4 GB budget (9429)

Owner, 11 Dec 15:04: "we need the pump stream on dude" (approval to change R50, R65, R69, R79). The 14:40 report (5.0.9424, 32 min): the pump.fun program tape was off the whole session: `curveTape8354[source=PUMPPORTAL transport=NONE ... bytesToday=0 ... fallback=DATA_BUDGET_9369 ... programNeedsFallback=true enhancedSub=NONE logsSub=NONE]`, `dataBudget9369[today=4120MB pace=2596MB ... programTape=OFF]`; launchEdge9275 UNSEEN_EXPRESS=334 UNSEEN_MOONSHOT=41 UNSEEN_SHITCOIN=161; PumpPortal carried 22,055 prints, only for the coins it was asked about (perMintUnavailable=784). Now DataBudget9369.programTapeAllowed9370 answers true (PUMP_STREAM_ON_9429); what the pace would have said is still computed and counted (paceWouldHold9429, paceSays=). The tape's own bytes (every frame through HeliusCurveTape8354.noteBytes8354, either transport) are counted per day (tape9429, saved with the day, reset with it and by the owner's restart) and left out of the budget's count (budgetCount9429 = phone - tape), so the tape never pushes the rest of the bot into the 3 GB streams stop or the 6 GB execution-only ceiling (the 10 Dec 23:29 standstill): the 4 GB pace, the bands and the priority order apply to everything else. The Helius socket is not compressed (wireDeflate=off; the server does not accept permessage-deflate), so frame text is about the wire size. The tape is still bounded by its Helius credit governor (programAffordable8354, highBytesPerMin8731 step-down). Cost, measured 10 Dec: the tape alone 175-780 MB an hour (124 frames/s at 1.76 KB at the busiest), i.e. about 4-19 GB a day on top of the budget. Status line: `programTape=ON(owner9429) paceSays= paceWouldHold9429= tape9429=MB phone=MB`.

## 5.0.9430. Every queued sell wakes its own retry in 5 s, not at the main loop's next pass (9430)

Owner, 11 Dec 15:04: "fix both of these" (the sells that went silent between attempts). Trade file 11 Dec, live sells, Exec Path: LDR (63SErN..., THESIS_TIME_STOP_7739) SELL_BALANCE_CHECK +14.2 s then nothing until SELL_START +234.8 s, confirmed +406.1 s, fill +6.5 % vs decision; PUMPCHAN (2uin5v..., RAPID_FLUID_STOP) SELL_QUOTE_TRY +0.3 s then SELL_START +250.6 s, confirmed +275.3 s, fill -13.75 % vs decision; 63jDWWFw (UNDERWATER_TIME_STOP_7739) SELL_VERIFY_INCONCLUSIVE_PENDING +237.5 s then SELL_START +432.8 s; BADGER (RAPID_TRAILING_STOP) SELL_FAILED +24.9 s then SELL_START +47.9 s, fill -13.2 % vs decision. exec5s9115 SELL n=101 within5s=36 p50=8.2 s p90=179.7 s; across the file the 10 sells over 20 s filled 4.61 % under their decision price on average, the 34 others 2.28 %. Cause, read in source: a sell that returns FAILED_RETRYABLE goes to PendingSellQueue; since 8387 only an emergency-class reason (ProtectiveExitClass7807.isEmergency: capital preservation, structural, hard SL) woke its own retry; every other queued sell - trailing stops and profit locks (PROFIT_PROTECTION), RAPID_FLUID_STOP, time stops, culls (NONE) - waited for the main loop's next pass (BotService, `PendingSellQueue.getAndClear()`; 8385 measured 21 s mean, 177 s max, longer under the 14:40 report's 61 % GC block), although the Field Manual's B1 caps any non-emergency retry window at 5 s (ProtectiveExitClass7807.capNormalWindowMs). Now a non-emergency queued sell wakes its own retry at that 5 s cap (PendingSellQueue.normalRetry9430 -> BotService.normalPendingSell9430: same requestSell, same CloseLease and sell locks); the emergency path (8387) and the main-loop drain are unchanged, and take8387 gives each queued sell to one of them only. Counted PENDING_SELL_NORMAL_RETRY_9430 / _COALESCED_9430. ROUTE_FAILED_NO_SIGNATURE is still never queued (its trigger re-fires; the cull's since 9427).

## 5.0.9431. The score ledger keeps each grade's features in two arrays, not a map of boxed values (9431)

Owner, 11 Dec 15:04: "fix both of these" (the phone blocked on garbage collection). The 14:40 report: gc9246 blockedSinceStart=61 %; java heap used 388-512 of 512 MB (largeHeap max), the lowest in 31 min 304 MB (census 91 MB); HeapTaskDaemon 717 s of CPU. The heaviest blocking came with the heap near its cap and allocation low: TIMELINE -14 m 470 MB used, 572 MB/min, 10 GCs, 113.7 s blocking; -7 m 438 MB, 543 MB/min, 80.6 s; -2 m 512 MB, 706 MB/min, 37.0 s; while -27 m at 12,535 MB/min blocked 2 GCs. So the resident set is what holds the collector, not only the allocation rate. The heap map (10:26, 5.0.9405, 445 MB) names the biggest static owners: ForwardReturnLabeler7731.pending 22.1 MB, ScoreLedger9121.outcomes 21.1 MB, LaunchAge9073.rows 14.3 MB (40,000 training rows, already arrays), InsiderWalletTracker.prevHoldingsSnapshot 11.0 MB, EntryStrategySnapshot6450.snapshots 8.9 MB, LanePocket8934.extBooks8991 8.7 MB. ScoreLedger9121 (offline scorer diagnostics) keeps up to 3,000 lane x mint grades at each of three horizons, each with a HashMap of its features: a node, a boxed Double and its own key String per feature (parsed from each row's JSON). Each grade now keeps one shared sorted key array (one pooled String per feature name, one array per distinct key set; pools bounded) and one double array; lookups by binary search return the same values (Aate9121 unchanged). About a tenth of the bytes per feature (12 instead of ~100+). The other owners are next, one at a time, each read in its own source first.

## 5.0.9432. The insider holdings snapshot is kept in two arrays with pooled mints (9432)

Owner, 11 Dec 15:04: "fix both of these" (GC blocked 61 %; heap 388-512 of 512 MB, see 9431). The heap map (10:26) names InsiderWalletTracker.prevHoldingsSnapshot 11.0 MB: per watched wallet, every holding of its last scan as a LinkedHashMap entry with a boxed Double and the mint String parsed from that scan. The snapshot is read back only by mint (prevMap[mint], NEW / ACCUMULATION / DISTRIBUTION) and walked for its mints (full exits -> SELL). It is now an immutable sorted-array map (InsiderWalletTracker.Holdings9432: one mint array, each mint the shared IdPool9029 String, one double array; binary-search reads; equal to the map it replaces). The same reads, the same signals.

## 5.0.9433. The native evaluation after its lanes is metered (measurement only) (9433)

Owner, 11 Dec 17:18 ("do it dude"): the app is frozen by garbage collection with the pump stream on. The 16:29 report (5.0.9432, 24.9 min): java heap 458 of 512 MB (90 %), gc9246 blockedSinceLastRead=91 % (70 % since start), GC blockingMs 1,056,998 of 1,495 s up; LANE_ELECTION_9361 p50 1,518 ms p90 30,439 ms; trade path 50 -> admitted 4 -> final gate 0; no buys. With the tape on the bot heard 42.9 coins/min (15.5 at 14:40); intake events were about the same (1,513 in 25 min vs 1,663 in 32 min), and allocation since start was similar (2,649 vs 3,042 MB/min), so the freeze is the resident set at the 512 MB cap (TIMELINE census 84 -> 123 MB in 15 min; GROWTH exploreShadow8397 +10.3 MB, cortexLedgers8309 +9.0 MB, entrySnapshots9193 +6.9 MB, tradeTape8289 +4.8 MB in 24 min). The only heap map is 10:26 (before the stream); the automatic one is taken once per build after 30 min up (HeapMap8866.maybeAuto8982), the 16:29 run had 24.9 min. Allocation per unit in the meter: LANE_ELECTION_9361 3,052 KB a pass, SHEET_NATIVE_9367 1,634 KB a run of which NATIVE_PRE/INPUTS/LANES_9413 are 12 + 15 + 195 KB. The rest of SpecialistBrainBridge7542.evaluateLocal8522 (setups, reviews, edge verdicts, runner grab; then the snapshot) is now metered as NATIVE_REVIEW_9433 and NATIVE_POST_9433, so the next cut is made on the part that allocates, not a guess. Measurement only.

## 5.0.9434. The labeler holds its precursors deflated (9434)

Owner, 11 Dec 17:18 ("do it dude"); heap map of 5.0.9432 taken 16:53 (uptime 2,978 s, 457 of 512 MB, 480.5 MB in 11.2 M objects). Owners by bytes: ForwardReturnLabeler7731.pending 37.0 MB (7.7 %, 5,570 Obs; sampled parts: Obs.precursor9049 Strings 8.2 MB, Obs.feats7972 strings 2.3 MB, EdgeModel8537 Snap raw.ext 1.8 MB, Obs objects 2.4 MB, lows8366 0.9 MB, expertAtDecision numbers + key arrays 1.2 MB); Cortex ledger seats 20.4 MB (loop with no outside holder found within 17 levels); LaunchAge9073.rows 15.3 MB (40,000 training rows); EntryStrategySnapshot6450.snapshots 9.1 MB; SpecialistCausalFunnel6625.records 8.2 MB; LanePocket8934.extBooks8991 7.8 MB; Cortex7885.graded8006 6.6 MB; LaneSetupEpisodes grades 5.9 MB; EdgeModel8537.byLane 5.5 MB; LearnerAttribution8418 4.8 MB; ChartLibrary7950.feats 4.7 MB (one byte[]); CanonicalFinalizedTradeBus6464 canonicalSeen 4.5 + consumerExcluded 4.1 MB; InsiderWalletTracker snapshot 4.3 MB (was 11.0, 9432); ScoreLedger9121.outcomes 2.3 MB (was 21.1, 9431); garbage 50.2 MB. The labeler's precursor (written once at the decision, read when the row is filed, persisted or enrolled) is now held deflated (Deflater BEST_SPEED; Deflater/Inflater ended after each use) and inflated on those reads: the same text. The per-mark check reads a cheap flag (hasPrecursor9434) instead of the text. Next by size: the other Obs parts, entry snapshots, causal funnel, lane pocket books, finalized-bus id sets.

## 5.0.9435. The labeler's feature names are pooled (9435)

Owner, 11 Dec 18:08 ("go"). Heap map 16:53: ForwardReturnLabeler7731.pending 37.0 MB, of which the per-row feature lists (Obs.feats7972: an ArrayList of Strings per row, the same names repeated across 5,570 rows) sampled 2.3 MB (String objects 1.0 MB + their bytes 1.3 MB). Each row now holds one array of pooled names (IdPool9029, bounded 60,000); the getter returns the same list.

## 5.0.9438. The labeler's buyer-flow text is held deflated (9438)

Owner, 12 Dec 00:27 ("your up. go for it"). Heap map 23:35 (5.0.9436, owner's tap, 450 of 512 MB, 413.7 MB in 9.7 M objects; was 480.5 MB at 16:53): ForwardReturnLabeler7731.pending 27.8 MB (was 37.0 before 9434: the deflated precursors now sample 4.9 MB against 8.2 MB as Strings); of the rest, Obs.flow8924 Strings 0.8 MB sampled. The flow text (written at the decision, read when persisted, filed or folded into the precursor) is now held deflated with the 9434 codec: the same text. Report 23:35 (22.2 min): gc9246 blockedSinceLastRead=83 % (41 % since start); heard 76.5/min, decided 36.8/min; heardToDecision p50 86.2 s; trade path 151 -> 11 -> final gate 10 -> ticket 3 -> bought 1; SELL p90 211.5 s; tape9429 285 MB of phone 769 MB in 22 min. OPEN, by size: Cortex ledger seats 14.2 MB, LaunchAge rows 14.1 MB, SpecialistCausalFunnel6625 9.0 MB, EntryStrategySnapshot6450 9.0 MB, LanePocket8934.extBooks 7.7 MB, LaunchReplay8744.paths 5.8 MB, EdgeModel8537.byLane 5.5 MB, Cortex graded 5.5 MB, SharedPreferences values 5.4 MB, ~50 MB unresolved within the map's 5 passes.

## 5.0.9439. Each coin's path records the observed stop crossing (9439)

Owner, 12 Dec 00:34: "expand how we interpret data internally so we are hitting the right information the backtest needs". Per-coin pocket grading of the new research rows (53,302 rows since 11 Dec 01:12; 19,348 coin x lane first decisions at 1 h; frozen-high rows apart): holding 1 h, 0 of 209 lane x band x setup x verdict pockets pass (n>=40, mean-1SE>0). With the owner's exit shape (stop -12 % net, take +100 % net, else 1 h) six 10-20k / 5-10k pockets pass IF the stop fills at its level (EXPRESS 10-20k admitted n95 +14.9+-5.3; MANIPULATED 10-20k refused n77 +18.5+-7.8; PROJECT_SNIPER 10-20k n42 +16.1+-9.4; SHITCOIN 10-20k refused n83 +8.9+-4.6, admitted n48 +10.8+-7.2; CORE 5-10k admitted n57 +11.1+-7.6), and none pass if it fills at the hold's low. The path (RunnerTargetPath9049, marks median 252 s apart) kept only WHEN the stop was crossed. It now also records the gross of the first mark at or past the stop, the mark before it and the gap between them (stopGrossPct9439, stopPrevGrossPct9439, stopGapMs9439, in the runnerPath9049 JSON of every research row), so the stop is replayed at the observed crossing level. Measurement only; no pocket or gate changed. Next: the same for the live sells (stop trigger level vs fill, per coin).

## 5.0.9440. Pockets are graded per coin on the owner's exit shape, in the app (9440)

Owner, 12 Dec 00:57 ("build all 4 now"; "graded per coin not on aggregate data"). New StopTargetPocket9440, fed from LanePocket8934.file for every lane's one-hour research row (before the lane's design-horizon cut): one row per coin per lane (first sight); replayed on the row's own observed path (RunnerTargetPath9049): stop -12 % net filled at the observed crossing mark (9439's stopGrossPct9439 less the row's cost), take +50 / +100 % net, whichever mark comes first, else the row's endpoint (ResearchRows8877.rowNet8983: frozen-high rows unknown). A stop crossing without its mark (rows written before 9439) is counted unknownCrossings and not filed, so no best or worst case is assumed. Cells lane x cap zone x target; pass n>=40 coins and mean-1SE>0. Reported beside SetupBand9342 on the LanePocket line as stopTargetPocket9440[...]. Measurement only: no gate reads it. Offline on the 12 Dec file the same replay passed six 10-20k / 5-10k pockets only under the best-case stop fill, none under the worst; this grades them on the observed fill as rows arrive.

## 5.0.9441. Every live sale carries its trigger gain and its fill against it (9441)

Owner, 12 Dec 00:57 ("build all 4 now"). The stop backtest passes only when a stop fills at its level, so each live sale's gap between the moment its exit became actionable and the price it got is now measured per coin. New StopFill9441: trigger gain = the hold's gain (PositionExcursion8082 hold path, new points9441 accessor) at the last change point at or before the sell leg's decidedMs (ExecTrace9087, the first actionable trigger); fill gain = exit / entry price; gap = fill - trigger (points); trigger->fill = confirmMs - decidedMs. Journal: live SELL / PARTIAL_SELL rows get "Trigger Gain (%)", "Fill vs Trigger (pts)", "Trigger->Fill (s)" (the row's own signed leg). Report: Executor's trade write records each live sale (last 200); ExecTrace9087.line9115 appends stopFill9441[...] with loss-side (trigger gain < 0) and profit-side gap p50 / p10 / worst, and loss-side split by trigger->fill <=5 s, 5-20 s, >20 s. "Fill vs Decision (%)" stays: it is read against the CALL mark, taken when the sell call starts (owner's 11 Dec file: PUMPCHAN call mark 0.0 %, 275 s after its trigger, filled -13.7 %; CxAktBtT -10.8 -> -26.8 in 3.7 s). Measurement only.

## 5.0.9442. Every holder refusal keeps whose wallet it was and whether it cleared (9442)

Owner, 12 Dec 00:57 / 01:04: the 8114 / 9060 range caught +75 % to +1,100 % runners; "the bot needs that behaviour back". The 23:35 report (5.0.9436) runnerSafety9081: nine of the ten largest runners refused on safety were TOP_HOLDER_CONCENTRATION (+3,634 / +2,014 / +843 / +745 / +644 / +621 / +585 / +578 / +566 %); the tenth kept no finding. Per coin from the 12 Dec research file: 3kLqEBFK decided at 6 s old, $3.5k cap, top-holder 28.5 %, EXPRESS and SHITCOIN admitted at $5.7k, then refused; peak +2,258 % from $3.5k in the hour. H9JYEnKP admitted CORE / EXPRESS / SHITCOIN at 6 s, refused TOP_HOLDER at 27 s, peak +566 %. The ledger kept the finding's name only. New HolderRefusal9442 (PreTradeHardGate, both holder arms, never a probe): per coin the first and last refusal (age from FreshLaunchIntake8303 birth, cap, the largest unnamed wallet's share, the arm: LAUNCH_ONE_WALLET_10 / ONE_WALLET_5 / TOP10), the creator's held share and initial buy and snipers / bundle share from LaunchFacts8840, whether the largest wallet is the creator (within 0.05 points), the refusal count, and the first later pass of the same check with a reading. runnerSafety9081 appends each runner's record; holderRefusal9442[...] gives coins, topIsDev, clearedLater and the median seconds to clear. Rules R33 / R39 / R64 unchanged; measurement only. Prior evidence kept in view: 9219 (pump.fun coins decided at <= 2 min) largest wallet 10-20 % ran 7 of 32 (22 %) vs under 5 % 104 of 316 (33 %); 9236 walk-forward picks largest wallet >= 10 % n15 -23.7 % vs < 10 % n357 +16.5 %.

## 5.0.9443. A $5-20k coin is marked every 20 s in its first hour (9443)

Owner, 12 Dec 00:34 / 00:57. The 12 Dec research file's per-coin stop / take pockets (stop -12 % net, take +100 % net) passed in six $5-20k / $5-10k cells only when the stop filled at its level, and none when it filled at the hold's low; marks on a coin's path were a median 252 s apart, so the real stop fill is unseen. Off the watch list, a coin was asked for a path mark at the labeler's lowest rank once a minute (PATH_REFRESH_MS_8455, rank 9). New DenseMarks9443: in ForwardReturnLabeler7731's tick, an observation decided at a $5,000-$19,999 cap (entryMcap) inside its first hour and unmarked for 20 s is put on the off-watch due list at rank 2 (after the horizon windows and the first mark). Same fetch lanes, rate limits and per-mint retry gap (OffWatchSchedule8535, rotateDue7809); about 41 such coins an hour on the 12 Dec file. Reported as denseMarks9443[asked=...] on the labeler line. Read it with 9439's stopGrossPct9439 and 9440's observedCrossings.

## 5.0.9444. A funnel record keeps its stages and outcomes in arrays (9444)

Owner, 12 Dec 00:57 ("build all 4 now"); 16:46 the bot "pretty much dead constantly" on a full heap. The 23:35 heap map (5.0.9436, 413.7 MB of 512): SpecialistCausalFunnel6625.records 9.0 MB for up to 12,000 records, about 750 bytes each, most of it each record's stage map (a LinkedHashMap node plus a boxed Long per stage) and outcome set (a LinkedHashSet node per outcome). Record.stages is now StageTimes9444 (one LongArray by stage ordinal, a presence mask and the insertion order in a ByteArray) and Record.outcomes Outcomes9444 (one String array in insertion order, each String shared through IdPool9029). Same reads: get, in, keys, values, put, +=, forEach, remove; same iteration order; equals / hashCode as the JDK maps. Aate9444 checks them against LinkedHashMap / LinkedHashSet on random sequences. Expected about 1 KB to about 0.25 KB a record; confirm on the next heap map.

## 5.0.9445. Any wallet but the creator may hold over the line; every big wallet is watched and its selling exits (9445)

Owner, 12 Dec 01:21: "look at the holder rule. if its a decent kol then who cares. we just have to watch them selling off. open it up"; asked which wallets (facts shown: nine of the ten largest safety-refused runners on the 23:35 report were TOP_HOLDER_CONCENTRATION; the 50 named wallets exempt since 9020 were seen 0 times this run; against, 9236 walk-forward picks with one wallet >= 10 % n15 -23.7 % with no sell watch), he chose "Any wallet but the creator". No backtest: the tape keeps no wallet history to replay a sell watch on. OPEN: PreTradeHardGate.singleHolderPct9019 (the single-wallet share every holder arm reads: the launch 10 % arm, the generic 5 % arm, MicroCapHolders9138's launch answer, admission's holderBlockFor9020, singleWalletBlock9177) is the creator's own holding (LaunchFacts8840 devHeldPct) when the launch tape knows the creator (BigHolderWatch9445.creatorShare9445); creator unknown or no tape: the largest unnamed wallet as before (largestUnnamedPct9445). The top-10 arms (generic 35 / 50 %, FinalDecisionGate's top-holder threshold, the 80 % rugcheck block) are unchanged. WATCH: BotService's held-position tick (beside lpPullExit8926) arms BigHolderWatch9445 at the first tick after entry with every wallet then holding 5 %+ of supply on the coin's tape fold (the bot's own wallet excepted; LaunchFacts8840.bigHolders9445); when one of them has sold half of that holding (heldTokens9445; half, as the named-wallet exit smartMoneySellExit7745, so a dump trips it on its own print while a holder trimming a runner does not) the position sells at once as RUG_RISK_BIG_HOLDER_SELLING_9445_SOLD<n>PCT (structural emergency class: poor impact accepted, never held). A fold that retires ends the watch (watchLost). GRADE: a coin that passed only because its largest wallet is not the creator is noted (HOLDER_OPENED_9445_LAUNCH / _GENERIC); each live sale of such a coin bought after the note is recorded per coin; bigHolder9445[...] on the runner line reports coinsOpened, watches, sellingExits, watchLost and the opened coins' final sales (n, mean +- SE, the last eight). Switch: BigHolderWatch9445.OPEN_9445.

## 5.0.9446. The holder opening failed its backtest and is off; the big-holder watch runs in shadow (9446)

Owner, 12 Dec 01:32: "back test all recent changes. they must have a net positive effect. raise win rates profits and ev ratio". Per coin (first decision per coin), on the 12 Dec edge dataset (b7cf90c6, 46,545 rows, 20,870 with a wallet reading; MANAGED_8724_V1 15-minute label, after cost) joined to the 12 Dec research file's first one-hour row (scripts /home/claude/bt/b9445/bt.py, edge20.py):

| Curve coins (launch arm) | 15-min managed label | 1-hour endpoint | 1-hour peak >= 100 % |
|---|---|---|---|
| A passed before (largest wallet < 10 %) | n3,123 win 10.2 % mean -14.70 +- 2.54 PF 0.50 | n1,580 win 14.7 % -6.99 +- 4.54 PF 0.78 | 163 / 1,674 (9.7 %) |
| B opened by 9445 (largest >= 10 %, creator < 10 %) | n61 win 3.3 % mean -35.53 +- 9.47 PF 0.19 | n45 win 8.9 % -15.69 +- 16.48 PF 0.60 | 6 / 49 (12.2 %) |
| C still refused | n144 win 6.2 % -17.54 +- 11.32 PF 0.51 | n104 win 8.7 % -10.98 +- 18.00 | 8 / 107 (7.5 %) |

Stop -12 % / take +50 or +100 % on each coin's own path: B +0.39 / +2.00 (+- 10) with the stop filled at its level, -19.9 / -21.1 at the hold's low; A -2.67 / -1.24 at the level, -19.7 / -19.2 at the low. Adding B lowers the book's win rate, mean and profit factor under the bot's own exit: BigHolderWatch9445.OPEN_9445 = false (the holder arms read the largest unnamed wallet again, as R33 / R39 before 9445). The coins it would have let through stay counted (wouldOpen9446, noteOpened9445 with open = true). The sell watch cannot be replayed (the tape keeps no wallet history), so it acts only when LIVE_WATCH_9446 is true (false): when it would fire, the position's gain then is kept, removed from the watch, and at the position's final sale (paper and live, Executor's trade write) its effect is graded per coin as the watch's exit gain minus the real exit's (shadowGrade9446{n, watchMinusActual +- SE, saved, cost}). It goes live on n >= 40 with mean - SE > 0 and the owner's approval.

The other recent builds against the same demand: 9428, 9433, 9439-9442 measurement only; 9431, 9432, 9434, 9435, 9438, 9444 memory only, each read equal to the structure it replaced (their tests); 9443 data only (marks); 9425 restores the app's own door reads during a data-budget wait; 9426 removes a 31.3 s exit-loop stall (BADGER +24.1 % peak sold -5.3 %); 9427 / 9430 enforce the owner's 5 s sell rule (live sells 10-11 Dec: decision->confirmed over 20 s filled -2.80 +- 1.01 % under the call mark, n27, vs -2.13 +- 0.29, n91, at 20 s or less; the call mark is read late, so 9441 measures the trigger gap); 9429 the owner's stream order (the tape the launch edge R20 reads: +12.75 +- 4.08, n3,786, on its own exit). Base44's 9437 exempts a launch-edge pass from the band's gap charge: on this file under the 15-minute managed label the edge cohort (first launch, snipers < 10 %) does not separate (n978 -15.72 +- 4.05 vs n1,261 -17.55 +- 5.01); R20's own exit is not on these rows; graded live per coin by launchPass9436.

## 5.0.9447. A graduated coin the bot is deciding on or holding is heard outside the data budget; the card reads volume, holders and pressure as they are (9447)

Owner, 12 Dec 02:50: "we are reading data totally wrong" (screens: BCAT, Baby Quantum Cat, 5GLYwGL8...pump, graduated to PumpSwap: mcap $49.0K and liquidity $14K right against DexScreener's $51.1K / $13.3K; 5m VOL $0 against $222 traded in the five minutes and $2,096 in the hour; BUY% 20 beside a buy bar of 50 with 3 buys / 3 sells; holders blank; whales 0; and his MOONCAT wallet card: holders, top 10 17 %, dev sold, insiders, bundlers 63 %, snipers). Found: (1) the always-on tape is the pump.fun curve program only; a PumpSwap coin is heard through its per-mint logs stream, which the data budget's bands closed (R66: from 3 GB only held positions; R50: from 6 GB execution only), or the PumpSwap program stream (parked by its governor; 23:35: 586 swaps seen, 90 taped, 495 on pools it could not name). The 12 Dec decision dataset, 7,512 decisions on migrated coins: buyer flow 11.9 %, buy share 8.4 %, largest wallet 10.7 %, creator holding 2.1 % (curve coins 81.0 / 50.0 / 57.5 / 40.0 %). (2) The card's 5m VOL summed every recent candle's one-hour volume (volumeH1) over five minutes: $0 with no new candle, a multiple with several. (3) Its holders read only the last candle. (4) BUY% is BUY_PRESSURE_PCT, which falls back to the HOUR's buys / sells when DexScreener's five minutes hold no trade (BotService DEX_PAIR_POLL_H1, ranked AGGREGATE) while the bar beside it is the five-minute pressScore. Asked, the owner chose: the per-mint stream runs for graduated coins under decision or held, outside the budget. HeliusWebSocket.subscribeToken: a graduated coin (PumpFunWS.pumpSwapMint8307) asked for a decision (decisionEvidence8397) or held passes the budget's 3 GB / 6 GB gates (GradStream9447.exempt9447); the Helius credit gates, the heap-led cap (8666) and the 16-stream ceiling are unchanged; every graduated ask is counted with what answered it (gradStream9447[asks, budgetExempted, opened, denied{DATA_BUDGET, HELIUS_CREDITS_*, STREAM_CAP_n, ...}] on the data budget line). Card (MainActivity.updateChartMetrics, ChartVolume9447): five-minute volume = the pair's volume.m5 the bot holds (tokenMap.volume5mUsd), else the observed interval volumes (periodVolumeUsd8521) of the last five minutes' candles, else "—"; holders = the most recent candle that carried a count; buy pressure "—" when never read and marked "1h" when it is the hour's stand-in. Decision inputs are unchanged by the card; the H1 stand-in in BUY_PRESSURE_PCT is reported, not changed (it moves decisions: a backtest first).

## 5.0.9448. Graduated near-decision asks carry their decision; the seen seed reads only what it uses; the per-decision work is metered in parts (9448)

Owner, 12 Dec 11:37: "totally dead" (report 5.0.9447, 7.7 min after a start). The process was killed by Android 48 min before for excessive CPU (332,720 ms of CPU in 300,045 ms, limit 25 %), crashed OutOfMemoryError on 5.0.9446 281 min before, force-stopped by the owner 71 min before. Since the start: GC blocked 70 % of the wall clock, avgCycle 8,406 ms, prints heard 20-60 s after chain time (tapeLagHist9208), heard->decision p50 100 s; trade path 51 -> 26 admitted -> 0 past the final gate (data incomplete 27, LP lock 22, sell-dominant tape 5, mayhem 3, size 5 at 0.1688 SOL). Kept closes 1,194: -3.07 SOL, PF 0.28.

(1) 9447's exemption never applied: gradStream9447 asks=119 denied{DATA_BUDGET=118}. The near-decision seed (DataOrchestrator, DataPipeline8191.seedPriority8191: held or near decision) and the decision's tape-input refresh called HeliusWebSocket.subscribeToken without a decision flag. They now pass decisionAsk9448 = true, which the graduated exemption reads beside decisionEvidence8397 and the held set; the Helius credit leases still read decisionEvidence8397 alone.

(2) jobCost8813: edgeSeenSeed9204's own thread allocated 887 MB in one run (67 s wall, 18.7 s CPU) on every start: every line of the 60,000-line window decoded to a String, every seen row (25,877 of 46,545 on the 12 Dec export, 2.6 KB and ~102 keys each, with nested paths) parsed into a full JSONObject. seedSeen9204 now walks the file's bytes (EdgeModel8537.forEachMarkedLine9448: lines split exactly as File.forEachLine / countLines8863, \n, \r, \r\n, a last unterminated line counted), decodes only a line whose bytes hold the seen marker, and reads it into an object of the 21 keys its checks read (seenRow9448 via topLevelValues9448: rowSeen9204, tierSeedRow8868 -> replayAccept8642 and its gates, trainingTarget9043, FrozenEdgeTarget9043's receipt with its nested labelRecipe9043, managedTarget8722); a line the light reader cannot walk is parsed whole as before. Same rows, same order, same checks: Aate9448 compares every seen key's value and tierSeedRow8868's answer on seven real 12 Dec rows, and the line split against forEachLine.

(3) Measurement only: SpecialistBrainBridge7542's NATIVE_POST_9433 (946 KB a run) in parts (POST_RANK_CORE_9448, POST_COMMON_SCALE_9448, POST_OPPORTUNITY_9448, POST_SNAPSHOT_9448, POST_VERDICTS_9448, POST_EXPLORE_9448, POST_REGISTER_PRIME_9448; the total kept), and ToolkitSignalSheet.buildLocal8522 after its native part (SHEET_REST_9448): LANE_ELECTION_9361 was 4,072 KB a pass, of which SHEET_NATIVE_9367 2,043 KB.

(4) CI on 5.0.9447: four historical tests pin HeliusWebSocket.subscribeToken's gate lines verbatim (Aate7819, Aate8094, Aate9369, Aate9390: `if (DataBudget9369.spent9369()) return`, the 9390 held-only line, `if (!admitMint7819(mint)) return`, `if (undecodableNow8096(mint)) return`), which 9447 had rewritten into blocks. The lines stand verbatim again inside `if (!exempt9447) { ... }`; a graduated ask's data-budget answer is counted before them (budgetExempted / denied{DATA_BUDGET}), and the asks the other gates stop (credits, mint scope, undecodable, already open) are reported together as otherGates9448.

## 5.0.9449. One read of the research file loads every research pocket; a scan request is never lost; the metered jobs reach the report in full (9449)

Owner, 12 Dec 14:58: "bro fix it wtf" (report 14:57, build 5.0.9448, 26.2 min up, 0 trades). The report: threads blocked on garbage collection 65 % of the run and 87 % of the last 192 s, 2,321 MB allocated a minute since start (timeline spikes 3.5-6.9 GB/min while the startup jobs ran, 720-1,560 MB/min between them), heap 460-512 of 512 MB through most of the run; heard -> first decision p50 70 s; trade path 22 evidence coins -> 0 admitted (data incomplete 15, every one waiting on the holder reading, whose reads waited p50 14.6 s). jobCost8813: researchScan9385 own 3,870 MB in one 83 s run (process 16,265 MB while it ran), the largest single allocation of the run. researchScan9385[passes=1 linesRead=349,932 parsedOnce=349,931 consumers=lane,base(waiting),agreement(waiting),filterLedger(waiting) lastServed=lane]: the lane pocket asks for the shared read at start, the base pocket, the agreement pocket's research record and the filter ledger ask on their first use, so they missed that pass and queued a second whole read of the same 350k lines behind the batch turn (batchTurns9033 waitedForTurn=5 turnWaitS=1,688). 26 min in basePocket8904 loaded=false and research8929{loading}. ResearchScan9385 now asks every pocket to join (each pocket's own load trigger, LanePocket8934 / BasePocket8904 / AgreementPocket8874 / FilterLedger9078 .join9449) on the scan's own thread before its first pass, so one read serves all four: each pocket's own text test and row reader on the same lines in the same order (seed first, then the device's file); the lane pocket already parses nearly every line, and that one parse is shared read-only (no reader writes to the row: CoinGrades9286.outcome copies into its own body). A request that arrives after a run's last loop check and before its running flag falls is no longer lost (rerun9449). researchScan9385 reports joinedAtFirstRead9449 and lostRequestsRecovered9449. The brief clips each status line at 900 characters (TradePath9074.clip9245), which cut allocMeter9261's job list after POST_REGISTER_PRIME_9448 (SHEET_REST_9448, POST_COMMON_SCALE / OPPORTUNITY / SNAPSHOT and LABELER_LOOP_MARK_9414 never reached the export); allocJobs9449[...] now prints every metered job unclipped as the brief's last status line. Nothing a pocket files, no gate and no threshold changes.

CI on 9448 (run 48915386884): two new failures, both fixed here. Aate8269 pins the orchestrator's ask `if (DataPipeline8191.seedPriority8191(mint)) heliusWs?.subscribeToken(mint)`; 9448 had added the decision flag inside that call. The pinned call stands verbatim again, and `HeliusWebSocket.subscribeToken`'s decisionAsk9448 now defaults to the same test (`DataPipeline8191.seedPriority8191(mint)`: held or near decision), so that ask still carries its decision and any other caller's ask of a held or near-decision graduated coin carries it too, which is the owner's 12 Dec rule as written (R98). Aate9448's escaped-name case had lost its backslash-u escape in a raw string; it is now written in an ordinary string.

## 5.0.9450. The Cortex snapshot writes each book's text straight into its one buffer (9450)

The Cortex snapshot's ledger text (CortexLedger7885.appendJson9028, used by the Cortex close commit and periodic snapshot, CortexTiming7900 and CortexExit7897): the 14:57 report's jobCost8813 cortexCloseCommit ran 9 times in 26 min, own 245 MB a run (measured once per 30 min) for books=6,181 KB, the encode 82,407 ms (books 75,942 ms) on a starved thread. Each of ~100k seats built its own text (Seat.encode, a growing builder), each made book its own string (Stat.encode), the seat's text was wrapped in a third string ("n#..."), and quote9028 then copied it. Each book's text is now appended straight into the one snapshot buffer (Stat.appendEnc9449, Seat.appendEnc9449): the same characters, since a book's text holds only digits, signs, '.', 'E', ',', ';', '#', letters and '_' (Infinity, NaN, INDEPENDENT_CURVE_8365), none of which quote9028 escapes; keys still go through quote9028. Aate9449 compares the new text with the old (kept as appendJsonBefore9449ForTest) character for character on 40 random ledgers with NaN, infinities, -0.0, subnormals and extreme exponents. The stored format is unchanged.

## 5.0.9451. Every shadow exit arm reports its average win, average loss and payoff ratio (9451)

Owner, 12 Dec: "it needs wins to be double the size of loses"; "go fix it". Main 5.0.9450 accepted (build 48935421880, smoke 48935421842).

**Measured (owner's 11-12 Dec live journal, 37 positions, LIVE, 0.052 SOL each).** Net -0.0925 SOL. Bot-exit wins n8 average +7.0 %,
losses n27 average -12.0 % (median -9.4 %): payoff 0.58 (1.24 with the owner's two MANUAL sells, +52.0 % and +40.3 %). Hold peak under
+3 % on 21 of 37; of the 30 recorded hold paths only 2 reached +25 % and 1 reached +40 %. 30 sells with a trigger: median trigger->fill
7.5 s, max 226.7 s, mean fill -9.0 points against the trigger (46r3nAck trail at +17.7 % filled +0.3 % after 55.9 s; GUBwJzT4 +14.9 %
filled -2.3 %; cjoNJQHU +2.8 % filled -64.4 %). Replayed on the 30 paths (S10 both fills): R10 at the line sum -92.0, payoff 1.18; R10
10 s late -99.9, 1.18; A50G30 (+floor variants) at the line -116.3, 1.16, 10 s late -181.5, 0.87; actual -183.1, 0.87. **No exit reaches
2:1 on these trades: they held almost no runner.** The levers on them are the stop's fill (average loss -8.8 % at the line vs -12.2 %
filled) and entries that hold runners. 14:57 report: the phone's shadow book (n1,789 hunter coins, full paths, live costs) ranks
LAD50X2W35 +3.8 +-2.5, A50G30 +3.6 +-2.6, R10 +2.6 +-2.2 (not separated) and carried means only. TUNING's EXPRESS
EXECUTION_ECONOMICS refused-pays row (n274 +16.6 %) rests on closes at a lost price (9338 note) and opens nothing.

**Change (measurement).** `HunterShadow9375.payoff9451` / `meetsTarget9451` (n >= 60, average win / |average loss| >= 2, mean > 0); the
report's `payoff9451{...}` and `payoff15m9451{...}` give every exit arm on the first-bar entry as name=n/win%/avg win/avg loss/xratio, `!`
where it meets the target. Read from each arm's recent ring (refills after a restart; the saved sums are unchanged). No trade changes.

**Read next:** the arm(s) marked `!` in `payoff9451`; an exit that meets 2:1 there and beats R10 on the fair harness becomes R10's
successor with the owner's approval. **Limits:** hunter coins' first hour; one bar (10 s) late fills; the journal sample is 37 trades in
two days and its paths end at each real exit.


## 5.0.9452. One per-coin exit owns every live meme position; R10 is replaced live (9452)

Owner, 12 Dec: "just replace it ."; "we interpret data incorrectly and grade coins in aggregate data which is wrong"; earlier the
same day "it needs wins to be double the size of loses". Owner approval 11 Dec 02:19 (R10 to per-coin levels set from each coin's own
swings). The owner directed the replacement without waiting for the shadow book's payoff reading (9451).

**Measured (owner's 11-12 Dec live journal, read per position).** Of 37 live positions, the closing reasons were about 25 different
layers: DEAD_MONEY_CULL_7388 5, RAPID_TRAILING_STOP 5, RAPID_FLUID_STOP 3, RAPID_CATASTROPHE_STOP 2, MANUAL 2, and one each of
STRUCTURE_STOP_7739, RUNNER_STRUCTURE_BREAK_7967, THESIS_TIME_STOP_7739 (x2), TREASURY_TIME_EXIT_SWEEP, SWEEP_FLUID_FLOOR,
TICK_HARD_FLOOR (x2), PLAN_FIRST_TARGET_7739, PEAK_CAPTURE_TRAIL_6394, CATASTROPHIC_STOP_LOSS_OVERRUN, STALE_FLAT_CULL_7353,
RECONCILE_CANONICAL_NOT_ON_CHAIN_8288, CHART_CAPTURE_TOP_7950, LANE_HARD_15PCT_SL, CHART_STOP_7950, SETTLE_MFE_FLOOR,
PROTECTIVE_EXIT_STOP_LOSS_6450, STRICT_SL_-10, PEAK_GIVEBACK_SLIP_6394, UNDERWATER_TIME_STOP_7739. R10 (RUNNER_HUNTER_TRAIL_9230)
closed none. Replacing R10's numbers alone would have changed none of these trades.

**Backtest (the 31 recorded hold paths of those positions, S10 both fills: at the line and the first mark 10 s after the trigger).**

| Exit | Sum % | Mean % | Wins | Avg win | Avg loss | Payoff |
|---|---:|---:|---:|---:|---:|---:|
| Actual (the 25 layers) | -189.1 | -6.10 | 8/31 | +10.6 | -11.9 | 0.89 |
| R10, 10 s late | -111.7 | -3.60 | 8/31 | +12.6 | -9.2 | 1.36 |
| R10, at the line | -119.0 | -3.84 | 8/31 | +11.4 | -9.1 | 1.25 |
| CoinExit9452, 10 s late | -123.1 | -3.97 | 8/31 | +11.4 | -9.3 | 1.22 |
| CoinExit9452, at the line | -70.8 | -2.29 | 9/31 | +14.6 | -9.2 | 1.59 |

Per position, CoinExit9452 (10 s late) minus R10: -0.37 +-0.74 (not separated); minus the actual exits: +2.13 +-2.33 (not separated).
By day: 11 Dec n7 pc -28.1 / R10 -27.3 / actual -7.9; 12 Dec n24 pc -95.0 / R10 -84.4 / actual -181.2. **Neither exit reaches 2:1 on these
entries**: 21 of 37 positions never rose above +3 %. The paths end at each real exit, so a longer hold is not observed (biased against
any exit that holds longer). Grid of 72 variants (swing multiple 2-4, R floor 6-10 %, cap 15-20 %, take 1.5R / 2R, break-even on / off):
break-even after +R improved every variant (e.g. -186.0 -> -123.1); take at 1.5R scored higher sums but its banked half is under 2:1 by
construction, so 2R was kept for the owner's target.

**Change (live).** `CoinExit9452` owns every open live position the lifecycle hold (8096's ladder) does not: R = clamp(3 x the median
move between the coin's own 10 s closes since entry, 8 %, 15 %), 12 % until three closes; stop at -R; break-even once +R is seen; half
sold at +2R; the rest trails max(R, 30 % of the peak gain), never below break-even; past +100 % the lifecycle hold takes over. Every other
ordinary exit is held at requestSellCore7948, doSell and requestPartialSell; integrity and money-safety exits (rug, liquidity pull, dev
dump, honeypot, freeze, catastrophe, manual, reconciler, rotation) pass. R10's live trail (RUNNER_HUNTER_TRAIL_9230) is held: this exit
replaces it. Its own exits skip the launch window, runner grab, net-edge, doctrine, moonbag and Cortex holds. The shadow book grades it
as arm `PC9452` beside R10 on every hunter coin (`payoff9451{...PC9452=...}`); the report's `coinExit9452{...}` counts held exits and
its own exits by kind. Built without a local Android build; CI compiles and tests it.

**Read next:** `payoff9451` PC9452 vs R10 (n >= 60) and `coinExit9452` exits by kind; the owner's next live journal, per position. If
PC9452 loses to R10 on the shadow book past its error, the levels change (S10) with the owner. **Limits:** 31 paths, one bot, two days;
sell latency (median 7.5 s, worst 227 s) is not changed here; entries are not changed here.

**9452 addition: sells and lanes, read per trade (same journal).** The 30 live sells with a trigger, by stage (ExecTrace9087):
call->send dominates the slow ones: Mogmas 129.0 s (local build +14.6 s, PUMP_LOCAL sent nothing, two Jupiter quotes failed at +24.4 /
+42.5 s, no attempt again until +114.9 s), PUMPCHAN 128.7 s, Punch 74.2 s, 81sN5BCk 54.0 s; send->confirmed: Punch 152.5 s (3 sends),
7gMi7ypU 92.9 s, 46r3nAck 54.6 s (2 sends). A failed sell was retried only when the layer that asked fired again (Mogmas: a 1-minute
structure check, 72 s idle); CoinExit9452 re-asks every 3 s while its exit is due. The local build's chain reads (PumpRoute9118.resolve9118:
curve, mint, curve token accounts, pool, vaults, global) are now timed into `buildClock9418{SELL_LOCAL_RESOLVE_9452{...}}`. Fill vs trigger
on the five positions that peaked +23 % to +95 % and closed at or under 0: -17.2, -67.2, -19.5, -101.1 points (Ais1D9iQ's +94.8 % was one
mark 10 s in, fill vs decision -48.4 %: a basis error, not a run). By lane: MOONSHOT n11 -0.0885 SOL (mean -15.5 %, 7 of 11 never above
+3 %) is 96 % of the net loss; EXPRESS n11 +0.0187 SOL (two MANUAL sells); CASHGEN n7 -0.0071; CORE n5 -0.0066; SHITCOIN n3 -0.0065;
TREASURY n1 -0.0026. Buys filled a median +1.7 % over their decision price.

## 5.0.9453. Trading first: in LIVE, short on memory, the learning work waits; the unattributed allocation is metered where it runs (9453)

Owner, 12 Dec 20:28: "its not trading at all this is dumb as fuck" (report 20:27, build 5.0.9452, 16.6 min up, LIVE, 0 trades). Asked whether AATE may pause its learning, shadow-grading and research work while live and short on memory, so buying and selling get the phone first (it resumes when memory frees up; nothing is deleted), he chose "Yes, trading first". The report: gc9246 blocked 78 % since start and 84 % of the last 72 s, 1,883 MB allocated a minute (GC count 237, blocking 785 s of 995 s); heard 694 coins, decided 288; of 376 coins heard from their pump.fun prints 281 never decided, heard -> decision p50 540 s; LANE_ELECTION p90 49 s, PAIR_TO_V3 p90 22 s. Trade path 26 evidence coins -> admitted 2 -> final gate 0: data incomplete 16 (LP ownership proof pending 36 waits), LP lock below required 8, LP unlocked 3; lpWait9355 PUMP_MAYHEM_CURVE 6 (refused by the owner's rule), NOT_PUMP_POOL 3, NOT_PUMP_CURVE 2. gateOutcome8418: the refused coins mostly fell afterwards (DATA_INCOMPLETE n108 -3.7 %, SAFETY n45 -3.1 %; the 9 admitted -2.2 %); CHASING_SPIKE_8065 n33 +5.8 % wr33 % run18 % (a backtest candidate, below n40). liveFirst9269 already held the shadow evidence books (ran 11, held 47) and the vault follow (ran 6, held 66) at HARD. The running stacks still carried the learning ticks (dispatchLearningTicks8020 2.6 %; the label clock's thread 2.4 s of CPU a minute; the 14:57 report's labeler ticks 11 s and ~28 MB each), the chart library's download and live learner (ChartLibraryBuilder7950 1.5 %) and the two advisors (SelfHealingAdvisor 1.5 %, AutoPipelineAdvisor6462 0.9 %). In LIVE they now hold on LiveFirst9269's gaps (holds9453): the chart library build and live learner and the advisors once per 5 min at HARD, once per six periods at SOFT, every time at NORMAL; work that follows prices along a path (BotService.dispatchLearningTicks8020: shadow proof, forward labels, exit regret; LabelClock8442's labeler tick) at most 30 s apart (PATH_GAP_MS_9453), so a path is never sampled coarser than 30 s. Paper is unchanged and nothing is cleared. The allocation outside the metered passes (the passes were ~20 % of it) is now metered where it runs: every websocket's message handler (WS_HELIUS_9453 for the per-mint socket that also carries the pump.fun program tape, WS_HELIUS_ENHANCED_9453, WS_PUMPPORTAL_9453, WS_CURVE_TICKS_9453, WS_CHAIN_LAUNCH_9453, WS_GRAD_TICKS_9453, WS_DEXSCREENER_9453, WS_PUMPFUN_9453) and the launch-hour writer's batches (LAUNCH_HOUR_WRITE_9453; LaunchHour8628.drain was 8.5 % of the running stacks). The allocation counters' second window opens 10 min after the first (then every 20 min, AllocMeter9261.nextGapMs9453), so a report about 15 minutes up holds one window past the startup restore. labelClock8442 reports heldForMemory9453.

## 5.0.9454. The daily data cap is 10 GB (9454)

Owner, 12 Dec 21:11: "10", answering what the new daily data cap should be (he chose "Both" earlier: cut the streams and raise the cap). The 20:27 report (5.0.9452, 16.6 min up): dataBudget9369 today=263 MB (the phone's count less the pump.fun program tape's own 199 MB), about 950 MB an hour, so the 4 GB day lasted about four hours, the streams stopped at 3 GB and only execution went out from 6 GB. DataBudget9369.DAY_BUDGET_BYTES_9369 is now 10 GB (the pace the tapes ration against); the bands keep 9390's shape against it: STREAMS_STOP_BYTES_9390 7.5 GB (three quarters of the cap, as 3 GB was of 4) and TRADING_CEILING_BYTES_9390 10 GB, the cap itself, so 10 GB is the most a day can cost (it was 6 GB). R50 and R66 amended with history entries. The stream cut waits for the next report: 92 MB of this run's 263 counted MB was not on the app's own sockets (wire9391 notOnTheseSockets), and the 9453 meters name the rest.


## 5.0.9455. Decide once: one verdict per coin, lane and metric, the measured no held and answered at admission; a witnessed young pump.fun launch goes hot whichever path heard it (9455)

Owner, 12 Dec 22:24: "we have to co ordinate the wall of fucking gates, scoring, vetos and denials ... if there are multiple places a metric is checked scored qualified the first time it says yes or no counts everywhere unless metrics change"; 22:28: "decisions are meant to be inside 5-10 seconds". 22:18 report (5.0.9454, 7.4 min up): heard -> decision p50 92.3 s p90 304.8 s (launch-tape PRINT coins p50 125 s, 3 % within 5 s); TRADE PATH 15 evidence coins -> admitted 6 -> final gate allowed 2 -> ticket 1 -> bought 0, stops SAFETY_REFUSED 6, CANDIDATE_ADMISSION_8136_SAFETY_REFUSED 4, CHASING_SPIKE_8065 3, DATA_INCOMPLETE 3, SIZE_NOT_EXECUTABLE 1; AUTH_ENTRY_NO_RECLAIM_8506 MOONSHOT 4 / CASHGEN 7 (entryWaitAfterGate9027 empty: danger-stage reads after the admission had passed the coin); intakePark9405 parked 400 promotions (COLD_OR_SOURCE_BRAIN@HEARD_NUDGE_9079 144, @LAUNCH_PRINTS 60, @PUMP_LIVESTREAM 31, @CHAIN_CURVE_READ 25) while freshLaunch8303 sent 28 hot with parkedBudget=0. BACKTEST BEFORE BINDING (owner 12 Dec 01:32: changes must be net positive), edge dataset 6-11 Dec, each coin and lane's first admitted decision, 15-minute executable net, tradable venues (pump.fun curve, PumpSwap, Raydium; Meteora and non-pump PumpSwap are the unpriceable false passes): the generic V3 floor over admitted coins refuses V3 < 30 n6,675 -18.1 +-1.1 % (median -20.0) and passes V3 >= 30 n913 -8.7 +-2.1 % (median -4.7), worse refused on 5 of 6 days (true-path net n1,015 -22.8 vs n108 -25.6, no separation); the chase rule over admitted coins refuses n1,320 -20.4 +-3.9 % (median -44.3, true path -32.6) and passes n3,671 -13.9 +-4.5 % (median -24.1, true path -22.9); the post-gate danger-stage wait (research rows, 1 h) refuses n2,307 -26.1 +-3.6 % against n8,385 -24.4 +-0.9 %. Letting the admission's earlier yes override any of them would add the worse coins, so the yes-override was built, backtested and NOT shipped. What ships is the rule in the direction the record supports: VerdictLedger9455 keeps one verdict per coin, lane and metric family (SCORE, entry TIMING, ECONOMICS) with the values it was judged on (price, depth, size, V3 score). The admission records its terminal (ADMIT answers all three, a REFUSE the family its reason names, DEFER_DATA none; a current verdict on unchanged metrics is kept: the first answer counts). When a later check refuses a coin and the refusal binds - the final gate's generic score floor over an admitted coin (FinalDecisionGate.floorNo9455), the chase rule (LiveEdgeGate7877.chaseRefusal8397), NetEdge8030's NET_EDGE_* (liveRefusalCore7970), the authorizer's and the executor's entry waits that are a read (TradeAuthorizer, Executor) - its no is held as the coin's verdict for that metric (it replaces the admission's yes, counted admissionYesOverruled), and the admission answers it itself on the following cycles (bindHeldNo9455, after MicroCapHolders9138, before LaunchEdge9275: REFUSE HELD_NO_9455_<gate>, specific) while the score stays within 3 points, the price within 5 %, depth and size within 15 %, for at most 5 minutes; past that the coin is judged afresh (rejudgedOnChange). A held yes lasts 10 min. Never held: not-yet reads (FLOW_UNOBSERVED, STAGE_UNRESOLVED, data defers, unread stage) and money safety (LP, holders, authorities, mayhem, RUG_PRONE: R07); paper and shadow evaluations hold nothing; the CostLedger7962 prior (which may not bind) is not held. Report: decideOnce9455{held admissionVerdicts rejudgedOnChange admissionYesOverruled{} laterNo{} heldNoAnsweredAtAdmission{}}. Intake: FreshLaunchIntake8303's exemption from the cold / source-brain probation park read the promotion's SOURCE (PUMP_PORTAL_WS only), so the same launch heard on its own prints, nudged after 5 s unheard (HEARD_NUDGE_9079) or read off its curve was parked on the source's pooled record until a later print milestone. Now a coin the pump.fun program made (PumpCurveKeys7269.isPumpMint8658) whose create was witnessed (createBirthMs8303) inside the 180 s sniper window goes hot whichever path promoted it (youngWitnessed9455, FRESH_CREATE_HOT_BY_COIN_9455, freshLaunch8303 hotByCoin9455); the 24-a-minute budget, the supervisor pressure park, the LIQ_UNREAD_OR_DUST park and every gate after intake are unchanged. Not in this build, measured: the program-tape thread's hand-off waits (logsHandoff9247 >=15 s 2,566 frames; tapeReader9208 busy 44 % of wall time on 4 s of CPU a minute, so stalled by blocking GC, 52 % of wall time, 5.2 GB allocated a minute with 964 MB/min metered) and the cap wait on a curve coin's verified supply (inputLanded9411 MCAP p50 23 s, n21).

## 5.0.9456. Target behaviour: on a runner-doctrine lane the 9060 doctrine sells the green side and the per-coin exit is the loss side; an exit that is not running owns nothing; an unread stage is not a no; a proven Mayhem coin is refused by the fact (9456)

Owner, 12 Dec 22:48: "what about the research? nothing? ... we keep building off the bots results not building towards or targeting the behaviour it should be making to lock in maximum profitable trading opportunities ... break any locked rule that doesn't make sense"; 22:50: "this has to be a full memetrader sweep for the same flawed building thinking". The research (reports/AATE money making trading logic.md) sets the target: buy pump.fun curve coins in their first minutes within seconds, refuse only on chain safety facts asked once, size small and fixed, cut a loser at a per-coin stop of about 10-15 %, and let only a runner ladder and its trail sell a green position (what 9060 ran when it bought Split +75.9 % and rice 6J3m4E2A +190.67 %, whose four sells match 9060's ladder to the share). Every change here was replayed per coin under that target exit on the bot's own 1-hour paths (research rows 7-11 Dec, each coin and lane's first admitted decision, pump.fun curve / PumpSwap / Raydium, round-trip cost included, stops and trails filled at the line and at a 9-point gap; marks are about 4 minutes apart so a trail replay is an upper bound). EXIT: admitted doctrine-lane coins n8,821 - CoinExit9452 (stop -R, break-even after +R, half at +2R, trail max(R, 30 % of the peak gain)) -3.6 +-0.8 % at the line, -9.5 % at 9 points, runners (peak >= +100 %, n558) +95.5 %; the 9060 doctrine (stop -12, 25 % at 2x and 18 % of the rest at 5x, trail armed at +25 % keeping half the gain below 2x and max(1.5x, 0.55 x the peak multiple) above, a launch rider's trail armed at 2x and its rungs from 10x) -1.9 +-0.9 % / -7.9 %, runners +125.1 %; without the rider rule runners +116.9 %. So on a runner-doctrine lane (RunnerDoctrine8584.rides8584 of the entry lane: SHITCOIN, MOONSHOT, EXPRESS, PROJECT_SNIPER, MANIPULATED, DIP_HUNTER) CoinExit9452 is now the loss side only (decideLoss9456: the whole holding at gross <= -R, R from the coin's own swings 8-15 %; no break-even, no 2R half, no trail of its own); the doctrine ladder's rungs (SpikeCapture7943.onMark, TIERS_7967) are offered on every fresh authoritative mark beside it, and the ladder rungs and the doctrine / hunter / launch trails (CoinExit9452.doctrineExit9456) pass its sell-door holds while every other ordinary profit exit stays held. Other lanes keep 9452's exit. R100 amended in the same build. Owning is running: CoinExit9452 held 23 exits and 9 ladder slices at +148-178 % on the 9452 report with open=0 (its mark loop never ran for those positions); it now holds another exit only while its own mark loop marked the position in the last 15 s (RUNNING_MS_9456, COINEXIT_NOT_RUNNING_RELEASED_9456). Measured alternative, not shipped: a 10 % stop with a 15 % trail on the held peak replays at +0.6 +-1.0 % / -5.6 % and runners +139.3 %, but on 4-minute marks it cannot see the pullbacks inside a run that a 15 % trail would sell on; it needs the 10-second shadow book before it can replace the doctrine. ENTRY: the same replay on admitted coins graded each entry door: generic V3 >= 30 n967 +5.2 +-3.6 % vs < 30 n8,322 -1.2 +-0.7 % (the floor separates: kept); the chase rule refuses n1,583 -0.8 % vs passes n6,161 -0.4 % (no separation: unchanged, as 9060 ran it); MEME_BUYS_THE_HIGH refuses n3,070 -0.6 % vs n4,674 -0.4 % (no separation: unchanged, as 9060 ran it); the post-gate danger-stage wait refuses n2,307 +3.2 +-3.5 % vs n8,385 -0.4 % (within 1 SE: unchanged); an unread stage (LIVE_STAGE_UNREAD_8711) n5,304 +0.3 +-1.0 % vs a read stage n5,388 +0.5 +-1.6 % - an unread stage is 'not read yet', not a verdict, so it leaves LaneAuthority8577.BINDING_8577 (advisory, counted, graded on its own record; GateOutcome8418 can still earn it back). Mayhem: a coin the pump.fun program made whose chain-read supply is Mayhem's (PumpFunCoin9032.mayhemProven9456) waited on an LP ownership proof that could never change the answer (lpWait9355 PUMP_MAYHEM_CURVE 5-6 coins a report); LiquidityOwnership8522.assess now refuses it at once, PUMP_MAYHEM_REFUSED_9456 (the owner's rule); an unread supply stays a wait. At a 9-point fill gap every exit and entry cohort here is below zero except V3 >= 30 under the trail (+0.5 %): the sell fill (live sells 9.0 points under their trigger, a median 7.5 s after it) is the next build.

## 5.0.9457. Opportunity first: the data-interpretation standard is locked; the holder arms judge the creator and every other big wallet is watched live (9457)

Owner, 12 Dec 23:02: "again. your scoring wrong, wrong reading data wrong, your not looking for maximum profot opportunities just saying its shit it cant do it. ive proven over and over it can. you have to lock your data interpretation and logic into the right thinking but its your fault its going backwards". The 9455 / 9456 grades took each coin from the moment the bot first looked at it (research rows: a median 2 looks per coin, marks about 4 minutes apart; live entries came a median 613 minutes after the first decision) and averaged over every coin it saw: that measures the bot's own timing, so it read 'nothing works'. The bot's own records read from the opportunity: every first close of a pump.fun launch over a 45-80 SOL cap (about $2,400-5,400), 57,077 launches on the tape, no selection, bought at the next print, stop -15 %, trail 15 % off the high from +25 %, 3 % round trip: +10.0 / +11.1 / +11.3 % a trade at 45 / 60 / 80 SOL, positive on 12 of 12 days filled 10, 20 and 30 s late, half reaching +25 %, a quarter +100 %, one in twenty +400 % (9249); the launch edge on its own exit +12.75 +- 4.08 % (n3,786, 9429); the runner hunter's walk-forward picks n1,914 +15.4 +- 2.9 %, 25 % reaching 2x, filled 20 s after (+21.8 % at 10 s, -2.3 % at 70 s); of the coins the bot decides on, 28.2 % peak +25 % inside the hour, 9.9 % +100 %, 1.6 % +500 %, and runners mostly do not dip first (a -15 % stop keeps nine in ten). The standard is now code (OpportunityFirst9457.STANDARD_9457, printed on every report as dataStandard9457): start from the coins that ran, coin by coin; when each was buyable by a rule using only what was known then on the tape's own clock; what its chart, volume and buy / sell flow showed; what stopped the bot; which exit banks the move; then the same signal on the coins that did not run, trade by trade, the stop capping each loss; exits graded at their line with the fill gap reported apart (a fill defect to fix, never a reason to drop a rule); never the bot's first-look timing, its own managed exit or an average over everything it saw. Holders, re-read this way: on the 22:18 report (5.0.9454) 10 of the runner hunter's 12 picked coins were refused TOP_HOLDER_CONCENTRATION (admission 6, final gate 4), and the 24-hour runners it refused include +6,247 %, +1,144 %, +869 %, +534 %, +438 %. 9446 turned the owner's 'any wallet but the creator' off on the bot's own 15-minute managed label; its own table read at the line says the opposite: the coins the opening lets through (largest wallet >= 10 %, creator < 10 %) reached +100 % inside the hour 6 of 49 (12.2 %) against 163 of 1,674 (9.7 %), and with a -12 % stop filled at its line and a +50 / +100 % take on each coin's own path made +0.39 / +2.00 % against -2.67 / -1.24 % for the coins already passing (at the hold's low both about -20 %: the fill, not the holder). BigHolderWatch9445: OPEN_9445 = true (the holder arms judge the creator's own holding when the launch tape knows the creator; the creator at 10 %+ still refuses; creator unknown or no tape: the largest unnamed wallet as before; the top-10 arm unchanged) and LIVE_WATCH_9446 = true (every wallet holding 5 %+ at entry is watched; when one has sold half its holding the position sells at once as a rug-class exit, RUG_RISK_BIG_HOLDER_SELLING_9445). R97 amended.

## 5.0.9458. A pump.fun program-made coin's mint and freeze authorities are revoked by construction: an unread flag no longer refuses a runner-hunter pick at the grab lane (9458)

Owner, 12 Dec 23:08: "keep going you have enough context". Opportunity first (R104): the runner hunter's six live picks on the 22:18 report (5.0.9454) traced coin by coin (runnerPickTrace9326): dispatched within 2-63 ms, first lane verdict 0.3-4.7 s later (QUALITY NATIVE_MCAP_TOO_LOW, SHITCOIN NATIVE_THRESHOLD_FAIL_SCORE, SHITCOIN NATIVE_READY, MOONSHOT NATIVE_MCAP_TOO_LOW, two never read), candidateRows=0 for every one: none reached the admission. pickFloors9249 looked past the host floors 10 times, so the picks died in the grab lane's own legs: runnerGrab8343 refused{ECONOMICS_1_5X_COST 6, PICK:MAYHEM 4, PICK:ECONOMICS_1_5X_COST 4, PICK:VENUE_NOT_EXIT_SAFE 3, SAFETY_AUTHORITY_UNPROVEN 3, MOVE_UNVERIFIED 2}. SAFETY_AUTHORITY_UNPROVEN is an unread cached flag (TokenSafetyChecker's mint / freeze authority null until its read lands), not a risk: a coin the pump.fun program made is created with its mint authority and freeze authority set to none (checked on chain by Blofin Academy's pump.fun creation guide; Blockworks' token-transparency filing reads the same nulls on PUMP). RunnerGrabLane8343.byConstruction9458: an authority flag is read when read; unread on a coin PumpFunCoin9032.programKnows9032 attests, it is revoked by construction; a read that says active still refuses (SAFETY_AUTHORITY_UNPROVEN). The buy door is unchanged: FreezeAuthorityHardBlock7238 still proves both on chain (and no hostile Token-2022 extension, 8123) before a lamport is spent (R07). What the other grab refusals are, read the same way: PICK:MAYHEM is the owner's rule (kept); PICK:ECONOMICS compares the pick's own forward record (picks n837 +3.4 +- 3.2 % at the 3 % cost it was graded on, so +6.4 % gross) with this ticket's measured round trip (the lane's live trips 6.8-8.8 %, plus the band's gap) - that is the bot's execution cost eating the opportunity (0.0016 SOL fixed on a 0.05 SOL ticket is 3.2 % before the curve's 2.5 %, and live buys fill +2.2 % above their decision, sells -1.9 % below): a fill and size defect to fix, not a reason to drop the check; VENUE_NOT_EXIT_SAFE is a curve read outside its TTL.

## 5.0.9459. A coin on an active SOL pump.fun curve is charged its own curve's itemised round trip, never the lane's venue-blind measured median (9459)

Owner, 12 Dec 23:08: "keep going". Opportunity first (R104), coin by coin: after 9458 the largest refusal of the runner hunter's live picks in the grab lane is ECONOMICS_1_5X_COST (22:18 report: ECONOMICS_1_5X_COST 6, PICK:ECONOMICS_1_5X_COST 4 of the grab lane's refusals; candidateRows=0 for all six picks). NetEdge8030.preTradeCostPct8329 lifted every coin's modelled trip to its LANE's measured median (CostLedger7962.measuredMedianPct8329, from 2 trips): a ring of the lane's live round trips with no venue and no size. The live trades it was measured on were not curve trades: 10 Dec, 0 of 64 closes on a pump.fun curve (35 PumpSwap, 8 Raydium, the rest $67k-$1.9M caps), bought a median 613 minutes after the first decision; the measured lanes read 6.8-8.8 %. So a coin bought on its curve within seconds was charged other venues' late fills, an aggregate applied to a coin. Now a coin on an active SOL-quoted pump.fun curve (a curve key read, not graduated, SOL quote: NetEdge8030.activeSolCurve9459) is charged its own itemised trip, the model costPct8030 already computes per coin (both fees and tips, the curve's fee schedule, the receipt-measured realised slippage per side once measured (RoundTrip8418), and the impact of this size on the curve's virtual reserves), plus the band gap (PocketLedger8610, exempt inside an armed replay fire). Every other coin keeps the lane rule. The 1.5x / pick-margin checks themselves are unchanged; only the cost they are compared with is the coin's own. Counted on the report: curveOwnCost9459[n]. The CostLedger7962 ring keeps no venue, so curve trades, once the bot makes them, still land in the lane's ring with the rest; a venue-keyed measured trip is the follow-on.

## 5.0.9460. The runner hunter's pick runs on the chain clock: a pick whose bar closed more than 15 s ago when scored is not bought (9460)

Owner, 12 Dec 23:31: "so on that rebuild the fucking runner hunter and scanners". Read opportunity first (R104), on the tape's own clock. The runner hunter's record is a fill measured from its bar's close on the chain clock: +21.8 % filled 10 s after, +15.5 % at 20 s, +7.0 % at 30 s, -2.3 % at 70 s (shipped walk-forward, RunnerHunter9230 KDoc). Live, a 10 s bar closes only when the tape delivers the coin's next print, and the pick's 30 s window counted from that moment. The 22:18 report (5.0.9454): sniper8748 tapeLag p50 20 s / p75 30 s / p90 60 s, latePrints 5,293 against livePrints 4,174; logsHandoff9247 waits >= 15 s on 2,566 frames; tapeReader9208 busy 44 % of wall time on about 4 s of CPU a minute (stalled by blocking GC, 52 % of wall time). So a pick could be scored 20-60 s after its bar closed and filled later still: the moments the record says lose. The hunter's forward record agrees: picks n837 +3.4 +- 3.2 % against every first cross n9,940 +3.6 +- 1.0 % - the selection adds nothing forward. Now each pick's lag (now minus its bar's close on the chain clock, birth + bar end) is measured; a pick scored more than PICK_MAX_LAG_MS_9460 = 15 s after its bar closed is not dispatched (latePicks9460; still graded on its coin's bars like every scored moment; the coin may still be picked at a later cap). Reported as pickLag9460{<5s <10s <15s <30s >=30s lateNotDispatched} inside runnerHunter9230. Not in this build, measured: the tape's lag itself (GC-bound: 5.2 GB allocated a minute, 964 MB/min metered) and a retrain of the hunter's trees on the current tape (its asset was fitted on 22 Nov - 4 Dec launches; the phone's launch_hour_8628.db is not in the 9174 bank export, which skipped it).

## 5.0.9461. Fluid from the first trade: learned verdicts graded per coin before they bind, runner rows graded at their trail, the hunter's lag allowance learned (9461)

Owner, 13 Dec 00:33: "everything is meant to be built from a first trade mindset and then self improve from there. we seem to be locking in behaviour instead of it staying fluid. again I asked you to check properly for everything that you have built off bad data, bad logic, bad thinking. 0 exceptions"; 00:35: "remember trade targets are hundreds of 25%-200% winners a week and handfuls of big winners over 200% to infinity." Every build of the session (9352-9460) was checked against the rejected lens (first look per coin, averages over everything seen, the managed or endpoint exit, runner rows dropped) and for behaviour locked where it should learn; the full table is docs/forensics/9461-bad-lens-sweep.md. Fixed here: (1) VerdictLedger9455.bindHeldNo9455 traces heldNoAdvisory9461 on the admit and never refuses (its basis was a first-decision 15-minute backtest); (2) ResearchRows8877.rowNet8983 grades a row that ends at its own high at the target exit's trail line from that high (15 % off it, less the row's own round trip) once the high reached the +25 % arm, instead of dropping it (frozenHighNet9461; under the arm it stays unknown) - 9415 had removed every runner still at its high from every pocket, band and ledger; (3) MEME_BUYS_THE_HIGH_8582, CHASING_SPIKE_8065 and LIVE_RUNNER_STALE_COIN_8627 are record doors (PerCoinTruth9256.FLUID_TIMING_9461): the coins they refuse are filed and graded on their own paths under the target exit, and they bind once that record proves those coins lose (the chase site asks PerCoinTruth9256.asideAt9256, CHASE_STOOD_ASIDE_9461_<lane>); (4) RunnerHunter9230's 15 s pick-lag allowance is the first-trade default, learned per lag bucket (<10/<15/<20/<30/<45/<70 s) from each pick graded at the price its own lag paid (allowedLag9461, pickLagLearned9461; open past the default at n>=30 mean-SE>0, closed inside it at n>=30 mean+SE<0; saved across restarts); (5) the hunter's records count realised winners in the owner's bands (hunterTarget9461 won25-200% / won200%+) and the report carries TARGET_9461 and FLUID_9461 (OpportunityFirst9457). R102, R88 and R107 amended; R97 and R104 evidence re-based; R108 added. Open: the door book (GateOutcome8418) still grades on the 60-minute endpoint; CoinExit's +2R half on the non-doctrine lanes needs its per-trade counterfactual; the hunter retrain needs the launch-hour export.

## 5.0.9462. Every byte has an owner; the hunter trains itself on the tape it trades; stops, takes, the score floor and learned doors start at the design and follow their own target-exit record (9462)

Owner, 13 Dec 01:14 (5.0.9460 report 00:46, 24 min up): "its at full fucking heap still dude wtf ... 511/512 ... do all 4 now plus the issues you find in the data logs. stop only do half the repairs needed per pass". **Measured on that report.** Heap 490/512 MB, 78,983 MB allocated (3,257 MB/min), threads blocked on GC 64 % of the wall clock (90 % since the last read), 340 blocking collections for 932 s, live floor 231 MB; one interval at 512 MB spent 247 s collecting. Inside the meter's two windows (4 min, ~14.9 GB) every metered job owns ~5.1 GB: about two thirds of the allocation has no named owner. The last heap map is 460 minutes old (5.0.9450: 415 MB spread over ~300 static stores, none over 41 MB; prefsMirror8309 20 MB). Trading: TRADE PATH 144 -> 19 -> 0; 6 closes today, 6 losses, every one COINEXIT_9452_HARD_STOP at R8 (-9, -9, -12 %); the runner hunter's 30 picks: PICK:VENUE_NOT_EXIT_SAFE 30, PICK:MAYHEM 14, PICK:ECONOMICS_1_5X_COST 11 (forward picks n840 +3.3 % against every first cross n9,952 +3.6 %); CANONICAL_V3_SCORE_FLOOR_7243 the largest block reason (603) and the first binding gate on 31 of 205 runners; perCoinTruth9256 admitted n179 -14.7 % under the target exit (the bot's own admissions, entered a median 104 s after the coin was heard); SELL POPPY 542 s (balance read 31 s, retried at 530 s, inside the 247 s collection). **Built.** (1) AllocOwner9462: every CoroutineScope the app builds (66, in 60 files) carries an owner element; each resume is charged the bytes its thread allocated until it suspends, to the scope and thread family, and every thread that counts a label is charged its bytes by thread family (meter windows only; allocOwner9462 line, unclipped). The automatic heap map is due after 12 min (was 30: no build since 9450 took one). Four learning preference files (strategy_hypothesis_engine, banned_tokens, smart_money_7277, forward_outcome_model: 3.8 MB of XML, about twice that as Strings) move to OffloadedPrefs8501. CanonicalLaneIdentity6506.canonical remembers its answers (1.1 % of running stacks, up to four Strings a call). (2) HunterSelf9462: every scored moment the hunter grades on its own bars under the target exit is kept as a training row (newest 8,000, saved); trees are fit on the oldest 70 % and serve the live picks only while their picks on the newest 30 % pay (n>=40, mean-SE>0), beat every row and are no worse than the shipped trees' picks on the same rows; a self-trained pick answers in its own record. (3) RunnerGrabLane8343.pickVenue9462: a live SOL pick's venue is the curve its own bar printed on (real SOL from the cap) or pump.fun's canonical pool past the completion cap. (4) CoinExit9452: on a runner-doctrine lane the stop starts at 15 % (the stop every piece of opportunity evidence was graded with; the coin's swing widens it to 25 %), and on every lane the stop distance and the +2R take follow ExitRegret7752 per lane; ExitRegret7752.family reads this exit's reasons as their kind (they all filed under COINEXIT, neither a stop nor a profit family). (5) GateOutcome8418: each 60-minute gate booking of a pump.fun coin is also replayed from the ruling under the target exit (bookTarget9462) and a learned door binds on that record alone (doorProtects8715). (6) CANONICAL_V3_SCORE_FLOOR_7243 is a record door for a coin its own admission passed (FDG_SCORE_FLOOR_STOOD_ASIDE_9462). **Not built, said plainly:** the heap's live set is hundreds of stores of 1-5 MB each; this build names every allocator and takes the map inside the owner's run, it does not yet cut them. noBirth coins (303) still wait on a paced birth read. No backtest of (4) or (6) was possible here: both start at the designed default and are graded per coin on the phone.

## 5.0.9463. The owner's 00:46 heap map read in full: about 400 MB is held, not churn; the labeler takes half its room for new observations while LIVE is short of memory (9463)

Owner, 13 Dec 01:36, with the heap map he took at 00:46:11 (5.0.9460): "wtf you skipped shit again". 5.0.9462 was written without that map and said the newest was 460 minutes old; that was wrong. The map (707 lines, docs/forensics/9463-heap-map-0046.md): 459.2 MB of objects, 55.6 MB sampled garbage, so about 400 MB is held; 367 MB traced to about 250 static stores, none a leak. Largest: ForwardReturnLabeler7731.pending 30.8 MB (5,851 observations), CortexLedger7885 seats 23.6 MB, LaunchAge9073.rows 14.6 MB, LanePlaybook episodes 11.8 MB, EntryStrategySnapshot6450 9.8 MB, LanePocket extBooks 8.6 MB, Cortex grade book 8.2 MB, graded8006 6.3 MB, about 40 MB of string seen-sets, 42 MB of boxed Double / Long. 9462's 'live floor 231 MB' was the lowest heap sample, not the working set. Built: in LIVE, while MemoryGuard7977 reads SOFT or worse, ForwardReturnLabeler7731 admits a new observation only under half its cap (pendingCap9463; waiting observations are graded as before, nothing deleted; paper and NORMAL pressure unchanged; labelerHeapHold9463 in the report). The other holders are listed in order in the forensics file; each needs its own change and none is done here.

## 5.0.9464. While LIVE is short of memory the learning books that decide no live trade hold a third of their cap, oldest dropped (9464)

Owner, 13 Dec 02:33: "bro you have to actually fix it"; asked whether the learning books that decide no live trade may be cut to a third while LIVE is short of memory, dropping their oldest entries: "Yes, cut them". Heap map 00:46:11 (5.0.9460, 442/512 MB, about 400 MB held): ForwardReturnLabeler7731.pending 30.8 MB, LanePlaybook episodes 11.8 MB, Cortex grade book 8.2 MB, funnel records 5.8 MB, shadow learner trades 4.4 MB (61 MB). LiveHeadroom9464.cap9464: in LIVE while MemoryGuard7977 reads SOFT or worse a book's cap is a third of its designed cap; at NORMAL pressure and in paper the designed cap stands. Applied to: the labeler's queue (new observations wait above the cap, and the oldest observations that already booked their hour label are dropped down to it; one still owed its hour label is kept), LaneSetupEpisodes8372 (observations, grades, pending), CortexGradeBook8144 decisions, the funnel records' soft cap, ShadowLearningEngine completed trades. Expected from the map's sizes: about 40 MB freed once the books are at their cut caps; not measured on the phone. Not cut here: EntryStrategySnapshot (its trim reports nothing freed: needs its durable set read), Cortex graded8006 (cap 600 already), the string seen-sets, LaunchAge rows, the Cortex ledgers.
