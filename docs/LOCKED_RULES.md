# AATE locked rules and engineering standards

Owner, 4 Dec 2026 18:33: "lock in things as rules and standards as you go ... theres been too many attempts at
improvements that have ended up as regressions." Owner, 18:31: "AATE has been able to do what we want perfectly fine on
its own, as designed."

Two parts: the **standards** every change follows, and the **locked rules** — behaviours the owner asked for or the
measured data proved. Each locked rule is pinned to the exact source that carries it in `lifecycle_apk/ci/locked_rules.json`;
the CI step "Locked rules guard" (`ci/locked_rules_check.py`) fails the build if a pinned line is gone, a pinned number
falls under its floor, a rule is deleted, or a rule changes without a history entry citing its backtest and the owner's
approval.

## Engineering standards (every change)

- **S1 — The design comes first.** AATE was built to find, buy and hold runners by itself. A change removes what stops
  the design or feeds it truer data; it does not stack a new layer over it.
- **S2 — Measured before built.** Every behaviour change is backtested on the bot's own data (launch tape, true paths)
  before it is written; the numbers, the sample size, the error and the day-by-day split go in its DATA_MAP section.
  No number from memory, no guess.
- **S3 — Additive only.** Nothing is killed or retired; it is made to work. A replaced line is marked
  `// superseded by V5.0.NNNN — ...` and its old test pin is superseded, never deleted.
- **S4 — No new chokes.** No change adds a veto, a refusal or a gate that turns away trades unless it is money safety
  (rugs, freeze / mint authority, unsellable coins, exit depth) read on chain.
- **S5 — Measurement never decides.** A recorder or grader (VenueTruth9250, EdgeTruth9248 and the like) admits and
  refuses nothing; a model refuses only once it is graded on true paths and separates.
- **S6 — Fast decisions.** Nothing new sits on a buy or sell's path to the chain; slow reads run off the decision
  thread or ahead of it.
- **S7 — pump.fun and the whole network.** No change sidelines pump.fun, and no study or rule is pump-only when the
  owner's ask is the whole Solana network.
- **S8 — Lock as you go.** A build that delivers an owner-asked behaviour adds its rule to `locked_rules.json` in the same
  commit.
- **S9 — A failed build is fixed before anything else ships on top of it.**
- **S10 — Fair backtests only.** An exit or entry test fills a bar that falls through a line at that line (never a worse
  line checked first), adds a 10 s reaction delay, runs on both first-bar and level picks, and splits by day. A result that
  only holds under one fill assumption does not ship.

## Locked rules

| Id | Rule | Owner | Evidence |
|---|---|---|---|
| R01 | The runner hunter scores pump.fun launches from the first bar (min cap ~$2k) through 1,100 SOL. | 4 Dec "start at the min market cap" | first bar n24,673 +11.8 % ±0.8, 13/13 days |
| R02 | The runner grab lane holds at least 12 open positions. | 4 Dec "open it up" | 213 picks/day at +15.3 % |
| R03 | No model refuses on labels it was not graded on; the edge model stands aside until it separates on true paths. | 4 Dec "bad data reads" | admitted +0.29 vs refused +0.81 |
| R04 | A live hunter pick is not stopped by a lane's cap / age / liquidity floor. | 4 Dec | section 354 |
| R05 | An armed fire is not refused as a chase. | 4 Dec "still blocks everything" | section 350 |
| R06 | The free node carries the pump.fun tape while it delivers (9725); else it rides Helius logs while the shared socket is up. | 29 Nov "process rapidly" | 53-73 % vs 22-36 % prints < 2 s |
| R07 | Safety doors decide on their own reads, never a record. | 2 Dec "rugged three times" | section 299 |
| R08 | Live never buys a thin off-pump.fun pool. | 3 Dec "stop the meteora bullshit" | section 328 |
| R10 | **Superseded live by R100 (9452).** Was: the runner exit stays stop 15 % / arm +25 % / give 15 % until an exit beats it on the fair harness; the constants remain the shadow book's R10 arm. | 4 Dec "not about loosening"; 12 Dec "just replace it" | structure exit -1.80 ±0.44 with delay |
| R11 | A refusal resting on a pooled record is graded per coin on the coins' own prints; with 50+ graded coins a side it refuses while its refused coins do worse than the admitted coins and stands aside while they do as well or better; under 50 it keeps its authority (9267; 9265 bound until proven wrong; 9256 stood aside until graded). | 4 Dec "per coin grading"; 5 Dec "yes do everything that will fix it", "its over blocking again tho" | 9265 phone grades 12:03: admitted -4.2 %; refused PER_TOKEN_RANK_LOW -3.5, LIVE_SETUP -2.8, LIVE_STAGE -1.5, CELL_PROVEN -2.8 (better) vs SETUP_RECORD -5.7, FALLING_HOUR -7.7 (worse) | **9286** See the permanent-coin-decision revision below.
| R12 | A lane's first look at a pump.fun coin replays the coin's whole witnessed history on the phone into the lanes' tape. | 4 Dec "grading tokens in real time on board" | features missing on 79 % of evaluations (9244) |
| R13 | In SNIPER / MOONSHOT / CORE a forming run passes the chase rule in paper; live once the forming runs measured in that lane paid. Measured: paper passes, and on a live phone the forming coins the chase rule refused (not bought, 9526). | 4 Dec "paper first"; 14 Dec "any locked rules that no longer make sense modify" | 8113 +1,238 % on the pass; 22:01 capture: trial entries 0 of 20,000 on a live-only phone |
| R14 | A live trade's account reads are hedged across three RPCs inside 2.5 s before any full ladder. | 29-30 Nov "5 seconds" | local builds 2.3-11.8 s to build |
| R15 | An open pump.fun curve trading now (3+ prints in a minute) passes the curve-amount checks. Otherwise the curve's real SOL must cover 4x the live stake (never under 4x the fixed-cost wall; 0.5 SOL before any live stake), not a fixed 0.5 SOL (modified 5.0.9515). | 4 Dec "both"; 14 Dec "yes" (scale with the stake), "any locked rules that no longer make sense modify" | +3.71 % ±0.80, 12/13 days, n18,627; 14 Dec: pew pew, TRUE, Funny, RICK, $NVX, LOWBATT ran while refused on a live curve |
| R16 | A held position is rotated out only for a successor whose measured lower bound beats the victim's forfeit (4.99) plus cost (3). | Nov rotation; 4 Dec report | victims sold -4.51 % vs held +0.48 % |
| R09 | A proven local pump.fun build sends without a pre-send simulation, and the proof survives restarts. | 4 Dec "not simulated unless needed" | 4-18 s sell delays |
| R17 | A bot meant to run that has made no lane decision for 10 minutes (up 20 min+) restarts itself like a crash, at most once per 30 minutes. | 5 Dec "do everything that will fix it" | 5 Dec 03:00-05:43 frozen; Ym25nycT held through it, -97 % |
| R18 | Every adaptable lane refusal (per lane, n50) and the holder limit (per band, n100) follow their own per-coin record and stand aside only while their refused coins made money and did at least as well as admitted. Since 9274 a lane refusal is graded on its own lane's design (TP / SL / trail / hold) on the coin's prints or on-chain follow, against that lane's admitted coins, by one SE. Safety, data, lifecycle and lane scope stay fixed. | 5 Dec "smarter about the blockers", "never see coins to grade", "solana is an entire ecosystem" | on lane designs every lane's passed coins lose (EXPRESS -12.2, SHITCOIN -9.8, MOONSHOT -5.7, CORE -11.8, SNIPER -13.6) and no refusal made money; the pump-unit openings of 9271 / 9272 were an artefact | **9286** See the permanent-coin-decision revision below.
| R19 | Established-coin sources run on their own clock off the meme batch, and coins off pump.fun's tape are graded on their on-chain follow, so the established lanes see and grade their own coins. | 5 Dec "fed the coins they were designed to trade" | BLUECHIP 205 in-band coins / 5 passed in 83 h; watchlist timed out 31 / 73 |
| R20 | A pump.fun launch in its first hour is bought only when its creator has not launched before on this phone and snipers hold under 10 % (30 s+, folded); a position bought on a pass holds everything but stops and safety above -10 % until a +50 % peak (the hour), then while above 60 % of the peak multiple. Since 9277 learned refusals do not stop a passing launch; safety, proofs, data, wallet, liquidity floors, loss locks and sizing bind. | 5 Dec "assess why and develope the correct behaviour so it does make money" | first launch & snipers < 10 %: n3,786 +12.75 +- 4.08, 13/13 days; repeat creator -9.35 +- 1.50; today's exits on the same coins -10.0 |
| R21 | A completed modeled outcome requires witnessed completion on its named path basis. Unknown prices, incomplete paths, failed loads and later observations cannot become completed losses, current-price proof or earlier-horizon profits. Original evidence and unknown cohort members remain; recorded source, callback and fill clocks keep their own meanings. | 6 Dec "do all of it as found. deep research fixes" | 214/5,022 entry-only paths labeled -3%; neutral-return sign flip, later-price leakage and malformed-restore counterexamples; DATA_MAP 5.0.9309 |
| R22 | Protective work retains its exact position, runtime generation and mode until its worker finishes. Retries share a preflight; re-entry and restart invalidate old work while same-position partials remain eligible. Fresh post-trigger contradiction remains binding; phase clocks distinguish scheduling, proof and request. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R23 | An armed event uses only its original remaining evidence window. Generic scheduling limits cannot discard it early; callbacks and retries cannot renew it. Ordinary work, cycle ownership and concurrency reserves retain their existing bounds. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R24 | Rejected bounded metadata, LP, prewarm, echo and migration work releases only its own pending claim. A worker that starts owns cleanup until completion. Queue bounds, read cadence and primary signed transaction identity remain. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R25 | A wallet observation is an intake signal, not a fill. Its immutable evidence travels with the sealed entry; delayed live proof binds the reserved canonical position. Apply terminal whole-position net once to the same wallet and mode. Partials, unknown attribution and unreadable storage cannot fabricate completed history. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R26 | A completed curve cannot supply a current native or forward-return mark from its retained old observation. Source, venue and source clock travel together. Typed curve reads are never relabelled as new generic pair prices. Actual migration proof, asset identity and independent DEX observations retain their authority. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R27 | A BUY trace uses its own ticket approved reference with source observation time and known provenance. Raw call observations stay separate. Unknown historical references stay unknown; genuine tiny prices and large moves are not clamped. Execution approved-price precedence remains identical. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R28 | Stage reads retain the exact required tail, count all eligible real observations and see new history immediately. Buyer concentration preserves top-three ordering and summation without sorting every wallet. Allocation changes cannot add stale caches, thresholds or different decision inputs. | 7 Dec repair instruction | DATA_MAP 5.0.9311; executable regressions and forensic notes |
| R29 | Accepted pending checkpoints share a bounded row codec and complete validation before state publication. Unreadable evidence keeps its original bytes and can retry without mint/decision transfer. Both checkpoint writers retire terminal ownership only after durable checkpoint and external ACK deletion; cache changes after failed commits are not proof of durability. Generic graph bounds remain intact. | 7 Dec immediate related-repair instruction | DATA_MAP 5.0.9313; writer/read and failed-commit counterexamples |
| R30 | Queued exit-learning evidence stays with its original mint/position/entry/mode/generation; stale work cannot consume replacement cadence, off-tick readers and valid partials remain, and pending history survives without fabricated live authority. | 7 Dec immediate related-repair instruction | DATA_MAP 5.0.9314; actual owner queue and publication regressions |
| R31 | A promoted launch on an active SOL pump.fun curve with no fresher price is priced from the curve's last reserves or last print, and carries the hour volume its own tape witnessed; never a graduated, paired or Mayhem coin. | 10 Dec "its at discovery" | 473 NO_PRICE + 406 refused-priced of ~1,000 promotions (DATA_MAP 5.0.9352) |
| R32 | A pump.fun-shaped mint whose program proof is unanswered is not hard-blocked or banned as "LP unlocked"; the buy door's LP proof still refuses it until proven. | 10 Dec "handled totally wrong" | source read; pump-public-docs (no LP on the curve) |
| R33 | A pump.fun coin on its curve in its first two minutes, with a wallet reading, is judged by the launch holder rule (one unnamed wallet at 10 %+). | 10 Dec "do all 5" | the 9219 measurement, not re-run |
| R34 | While the edge forecast stands aside, the exit split routes no position to the sliding lock; runner-lane positions ride R10. | 10 Dec "win sizes are way too small" | 64 live closes; edgeTruth9248; laneExits8888 SAME |
| R35 | A research batch job that holds the turn parks while memory pressure is SOFT, HARD or CRITICAL (bounded per turn); a job the decision reads keeps its slices; no job is skipped. | 10 Dec "memory pressure is killing the app" | GC blocking 298 s of 626 s; launchReplay beside 29.9 GB; pass p90 20.9 s |
| R36 | The sizer's cost test reads the move the trade is held for: the larger of the plan's first target and its full target. | 10 Dec "it has to actually target higher" | 7 approved buys sized to zero COST_CONSUMES_MOVE_7807 in 6 min |
| R37 | In a LIVE session the shadow trader opens no ticket while live-first pressure (blocking GC included) is HARD or CRITICAL; paper books and open tickets are untouched. | 10 Dec "the shadow traders performance is dragging the live trader down" | GC blocking 873 s of 1,226 s; shadow opened 2,102 |
| R38 | The launch replay's half-hour gap is counted from the end of a run, not its start. | 10 Dec "do something different about the garbage collection" | one run 1,127 s beside 67 GB |
| R39 | A pump.fun coin on its curve is read as a launch at any age (one unnamed wallet 10 % refuses; no top-10 arm; no USD liquidity floor); the chain holder read answers before rugcheck. | 10 Dec "let change the top holder rule" | 143 runners, 3 held; 8 of 10 largest safety refusals TOP_HOLDER |
| R40 | The cost tests count the band dump gap once and read the held move at all three sites; runner-hunter picks carry no band gap. | 10 Dec "do all 6" | 7 approved live buys sized to zero; gap 18-21 points doubled |
| R41 | The replay grades the live sub-2x line and the 8096 hold against the runner ladder on the broadest graded rule (measurement; live exits unchanged). | 10 Dec "do all 6" | pairedLadders n77 thin; live exits all under +13.1 % |
| R42 | The per-coin pass's allocation cuts are decision-identical (fingerprint = old list hash; same election predicates and order). | 10 Dec "do all 6" | NATIVE_CORE 5,711 KB/pass on 5.0.9352 |
| R43 | A parked research job hands the batch turn on when another job waits; the replay loop builds less with the same results. | 10 Dec "do all 6" | replay 1,127 s / 67 s CPU on 5.0.9352 |
| R44 | A market at a coin's canonical PumpSwap pool proves it pump.fun-made and graduated; its LP is answered by the 9032 rule (Mayhem excluded). | 10 Dec "barely buying anything"; 26 Nov "fix the lp rule on pumpfun coins" | pocket n448 +36.9 %; 566 LP refusals, 463 suffixless |
| R45 | A graduated pump.fun coin Jupiter cannot quote takes its locally built PumpSwap pool route in the same attempt. | 10 Dec "barely buying anything" | 2 approved live tickets ended NO_QUOTE:JUPITER |
| R46 | The canonical-pool proof records graduation only through the one graduation store. | S9: a failed build is fixed first | Aate8553 / Aate8418 failed on 9363-9364 |
| R47 | Heavy jobs charged their own thread's bytes; label tick split PRE/LOOP/ASK/SAVE; monitor waits banded; a fresh sheet is read without the mint monitor | Owner 10 Dec 16:21 | 16:15 report: job rows overlap (~100 GB of ~98 GB); 72 % unowned; sheet p90 23.7 s |
| R48 | Every startup research-file scan and each heavy sheet callee is metered by name | Owner 10 Dec 16:21 / 16:42 | 16:15 report: 72 % unowned allocation; hot frames in two of the loads |
| R49 | Data use metered against the phone's own count, by host and stream; the whale stream downloads no failed transactions | Owner 10 Dec 18:05 | 16:15 report: ~7 GB Helius ws payload in 6.25 h; nothing else metered |
| R50 | Max 10 GB a day (owner 12 Dec 21:11; was 4 GB) (phone's count less the program tape, 9429), spent by priority: execution; program tape always on (owner 11 Dec 15:04); per-mint tape under 3/4 pace; enrichment waits over pace; no wallet firehose; past budget streams stay shut and background research waits, trading reads and execution go on (9597, owner 17 Dec) | Owner 10 Dec 18:22 | 16:15 report: three streams ~7 GB in 6.25 h; 120 GB in 2 days |
| R51 | Research-file scans take the batch turn; quiet minutes the bot heard keep the chart (flat), unheard ones never filled | Owner 10 Dec 19:32 | 9370 report: heap 99 %, GC 83 %, scans 6.4 GB own; m1 empty 257/380 |
| R52 | Pockets prove with runners counted, read top-10 holders and venue, re-mine every 20 min | Owner 10 Dec 19:48 | 10 Dec dataset: out-of-sample cells in ten lanes; old proof dropped the best three coins |
| R53 | Runner-hunter watched coins get the cheap curve stream first; 120 watched curves | Owner 10 Dec 19:48/19:56 | curve account ~0.45 KB/trade vs 1.4 KB logs vs 27 KB parsed tx |
| R54 | Every hunter-tracked coin is shadow-traded from its first bar; all entry/exit arms and copy moments graded at live costs | Owner 10 Dec 19:56 | 10 Dec report: hunter kept sums only; live fills +2.2 % / -1.9 % |
| R55 | Shadow-proven entry arms and copy cells fire live picks (own record, 2/min); peak trail never sells below entry | Owner 10 Dec 20:13 | 10 Dec report; peak0_now-9 trail exits |
| R56 | Shadow book scores ladder + widening trail + moonbag exits beside the trails | Owner 10 Dec 21:44/21:52 | Runner research: tails move over days |
| R57 | LP-only stamps/bans/blocks lifted for proven pump.fun coins (not Mayhem); own pool proves a graduate | Owner 10 Dec LP rebuild | Code map of pump.fun drops |
| R58 | Shadow book scores wider-stop ladder / 2x take-profit arms | Owner 10 Dec 21:44/21:52 | Tape: -15 % stop loses 47 % of runners before +25 % |
| R59 | Pump.fun proofs evicted oldest-first; refused reads counted and re-asked | Owner 10 Dec rebuild | Code review |
| R60 | Shadow book graded at 15 min in-session, saved every 5 coins | Owner 10 Dec 22:06 | graded=0 after hours: hour book outlived every session |
| R61 | Runner hunter coins saved every 2 min and restored after a restart | Owner 10 Dec 22:10 | graded=0 for hours |
| R62 | Research seed and file read once for every pocket, each line parsed once | Owner 10 Dec 22:10 | Four loads of GBs each per restart |
| R63 | Advisory sheet build skipped while the worker cycles the coin or its monitor is busy | Owner 10 Dec 22:10 | Monitor waits up to 161 s |
| R64 | Capped holder list proves a ceiling; under 35 % it is the reading | Owner 10 Dec 22:10 | Holder data unknown on 22 buy-door coins |
| R65 | The per-mint tape leaves the rest of the day its share of the 4 GB (program tape always on, 9429) | Owner 10 Dec 23:29 | Budget spent before midnight; bot refused every read |
| R66 | Streams stop at 7.5 GB; trading reads go on to 10 GB; then execution only (owner 12 Dec 21:11: 10 GB cap; was 3 / 6 GB) | Owner 10 Dec 23:44 | Bot dead at 4 GB |
| R67 | Raw socket bytes by host, set against the phone's count | Owner 10 Dec 23:49 | Phone counts ~2x the app's meters |
| R68 | Owner's Stop + Start resets the day's data count and meters | Owner 11 Dec 00:05 | Owner request |
| R69 | Per-mint tape paced to the day (capped at 3 GB), no reserve (program tape always on, 9429); wire meter own line | Owner 11 Dec 01:12 | Tapes off all day under 9389 |
| R70 | Every runner of the day on its own report line with its full trace | Owner 11 Dec 01:29 | Runners were reported as counts |
| R71 | Final gate's $500 floors stand aside for a live exit-safe curve | Owner 11 Dec 02:07 | 39 curve coins under $500 liq ran +100%+ |
| R72 | Every live sell row shows its hold's peak, low and peak-to-exit | Owner 11 Dec 02:11 | 13 of 17 sells had no peak |
| R73 | Profit lock reads the same price its peak was read on | Owner 11 Dec 02:11 | OPSEC: lock +7, sell mark -4.9 |
| R74 | Suffix-less coins are asked whether pump.fun made them before any pump.fun rule judges them | Owner 11 Dec 02:19 | 33,109 suffix-less known, 1 chain-proven |
| R75 | Paired pump.fun coins are bought and sold back to SOL in one transaction | Owner 11 Dec 02:19 | 317 asset-paired coins, live bought none |
| R76 | Holder read serves the newest coin first and reports its waits | Owner 11 Dec 02:19 | 324 holder-proof deferrals |
| R77 | Crypto trader scans the majors the retired perps engine held; BONK/WIF/FARTCOIN are its majors | Owner 24 Nov / 11 Dec | 5 named majors had zero decisions |
| R78 | Every unanswered holder read is counted by its failing step | Owner 11 Dec | 20/39 unanswered, cause unknown |
| R79 | The per-mint tape earns its data allowance from when the day's count began (program tape always on, 9429) | Owner 11 Dec 04:02 | 650 MB in 9 min after restart |
| R80 | Every intake park is counted by kind and origin | Owner 11 Dec 04:02 | 632 parks in 8.6 min |
| R81 | A coin heard trading carries its launch record's trades into intake | Owner 11 Dec 04:14 | 6 parked coins later +59..+274 % |
| R82 | Cortex writes its whole graph at most every 5 min; labeler checkpoint every 3 min | Owner 11 Dec 04:14 | GC blocked 75 % |
| R83 | LP waits get an answer: curve origin proven, unlocked pools refused at once | Owner 11 Dec 04:14 | NETs +314 % refused on its own curve |
| R84 | A landed proof re-runs a coin whose buy deferred on it | Owner 11 Dec 04:14 | proof waits were the most common pre-ticket hold |
| R85 | An unanswered holder read is answered from the whole holder list | Owner 11 Dec 04:14 | 20 of 39 door asks unanswered with RPCs succeeding |
| R86 | A landed supply / curve reading / birth re-runs a deferred coin | Owner 11 Dec 04:14 | 48 runners deferred on missing inputs |
| R87 | A SIGNALS row only when a lane's signal changed | Owner 11 Dec 05:09 | ~490 rows/min, mostly unchanged |
| R88 | A row that ends at its own high is graded at the target exit's trail line once its high reached +25 % (amended 9461; was: not evidence) | Owner 11 Dec 05:09; 13 Dec 00:33 | dropping them removed the runners from every average (9461 sweep) |
| R89 | The budget's wait is ours, never the provider's failure; the door's holder read is a trading read | Owner 10 Dec / 11 Dec 14:43 | helius locked out on its own DATA_BUDGET_9369 answers; holder reads 21 of 1,179 |
| R90 | No database write under the open-position tick lock | Owner 29 Nov | tick loop blocked 31 s on BADGER's excursion save |
| R91 | A failed cull sell is asked again in 15 s; the cull clock survives a failed sell | Owner 29 Nov | 51zsXE3N retried 502 s after its failure |
| R92 | Every live sell row carries its hold's path | Owner 11 Dec 05:09 | give-back levels could not be replayed on peak/low alone |
| R93 | The pump stream stays on; its bytes are left out of the 4 GB budget | Owner 11 Dec 15:04 | tape off all session; 536 launches unseen |
| R94 | Every queued sell retries itself in 5 s, never waiting for the main loop | Owner 11 Dec 15:04 | sells silent 220-250 s between attempts |
| R95 | Score-ledger grades keep features in arrays | Owner 11 Dec 15:04 | 21.1 MB of a full heap |
| R96 | Insider holdings snapshot in arrays, pooled mints | Owner 11 Dec 15:04 | 11.0 MB of a full heap |
| R97 | **Amended 9457:** open again (creator judged, any other 5 %+ wallet watched live, its half-bag sale exits). Was: Holder arms read the largest unnamed wallet (9445 opening off after its backtest); big wallets watched in shadow, graded per coin | Owner 12 Dec 01:21 | 9 of 10 largest refused runners on the holder rule |
| R98 | Graduated coins under decision or held keep their trade stream outside the data budget | Owner 12 Dec 02:50 | migrated decisions: buyer flow 11.9 %, largest wallet 10.7 % |
| R99 | One read of the research file loads every research pocket; no scan request is lost | Owner 12 Dec 14:58 | researchScan9385 3,870 MB for one pocket; three pockets unloaded 26 min |
| R100 | **Amended 9456:** on a runner-doctrine lane (SHITCOIN, MOONSHOT, EXPRESS, PROJECT_SNIPER, MANIPULATED, DIP_HUNTER) the per-coin exit is the loss side only (stop -R) and the 9060 doctrine ladder and trails sell the green side; it owns a position only while its own mark loop runs. Other lanes as before: one per-coin exit owns every live meme position: R from the coin's own swings (8-15 %), stop -R, break-even after +R, half at +2R, the rest trails; other ordinary exits held, money safety passes | Owner 12 Dec "just replace it" | 37 live positions closed by ~25 layers, none by R10; 31 paths: vs R10 -0.37 ±0.74 (not separated) |
| R101 | Trading first: learning work waits in LIVE while memory is short (paths at most 30 s) | Owner 12 Dec 20:28+ | GC blocked 78-84 %; pump.fun prints undecided |
| R102 | Decide once: one verdict per coin, lane and metric is recorded; a later check's no is traced on the admit as advisory, never a refusal (amended 9461) | Owner 12 Dec 22:24; 13 Dec 00:33 | The 9455 basis was a first-decision 15-minute backtest (rejected lens) |
| R103 | Doctrine sells the green side on runner lanes; per-coin exit is the loss side; a running exit owns; unread stage advisory; Mayhem refused by fact | Owner 12 Dec 22:48 | Replay n8,821: doctrine -1.9 % vs CoinExit -3.6 %; runners +125 % vs +95 % |
| R104 | Opportunity first: read the coins that ran, coin by coin, on the tape's clock; never first-look timing, managed exit or averages | Owner 12 Dec 23:02 | Tape cap-cross +10-11 %/trade 12/12 days; hunter picks +15.4 %; launch edge +12.75 % |
| R105 | Pump.fun authorities revoked by construction at the grab lane (the door still proves them on chain) | Owner 12 Dec 23:08 | 6 picks, 0 reached admission; SAFETY_AUTHORITY_UNPROVEN 3 |
| R106 | A curve coin is costed on its own curve's trip, not the lane's median | Owner 12 Dec 23:08 | Lane medians measured on 0 curve trades; picks refused on economics |
| R107 | A hunter pick is bought within 15 s of its own bar's close on the chain clock; other coins' picks never move that limit (amended 9724: the pooled lag record is reported only) | Owner 12 Dec 23:31; 24 Dec "fix the hunter now" | 109 picks on their own candles: 6 of 33 on time and 3 of 76 late reached +300 %; the pooled record had set the limit to 0 s |
| R108 | Fluid from the first trade: every learned or tuned behaviour starts at its designed default and moves with its own graded record; locks hold standards, owner rules and facts only; grades are counts of realised 25-200 % and 200 %+ winners. | Owner 13 Dec 00:33 / 00:35 | 9461 sweep of 9352-9460 |
| R109 | Every scope has an allocation owner; the hunter self-trains and serves only on a paying walk-forward; doctrine stops start at 15 % and stops / takes follow exit regret; learned doors and the V3 score floor bind only on their target-exit record. | Owner 13 Dec 01:14 | 00:46 report (5.0.9460) |
| R110 | In LIVE under memory pressure the labeler admits new observations under half its cap; nothing waiting is dropped. | Owner 13 Dec 01:36 | Heap map 00:46:11 |
| R111 | In LIVE under memory pressure the learning books that decide no live trade hold a third of their cap, oldest dropped. | Owner 13 Dec 02:33 | Heap map 00:46:11 |


| R112 | Cached native evidence includes the original current hunter event identity as well as market inputs and TTL. | Owner 13 Dec, additive trading audit | Actual cache before/after controls |
| R113 | The resolved current setup authority is shared by upstream filtering, native/clock witnesses, pivot and final refusal. | Owner 13 Dec, token facts first | Actual CandidateAdmission controls |
| R114 | Hunter restarts retain exact features, clocks, producing model and dispatch identity; absent legacy proof remains unknown. | Owner 13 Dec, retained-bank audit | 12,607 paths / 67,090 bars owner parity |
| R115 | Challenger validation holds out full mints and forward days, embargoes unavailable labels and keeps unknown first selections. | Owner 13 Dec, correct interpretation | Actual old/new/default fit comparisons |
| R116 | Only definitive unsigned ordinary failure wakes the existing retry for that exact lot, mode and runtime generation. | Owner 13 Dec, additive completion | Actual lease/retry controls |
| R117 | Derived return comparisons require the same witnessed return type and unit cost basis; historical raw facts remain. | Owner 13 Dec, correct trade interpretation | Recovered BTC and changed-cost controls |
| R118 | Confirmation clock, submitted reason and quote are attributed to the confirming signature; total delay remains. | Owner 13 Dec, execution audit | Multi-send and nonfinite-quote cases |
| R119 | Receipt coverage uses exact signed slices; original CSV order and canonical whole-position economics remain. | Owner 13 Dec, additive history | Partial/recovered/missing-original cases |
| R120 | Newly measured target bands disclose their observed denominator; legacy lifetime counts cannot supply it. | Owner 13 Dec, weekly runner targets | Legacy checkpoint/restart controls |
| R121 | Older market-mark movement is diagnostic and cannot become another token's paid fee; own executable economics still bind. | Owner 13 Dec, token facts first | Two actual live readers / same receipts with different older marks |

To change a rule: run the backtest, write its DATA_MAP section, get the owner's approval, then add a history entry
(version, change, datamap, approval) to the rule in `locked_rules.json` in the same commit as the code.

**9286 revision to R11 and R18.** The native stack grades the full mint at its quoted entry and named setup. Record-only
refusals can yield to fresh, qualified native evidence. The history of other coins cannot waive the token's holder limit
or native refusal. Each decision, lane-specific counterfactual and verified position outcome retains its own identity.

**9302 clarification to R11.** A model that has stood aside cannot remain a raw-positive prerequisite for the same current
native witness. A first entry does not need a previous profitable trade on that exact mint to carry an already-admitted
native verdict through a classified pooled stage/setup check. The existing positive-forecast route remains; the new
native-only route cannot waive actual-money discipline, safety, data or execution economics. See DATA_MAP 5.0.9302 for the
dated per-coin evidence, unavailable fields and validation limits. The owner's 6 December repair instruction authorizes
this correction; no new holder, LP, exit or size threshold is introduced.


**9310 owner correction to R11 and R18.** “Grading per mint” means preserving identifiable observations and judging the
current token on its own facts; it does not require that a new token already have a profitable live trade. A qualified
native named setup can proceed on its current evidence. Learned soft refusals need durable completed paths from distinct
mints in the same mode, lane and canonical setup, with a matching admitted comparison and no matured missing outcomes.
Anonymous legacy means are observational only. Adaptable native floors need positive complete lane-design paths and the
current fired setup; holder/security, current data, native role, live-money discipline and execution economics keep their
independent authority. See DATA_MAP **5.0.9310. Corrected cross-token learning and bounded decision work** and the executable
R11/R18 checks for the current contract. Historical paragraphs above describe superseded implementations.

**9311 continuation.** R22–R28 pin the repaired source contracts and their counterexamples. They do not certify live latency, future profit, the original GV4 writer or a GC cause for a named miss. All historical rules and evidence remain. The current owner instruction authorizes these repairs; the same release retains full regression, signing, upgrade and runtime gates.

**9313 continuation.** R29 adds pending-checkpoint and acknowledgement durability after actual writer/reader and commit(false) counterexamples. It does not expand the generic Cortex graph decoder, invent storage success, truncate oversized evidence or make the labeler's unavailable research input into a trading veto. All prior rules and their original history remain unchanged.

**9314 continuation.** R30 records the reproduced exit-learning ownership repair. Complete keys and final ownership checks preserve original position evidence across queue delays; they do not turn asynchronous market readers into a sealed historical feature snapshot. All 29 earlier rule objects, historical evidence and full release gates remain.

**9352 addition.** R31-R34 pin the owner's 10 December repair of how pump.fun curve coins are read at discovery, and the exit split's obedience to R03. They are source and JVM-test contracts written without a local build or a tape backtest: they do not certify phone latency, a fill, or that realised wins reach the owner's target. R10's exit numbers are unchanged; changing them still needs the fair harness. All 30 earlier rule objects and their history remain.

**9353 addition.** R35 pins the owner's 10 December instruction that work the trade does not need yields to the trade. It is a source and JVM-test contract written without a local build or a device run: it does not certify that blocking GC, the pipeline pass time or entry timing improve. No gate, size or exit threshold changes. All 34 earlier rule objects and their history remain.

**9354 addition.** R36 pins the owner's 10 December 03:32 instruction. It is a source and JVM-test contract without a local build, device run or backtest; it does not certify that the buys it admits are profitable. Owner-approved without a backtest ("let the buys start happening").

**9358 addition.** R39: pins the owner's 10 December 10:27 approval to change the top-holder rule. It supersedes R33's two-minute window and the armed-only micro-cap read. Source and JVM-test contract only; no backtest, no device run.

**9359 addition.** R40: pins the owner's 10 December approval of the sizing fixes. Source and JVM-test contract only; no backtest, no device run.

**9360 addition.** R41: the fair-harness measurement R10 names. It changes no live exit.

**9361 addition.** R42: pins that the decision-path allocation work changes no decision. Source and JVM-test contract only; no device run.

**9362 addition.** R43: pins the replay allocation cuts and the turn hand-on. Source and JVM-test contract only.

**9363 addition.** R44: extends the owner's 26 November pump.fun LP rule to graduated coins whose address lacks the vanity suffix, by the one proof only pump.fun can create. Source and JVM-test contract only.

**9364 addition.** R45: makes the no-quote fallback match the route choice 9118 already made. Source and JVM-test contract only.

**9365 addition.** R46: repairs two test failures 9363 introduced.

**9366 addition.** R47: measurement for the unowned 72 % of allocation and the 18 s pass p90; the only behaviour change is that a cache hit no longer queues behind another build of the same coin (same sheet the locked path returns when no build runs).

**9367 addition.** R48: measurement only; it names the owners 9366 could not reach (the four startup scans) and splits the sheet build.

**9368 addition.** R49: the meter names every owner of the 120 GB; the whale filter cuts downloads every reader already threw away.

**9369 addition.** R50: supersedes 8475's program-stream reliance on Helius (owner order, 10 Dec 18:22); the tape is PumpPortal's per-coin trades or the per-mint fallback. Changing the budget needs the owner.

**9370 change.** R50: owner 10 Dec 18:30 raised the budget to 4 GB and asked that the meme trader keep working: the program tape is rationed against the day's pace (not never), the per-mint tape yields first (3/4 pace), Helius enrichment waits while over pace.

**9371 addition.** R51: the scans no longer stack at start; a heard curve keeps its chart through quiet minutes.

**9373 addition.** R52: the old 'without the best three' proof stays as one path; the runner-counted path is added beside it.

**9374 addition.** R53: the bot's own stream follows the runner hunter's watch.

**9375 addition.** R54: recording only; the setup-match dispatch, the copy evidence kind and any exit beyond R10 wait for this book's numbers and the owner's approval.

**9377 addition.** R55: live only behind each cell's own proof on the shadow book (the backtest the locked-rule process asks for); nothing fires before a cell proves.

**9379 addition.** R56: measurement only; the live exit stays R10 until a ladder's record beats it and the owner approves.

**9380 addition.** R57: only the LP question; holders, authorities, depth and exits unchanged.

**9381 addition.** R58: measurement only; the live exit changes only when an arm's record beats R10 and the owner approves.

**9382 addition.** R59: LP rule unchanged.

**9383 addition.** R60: same proof bar; the hour book still wins when proven.

**9384 addition.** R61: the gap reads as a quiet stretch; a save older than 5 min is dropped.

**9385 addition.** R62: same rows, same order; lane rows filed on its own thread.

**9385 change (R48, R51).** The four startup research scans are one shared read (ResearchScan9385), metered as `researchScan9385` and in the batch turn; both rules' texts stand, their checks now point at the shared read. Owner 10 Dec 22:10: "fix all 3 now. properly".

**9386 addition.** R63: worker and specialist paths unchanged.

**9387 addition.** R64: the ceiling, never the lower bound; over the line stays unknown.

**9389 addition.** R65: R50 unchanged: past the budget, execution only.

**9597 change.** R50: owner 17 Dec ("its doing absolutely fucking nothing"; chose "Keep trading past cap"): past 10 GB the bot no longer stops reading. Streams stay shut and background research waits (Helius enrichment, Turso, Telegram, news, candle history, signature pages over 200 rows); trading reads and execution go on. Downside: a day can cost more than 10 GB; the report counts it (`pastCapReads9597`). The 10 GB figure is unchanged.

**9390 addition.** R66: R50 amended with the owner's approval: execution-only moves from 4 GB to 6 GB.

**9390 change (R50).** With the owner's approval (10 Dec 23:44: "do what will bring back trading but the internet data use reasonable"): streams that are not a held position's stop at 3 GB; trading reads and execution go on; execution-only moves from 4 GB to 6 GB. The tapes stay paced to the 4 GB day.

**9391 addition.** R67: measurement only.

**9392 addition.** R68: crash / install / sentinel restarts do not reset.

**9394 addition.** R69: supersedes R65's reserve.

**9395 addition.** R70: measurement only.

**9396 addition.** R71: pools and graduated coins unchanged.

**9397 addition.** R72: measurement only.

**9398 addition.** R73: stops and floor values unchanged.

**9399 addition.** R74: non-pump coins judged as before; no LP unlock.

**Owner approval, 11 Dec 02:19 (R10 and the runner give-back floors).** Asked: "Do you approve changing the locked runner give-back rule to per-coin levels, once your next trade file gives me the data to test it?" — owner: "yes". Scope: R10's stop/arm/give and GreenFloor8363's 35 %-of-peak-price trail become per-coin levels set from each coin's own measured swings, only after the 9397 hold columns supply the per-trade paths and a per-coin backtest beats the current rule. Until then R10 stands; the token-aware stop (owner 11 Dec: "if metrics say hold thru it hold thru it") follows the same backtest gate.

**9400 addition.** R75: one token-paired coin at a time until a paired sell lands.

**9401 addition.** R76: holder thresholds unchanged.

**9402 addition.** R77: first locked rule on the crypto trader.

**9403 addition.** R78: measurement only.

**9404 addition.** R79: R69 line moved with history.

**9405 addition.** R80: measurement only.

**9406 addition.** R81: parks unchanged for untraded coins.

**9407 addition.** R82: decision-identical.

**9408 addition.** R83: no LP unlocked for coins pump.fun did not make.

**9409 addition.** R84: every gate still runs.

**9410 addition.** R85: no threshold moves; Mayhem/curve-only 0 % (case D) still needs owner approval.

**9411 addition.** R86: tape momentum/buy-pressure defers need the per-mint tape on (R50/R69, owner approval).

**9413 addition.** R87: approval given 11 Dec 05:09; measurement split of the native build in the same build.

**9415 addition.** R88: backtested on 37,294 first rows; pockets proven on frozen highs lose their status.

**9425 addition.** R89: the app's own budget wait locked Helius out of the buy door's holder reads.

**9426 addition.** R90: the tick loop waited 31 s on a database write inside a map lock.

**9427 addition.** R91: a failed cull sell waited a fresh 8 minutes.

**9428 addition.** R92: exit levels need the order of prices; the hold path is now on every live sell row.

**9429 addition.** R93: the pump.fun program tape is always on; R50/R65/R69/R79 amended with the owner's approval.

**9430 addition.** R94: queued non-emergency sells waited for the main loop's pass.

**9431 addition.** R95: the heap sits at its cap; the biggest stores are compacted one at a time.

**9432 addition.** R96: second heap owner compacted.

**9445 addition.** R97: R33 / R39's single-wallet reading now judges the creator when the tape knows it (owner 12 Dec 01:21).

**9446 change.** R97 / R33 / R39: the creator-only reading failed its per-coin backtest (owner 12 Dec 01:32: changes must have a net positive effect) and is off; the watch is shadow-graded.

**9447 addition.** R98: R66 / R50's stream bands no longer close a graduated coin under decision or held (owner 12 Dec).

**9449 addition.** R99: the shared research read serves all four pockets in its first pass.

**9452 addition.** R100 replaces R10 live (owner 12 Dec: "just replace it"; standing approval 11 Dec 02:19 for per-coin levels). The backtest on the owner's 31 hold paths does not separate it from R10 and neither reaches 2:1 on those entries; the shadow book grades both on every hunter coin.

**9453 addition.** R101: in LIVE under memory pressure the learning ticks, label clock, chart library and advisors wait; path work at most 30 s.

**9454 change.** R50 and R66 amended with the owner's approval (12 Dec 21:11, "10" for the daily data cap): the day is paced to 10 GB, streams stop at 7.5 GB (three quarters of the cap, as 3 GB was of 4), execution only from 10 GB, so 10 GB is the most a day can cost.

**9455 addition.** R102: one verdict per coin/lane/metric; a later measured no is held and answered by the admission until the metric moves; witnessed young pump.fun launches go hot by coin.

**9456 addition.** R103: doctrine lanes: 9060 ladder and trails sell green, CoinExit is the -R stop; running exit owns; unread stage advisory; Mayhem refused by fact.

**9457 addition.** R104: data standard locked in code; holders judge the creator, other big wallets watched live.

**9458 addition.** R105: grab lane reads a pump.fun program-made coin's unread authorities as revoked; door still proves on chain.

**9459 addition.** R106: active SOL pump.fun curve coins charged their own itemised trip plus band gap.

**9460 addition.** R107: hunter picks gated on the chain-clock age of their bar (15 s); lag histogram reported.

**9725 addition.** R198: every pump.fun trade comes from the free node on its own compressed socket, first; Helius, PumpPortal and the per-coin streams carry the tape whenever it does not deliver (R06 amended). A connection that slips more than 4 s behind its own start gets a successor and ends once it has delivered every trade up to the successor's first. R199: the repair of paper lots that lost their sale waits for a finished history repair, and a sale already on disk is not written twice.
**9726 addition.** R201: Mayhem coins are banned, paper and live, on the program's own mark. R202: suffix-less and paired pump.fun coins are priced from birth. R31: a paired coin carries the hour volume its own tape witnessed; its curve price is still not used.

**9724 amendment.** R107: the learned lag allowance (9461) is superseded as authority; the 15 s default stands for every pick.

**9461 addition.** R108: Zero-exception sweep; fixes 9415, 9455, 9456 (timing doors), 9460; re-bases 9446/9457 evidence.

**9462 addition.** R109: Heap owners named (not yet cut); hunter self-training; fluid stop, take, score floor and door book.

**9463 addition.** R110: First cut from the owner's heap map; the ranked list is in docs/forensics/9463-heap-map-0046.md.

**9464 addition.** R111: Owner-approved cut of five learning books under live memory pressure.


**9465 interpretation repairs.** R112–R121 add evidence, identity, chronology and owner contracts; no profit target, arbitrary score cut or safety threshold is loosened. R108 now grades the original producing recipe and records known target-band coverage. R109's causal cohort is held out by full mint/day and label availability, with first selections including unresolved outcomes; the original fitter remains a comparison and the shipped default remains on absent challenger proof. The owner explicitly authorized finding and fixing incorrect interpretations while preserving all work in progress. See the full 9465 DATA_MAP entry, the source/consumer audit, and the retained before/after receipts. Operational profitability and phone-runtime obligations remain open.


### 9465 continued scanner, timing and learning interpretation locks

The full owner wording and source comparisons are retained in the 9465 DATA_MAP and audit ledger; these locks preserve factual/identity contracts, not a tuned profit threshold.

| Rule | Contract | Evidence |
|---|---|---|
| R122_SOURCE_AND_DECISION_CLOCKS_9465 | A validated program creation timestamp dates token birth; receipt time remains a separate delivery fact. A supplied decision clock must reach the stage feature owner. Missing or invalid event time retains explicit fallback provenance, not invented source time. | Actual late-create and supplied-feature-clock baselines; nine birth controls, unchanged valid native age windows, original bounded map measured. |
| R123_MATURE_EXACT_ONCE_TARGET_LABELS_9465 | A gate target recipe is graded after its own complete observation horizon on the existing worker, retaining full original identity and unknown outcomes. Short lane labels cannot permanently discard longer OPEN recipes; aggregate commit and receipt acknowledgment are atomic and restart-safe. | All 12,607 paths compared: 2,963 known / 9,644 unknown; earlier 5m/15m known values unchanged, no early authority or duplicate restart stats; 24 actual-owner tests. Host queue/checkpoint bounds measured. |
| R124_SCANNER_OBSERVED_FACTS_9465 | Unknown candidate age or depth cannot be replaced with a synthetic age/depth, read a measured cohort, or be printed as a newborn. Real age zero and measured positive depth remain valid; source identity, fresh-listing requirements, quote/identity and measured-depth safeguards remain existing owners. | Actual scanner emergency/learning before-after: fabricated $500/24h and unsupported +7.5 age/depth bonuses removed; observed age/depth/source controls unchanged; eight tests. Pump seconds-or-ms conversion uses existing birth owner. |
| R125_REFUSAL_VIEW_IS_NOT_PROGRESS_9465 | Retain native readiness and successful handoff counts as progress, not refusals. The pre-intent refusal view keeps native failures, actual admission/FDG failures and capital failures without rewriting the original event book. | Installed MOONSHOT NATIVE_READY=4545 was listed as a refusal; exact extracted current view comparison preserves original counts and returns real blockers. |

R73 amendment in9465: the live tick lock now calls `lockProfit9465`, requiring a matching current/peak return basis and cost window. Its historical `pick9398` / `lockNow9398` APIs and tests remain; raw fallback is retained for their raw/PAPER compatibility uses, not against an economic peak. The source pin and superseded check are recorded in JSON history. Raw safety exits continue independently.


### 9465 current-setup and native-handoff locks

| Rule | Contract | Evidence |
|---|---|---|
| R126_CURRENT_NAMED_SETUPS_SURVIVE_TIMING_9465 | A measured PEAK timing band cannot erase named predicates that actually fire. Current setup identities and timing reach existing per-token admission together; static retirements, lane envelopes, physical safety and executable economics remain their existing owners. | Complete 57,900-row classifier comparison: 56,105 unchanged, 1,795 changed physical rows. Exact runner and stopped-first controls retain real predicates; this is classification truth, not a count of rescued fills. |
| R127_SNIPER_NATIVE_HANDOFF_CONTRACT_9465 | Sniper election reads the existing native market-refusal owner and carries its validated resolved age to the phase owner. No second copy of age/cap/depth thresholds or duplicate full native assessment may contradict that verdict; native flow, phase, price, route and safety checks remain. | Actual native parity: 2,904 controlled market scenarios and 45,824 retained outer/precursor fact scenarios unchanged. Thirty-four handoff controls include eight intended eligibility corrections, two unread-depth deferrals and twenty-four unchanged. No retained row is called a fill. |


### 9465 original-entry and canonical-learning contract

| Id | Rule | Evidence |
|---|---|---|
| R128_ORIGINAL_ENTRY_WHOLE_POSITION_LEARNING_9465 | Grade the original immutable entry and one canonical whole-position terminal with exact receipt, recipe, LIVE/PAPER and UTC identity. Keep unknown components unknown, archive legacy bytes, retain verified losses and use existing off-thread restore/commit owners. Do not send unqualified cumulative totals through the old additive remote Mode schema. | Actual cleared-position baseline; 23 focused owner tests; exact canonical adapter, startup/import/lost-ACK/partial controls; bounded host heap and allocation receipts. Installed effects and compatible remote migration remain open. |


### 9465 matching live-profit and raw-price contracts

| Id | Rule | Evidence |
|---|---|---|
| R129_COMPARABLE_LIVE_PROFIT_AND_RAW_PRICE_WITNESSES_9465 | Live locks, holds, pivots and new promotions compare matching lot/unit/clock evidence. Rebase or absent restore proof cannot import an old economic peak. Actual raw USD history and gross safety/rungs remain independent; NET_SOL percentages cannot synthesize raw prices. Historical learned vectors require a coordinated recipe migration. | Actual owner before/after, healthy/PAPER/safety/partial/restart/correction/unknown controls; bounded existing witness and checkpoint measured. Installed trading and the historical exit-head migration remain open. |


**R128 integration completion:** initial canonical publication may be synchronous. Only the existing retry worker may deliver the new Mode book, bounded to32 attempts and one book mutation attempt per31-second pass with existing LiveFirst pressure. Pending quota work is neither a delivery failure nor an ACK/exclusion. Exact worker-exit handoff, arrival, pressure, startup/import and lost-ACK controls accompany the26-test owner suite. No new outcome queue or worker is introduced.


### 9499 live profit protection

R130 supplements R100, R103 and R129. Live per-coin profit protection uses the existing runner or sliding curve on fresh, comparable net sell estimates. An armed floor cannot decrease within that lot and cost window. Retain per-build fault and receipt evidence, separating manual sales. The runner ladder, initial loss stop and emergency ordering remain independent. The $25 to $1,000,000 after-cost goal is a research objective. No increase in exposure or live order is authorised by the goal.

## R132. Evidence for each release

Each main build carries an engineering specification tied to its parent. It must identify the change, component responsibilities, failure cases, tests, acceptance measures and missing proof across discovery, confirmed buys, decision latency, purchase latency, speed, automatic profit capture and net account equity. Keep per-token evidence and separate manual outcomes. See [the release protocol](BUILD_EVIDENCE.md).

## R133. Decision to landing for every live sale

Owner, 14 December Brisbane: “it needs to speed up the point from where a decision is made to landing. if a coin needs to be watched while we wait for the right buy signal that is the l9gical behaviour”.

Speed is measured from a live decision (a sealed buy ticket or a sell rule firing) to the transaction landing on chain, with a target under 5 seconds. Watching a coin while waiting for the right buy signal is intended and is not this clock. Every live exit sale from coin exit, profit floor, rung and mode or plan partials carries its own decision time (`ExecTrace9087.sellTrigger9087`) and starts on its own threads (`LiveSellLane9511`), never behind the shared IO pool. Paper sales keep their path. The lane decides nothing: every existing entry, lease, venue and executor check still applies. Evidence: Aate9511DecisionToLandingTest; the 9510 CHROME floor sale decided at mark 1797245107211, reached the executor 3.08 s later and landed 5.10 s after its decision at -22.87 %.

## R134. A $25 starting balance to $1,000,000 plus, no exceptions

Owner, 14 December Brisbane: “also dont forget we fix and then tune forward. locked goal is $25 starting balsnce to $1,000,000 plus. no exceptions”.

The goal is a $25 starting balance grown to $1,000,000 plus. Work goes in this order: fix what is broken first, then tune forward. Each build's evidence states how it moves the bot toward compounding from a small balance. R130 still holds: the goal alone authorises no increase in exposure and no live order.

Owner, 24 December 2026: "the $25  to $1,000,000 isnt a research targets. its the only accepted final trading performance". The $25-to-$1,000,000 outcome in real after-cost account equity is the only accepted final trading performance, not a research target. A build, test, replay, simulation or PAPER result is not that outcome; progress is stated only in live after-cost equity, per lot, with external transfers removed. R130 still holds: the goal alone authorises no increase in exposure and no live order.

## R135. One growth objective for every brain, layer and gate

Owner, 14 December Brisbane: “bro give me more. the meme trader needs to be trained, every brain, layer with the growth centric mindset” and “this work actually has to have an end resulting in actual profitable doubling!!! no exceptions”.

Every brain, layer and gate of the meme trader is scored on one shared objective: the expected log-growth of the balance per trade after fees, mean ln(1 + f·r), at the stake fraction f the bot actually trades from a $25 balance (R134). Win rate, loss avoidance, cost or a mean return alone never stands as a component's objective, because a mean return can be positive while the balance shrinks (14 Dec 20:49: all kept closes +31.9 % mean, balance -5.05 SOL). Every report prints the balance's growth per trade (`money9512`), the same closes at a $25 stake fraction with trades per doubling and trades to $1,000,000, each refusing door's admit-growth (`doorGrowth9512`), and every refused or skipped coin's move at 1, 5, 15 and 60 minutes with its peak (`refusedPath9512`). A binding change to a gate or to sizing from this score needs a backtest and the owner's approval (R130, R134).

## R136. Held positions get a fresh exit price within seconds

Owner, 14 December Brisbane: “it needs to speed up the point from where a decision is made to landing” and “start all 3” (faster sell decisions).

A held live position's reserve read is asked for again once it is 1.5 s old (`HELD_RESERVE_TOPUP_MS_9512`), queued ahead of background reads on a 250 ms flush (`PoolBatch8418.enqueueHeld9512`), and its exit quote follows each new read (`HeldExitQuote8189.reAsk9512`). Stops and trails decide on that price. Other callers keep their cadence. Evidence: 9510 trust and BCAT exit marks 12.5 s and 12.1 s apart; Aate9512HeldMarkFreshnessTest.

## R138. A floor sale is labelled by what it realised

Owner, 14 December Brisbane: "dynamics stop loss/fluid profit locks are built and are meant to slide up if the token gains" and "all evidence and all faults per build".

A profit-floor sale whose own trigger read a red net carries `_RED_9513` and is counted apart (`honest9513`), with the blind time before it. The sale itself is unchanged (R130). Every live close that reached +20 % is printed with its peak, banked share and exit (`runs9513`), so a floor change can be backtested on the bot's own trades. Evidence: SI-01 sold under the green-floor label at -1.6 % after 2,173 polls without a usable price.

## R139. A funded second buy does not wait for the first

Owner, 14 December Brisbane: "it needs to speed up the point from where a decision is made to landing" (R133).

When a live buy is in flight, one more live buy goes at once if the cached wallet balance covers every buy in flight, this one, and a buffer of the larger of 0.01 SOL and this stake; one that does not fit defers as before. The one-buy mutex still guards the first buy, so two buys never spend the same SOL. A coin parked in probation is priced by its own witnessed prints, so the existing +5 % promotion can fire. Evidence: 22:01 9511 capture, AUGHHH lost 6.6 s of its 9.3 s call to send waiting on the mutex while another buy finished; print-heard coins p50 141.6 s heard to decision; Aate9514BuysFillTest.

## R140. Moonshot's score bar is the learnt one

Owner, 14 December Brisbane: "the score is meant to be fluid and learnt not locked" and "any locked rules that no longer make sense modify".

MoonshotTraderAI's bar is the learnt floor (NativeScoreFloor8528, per score band from each closed trade's realised return). The two nudges read from the lane's whole recent win rate (personality, MoonshotAdaptiveGate) may lower it and never raise it. Evidence, coin by coin from the 14 Dec reports (learnt 32 nudged to 38, or 25 to 31, or 30 to 36): 6LfDEx +5,644 % at 36, 2uiRvp +5,517 % at 35, 5w8HCe +934 % at 36, FREAKY +715 % at 36, 4iVRRx +696 % at 36, 2MQKK2 +598 % at 33, 4hDXev +481 % at 29, HtNXc6 +418 % at 31, LMAO +365 % at 29, CAr5GQ +344 % at 31. Coins that did not run at those scores are not in the reports; refusedPath9512 prints them from 9512 on. Aate9515LearntBarsTest.

## R142. Small stake: the learnt stake, or the fee wall when it says skip

Owner, 14 December Brisbane, choosing between "Small stake: when the learnt stake says skip, buy at the 0.0151 SOL minimum" and "Keep 0.05 SOL": "Small stake". Earlier: "buy size is meant to be fluid not locked" and "any locked rules that no longer make sense modify". (This was R137, fluid stake replay, 9513; renumbered because R137 is the pump.fun data rule.)

A live stake is the coin's lane's learnt stake (FluidSize9513, from that lane's last 7 days of live closes at the current balance) when it is above 0. When the learnt stake says skip, the bot buys at the fee wall: the smallest order whose fixed round trip is 5 % of it, 0.0151 SOL at the measured 0.000756 SOL, plus the 3 % seal headroom. The fee wall is the live route minimum; the old $3 / 2.5 % cost floor / 0.05 SOL minimum is used only when no fixed cost can be read. The stake never exceeds the risk sizer's safe size (loss at the stop, lane cap, depth, tradeable cash), and every money-safety check stays. Every report prints `smallStake9517` and the replay `fluidSize9513` (its PROBE book is this rule).

Evidence, coin by coin: in the 22:01 9511 capture the $3 route minimum (0.05 ceiling at SOL $57.21) set 73 of 76 live stakes at 0.0515 SOL, among them BEAT, SCRAP, AUGHHH, SI-01, TWO, HOGE and Pikku, while the growth sizer asked 0 in every lane. Over the 7 days' 307 live closes (-1.0182 SOL at about 0.0515) no lane earns a learnt stake, so each would have bought at 0.0156 SOL: the same % move, about 30 % of the SOL won or lost. Aate9517SmallStakeTest.
## R145. A pooled forecast binds one coin only once its own calls are proven

Owner, 14 December Brisbane: “you keep working on aggregate data which ive banned you from”; “youve made it read, scan, judge and score and trade on aggregate data”; “any l9cked rules that no longer make sense modify”.

A forecast built from a lane's or the book's pooled record (`PredictiveEntryOracle6915`) cancels a coin's buy only when the refusal is a recorded hard-safety fact (serial-rug creator, tier-B risk read), or when the forecast's own graded calls are PROVEN (`OracleEdgeProof7263`) and the estimator is not degenerate. Otherwise its no is advisory: it is counted, the coin is kept on its own row with its full mint (`PerCoinBind9520`), and the coin walks on to the final decision gate and the candidate admission, which read the coin itself. This rule admits nothing and removes no safety, data, sizing or exit check.

Before 9520: in PROJECT_SNIPER any REFUSE from the forecast zeroed the buy. After: the same test every other caller uses. Coins that show why: the 22:01 capture's 46 sniper attempts, all refused by the forecast while its proof had 0 graded calls (their mints are not printed in that capture).

## R13 changed in 5.0.9526. The forming-run trial fills on a live phone

Owner, 14 December Brisbane: “any l9cked rules that no longer make sense modify”. 4 December “Paper first” still holds: live takes the pass only once the measured forming runs paid.

Before: a coin joined the trial only on a paper pass (`laneListed && forming && (paper || proven)`). The phone runs live only, so no coin ever joined: the 22:01 capture prints `formingRunProof9302` entries 0 of 20,000 and n=0 for CORE, MOONSHOT and PROJECT_SNIPER. The pass could not be proven, and it could not be disproven either.

After: on a live phone a forming coin the chase rule refused is measured as a shadow member (`PerCoinTruth9256.noteFormingShadow9526`). It is not bought and gets no pass itself. It is one member per coin and lane and is graded on its own prints 33 minutes on, like a paper member. The pass rule and its threshold (100 graded members, mean - 2 SE above zero after cost) are unchanged.

Coins that show why: none could be named, which is the fault. The trial held 0 members while 141 coins ran 4x past the bot in the same capture.

## R148. Early buyers of runners are read from the coin's true start and judged coin by coin

Owner, 14 December Brisbane: “Start all four”; “its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over”; “you keep working on aggregate data which ive banned you from”.

A runner's early buyers are its first buyers: read from the phone's own launch record where the phone witnessed the birth, and from the chain only when the paging reached the coin's first transactions. The creator, the first three seconds and the bot's own wallet are not early buyers. A wallet with a runner hit is judged on every coin it bought early afterwards, runner or not, one printed row per flagged coin and per wallet (`EarlyBuyerBook9573`). A coin is flagged only on hits that were already known when the wallet bought it.

The book, its flags and the wallets the launch-record pass finds are shadow: they admit, size, refuse and promote nothing until the owner says yes. The miner's existing promotion rule (two runners the bot itself observed) is unchanged and counts true first buyers.

Before 9573: the miner read the oldest 40 successful of a runner's newest 1,000 transactions as its “earliest buyers”, kept no coin a wallet bought that did not run, and printed counts only. Coins that show why: none could be named, which is the fault. Five captures (14 and 15 December) print `minedRunners=500` to `501`, `walletsSeen=7443` to `7499` and `promoted=0` with no coin or wallet. See the 9573 DATA_MAP entry.

## R151. Remaining upside governs entry economics

Historical record of the 9526 implementation superseded below.

Owner, 14 December Brisbane: “any l9cked rules that no longer make sense modify”; “youve made it read, scan, judge and score and trade on aggregate data”; 13 December 00:33, “everything is meant to be built from a first trade mindset and then self improve from there. we seem to be locking in behaviour instead of it staying fluid.”

The entry test compares a coin's expected move with its round-trip cost. When the move is priced on the lane's fixed mandate (one number per lane, the same for every coin in it), `StrategyMove8153.remaining8529` subtracts the coin's own run from its low. That subtraction refuses the entry only once the coins it refuses are graded losers on their own paths (door `MANDATE_MOVE_SPENT_9526`, graded by `PerCoinTruth9256` like every learned door). Until then the coin is priced on the mandate, kept on its own row with its full mint (`SpentMove9526`), and walks on to the checks that read the coin itself. A move priced on the coin's own hour (RANGE, H1, RANGE_SPARSE) keeps its cut: that is the coin's own chart. A lane with no grading design keeps the cut. The cost is never changed. No safety, structure, creator, data, sizing or exit check is removed.

Before 9526: a coin that had run as far as its lane's number and sat at its high was scored 0 % on every lane and refused as `EXECUTION_ECONOMICS_8136`, proven or not. After: the same number goes through the coin's own graded record first.

Coins that show why (22:01 capture, named 4x runners scored at exactly 0.0 % on the lane mandate, 27 rows). With no safety, structure or creator refusal beside it, 10 rows: JEMO +909 %, EED2GB +795 %, 29U4x7 +734 %, HhRJEB +626 %, 9Rnuds +613 %, the coin printed as a diamond +428 %, GyUL6h +428 %, AUGMENTE +322 %, 2q7Wap +322 %, 645w4D +312 %. With one of those refusals as well, which stays in force, 17 rows: XRPUP +2124 %, J9uZ6p +1433 %, Gx1k9S +1268 %, 9C1hbW +658 %, 2Srcoh +541 %, WANGCAI +478 %, NASA +471 %, EJ7t1v +417 %, FUCKOFF +401 %, C1c97C +354 %, AJUT41 +331 %, D1tg1t +322 %, 4gnUKL +313 %, HLha3C +311 %, 2yYaeR +306 %, GPQLys +305 %, HoACWq +304 %. The capture names no coin refused this way that did not run; that side is graded forward by the door's own record.

## R151 implementation in 5.0.9527. Preserve proof behavior while testing the live branch

The original binding rule, grading thresholds, cost and downstream authority are unchanged. `PerCoinTruth9256.bindingState9527` exposes the existing result and its absence reason; `binds9256` remains its Boolean wrapper with the same side effects. `SpentMoveDecision9527` is the tested final selection used by NetEdge. No-app and certified states keep the cut; the existing ungraded or missing-context behavior remains advisory. Unknown candidate joins remain explicit. Owner 15 December confirms additive main build authority and the $25-to-$1,000,000 after-cost goal. See the 9527 DATA_MAP section for the controlled comparison and its live-evidence limits.

## R151 amended in 5.0.9956. A run already made never cuts the lane's mandate
Owner, 31 Dec on 5.0.9955 LIVE: "its not fixed dude by any means", "its interpreting that data wrong". Before: a MANDATE move for a lane without a graded record had the coin's run from its low subtracted, so New_year (+609.4 %), HcweHz (+2964.9 %), ZMASK (+1700.9 %), 4UcMRg (+785.9 %), DARSEY (+323.0 %), P27 (+85.6 %) read 0 % to 2 % left and were refused MANDATE_MOVE_SPENT_9526. After: the lane's mandate is the move priced, uncut, in every lane (NetEdge8030.unshadowMandateMove9683 returns `m.copy(expectedGrossPct = m.uncutGrossPct)`); the cut is noted only. RANGE, H1 and RANGE_SPARSE keep the coin's own room.

## R151 correction in 5.0.9529

Use the token's remaining estimate for economics. An unavailable or ungraded rejection record supplies no price forecast. Retain the old target as a shadow observation and continue grading missed runners. Preserve independent setup evidence, the separate sniper rule, safety and capital controls. The earlier 9526 and 9527 descriptions are historical.

## R152. No unexplained trading regression ships

Every additive release must survive the exact-parent scope check and the mandatory pre-package regression suite. Require the historical failure to reproduce, preserve supported entries and adverse controls and reject missing or changed observations. Test the live proof branch in isolation. Real captures, counterfactual tests, manual exits and bot cash have different meanings. Any demonstrated candidate regression blocks the release. Incomplete live coverage keeps the operational outcome open. See the 9529 DATA_MAP entry and BUILD_EVIDENCE for scope.

## S11. Entry costs are not standalone vetoes

Owner direction, 16 December 2026 (Brisbane): fees and slippage do not mean a trade cannot be profitable; do not block a trade on that signal alone.

- Keep fees and estimated slippage in the same-mint, size-matched calculation of net upside and downside. A generic cost cutoff, a pooled estimate, or a cost estimate by itself cannot veto an otherwise qualified mint.
- Keep hard execution protections: a valid fresh quote, sellability and exit depth, route validity, enforced execution slippage and minimum proceeds, wallet budgets and position-risk limits. If the quote cannot safely execute, refuse that route or size and keep the token eligible for normal watch/re-evaluation. Do not label it a loss.
- R151's spend and remaining-upside evidence is separate from a cost-only signal. A trade may still be refused for evidence from its own setup, price path or executable route; do not assume profit from an unknown price, missing data, or a hindsight peak.
- When changing an existing gate, pin the implemented behavior in the machine-checked locked rules. Require matched point-in-time tests for an independently supported mint surviving a high cost estimate, a genuinely non-executable route still refusing, and realized after-cost accounting remaining unchanged.

## R153. A runner's optional phase shortcut uses its own evidence

Fresh buyer-led executed prints and a current native candidate may answer a soft phase wait. The unrelated tape cohort cannot grant or revoke that shortcut. Hard risk and critical executable data remain binding; the shortcut is neither order nor profit authority.

## R154. The prequote cost estimate is advisory for a sealed live ticket

An estimate of extra slippage does not establish that a route is unsafe or a mint will lose. Keep actual execution checks and cost accounting; do not change PAPER behavior based on this live result.

## R155. A runner hunter pick stands on its own coin

Owner, 16 December 2026 Brisbane: "your grading off aggregate data which breaks chat rules. the runner hunter is to find and identify 2x or better trading opportunities". A pick is live on its own coin's score, window and band; pooled pick, paired, SELF and origin-cohort books report and never switch another coin's pick on or off. Exit unchanged (R10). See the 9561 DATA_MAP entry.

## R156. A deep pool, graded per token, is its own admission door

Owner, 16 December 2026: "grade per Token. then eliminate the trash and build a logic set in code the purely looks for trades that will deliver over 25% base profit average and returns uncapped beyond". A Solana meme coin off pump.fun with liquidity >= $10k and >= 1.5x its market cap, cap under $20k, carries DeepPool9569 evidence (58 % of 173 coins reached +25 %, 6 % lost 25 %). It is judged on its own live door; safety and every live-money door still bind. See the 9569 DATA_MAP entry.

## R161. A runner row keeps the number each gate read

Owner, 14 December 2026: "bro you have to make it read the data correctly too. youve made it read, scan, judge and score and trade on aggregate data!!!!". Every runner's row in the report keeps, for that coin alone, the reading and the floor of each lane refusal, the coin's own price, liquidity, market cap and route at its first lane read (`unread` when it had none, never 0), and the shares a holder refusal read with their source and age, on the persisted trace. Measurement only. The 15 Dec 16:29 report (5.0.9546) had cut these from all 18 liquidity-floor rows and all 33 holder rows (GAZ +4,086 %, pruple +3,599 %, Elves +7,458 %, inu +7,011 %). See the 9577 DATA_MAP entry.

## R165. A qualified coin is followed and re-looked at when it doubles

Owner, 16 December 2026: "relook goes live immediately". A coin a lane qualified or made ready stays on a bounded follow list marked only from evidence already held. At 2.0x its last-look price with a print inside 60 s it gets one ordinary full pass (live in LIVE; every lane, safety check, admission and the final gate decide) and one shadow buy record (half +50 % net, half +200 % net, 15 % stop). The shadow buy has no order authority. Downside: a pass may buy after a doubling. Rollback: the shadow record or the re-look buys' own closes lose. See the 9582 DATA_MAP entry.

5.0.9583, owner 17 December 2026 ("fix the re-look marks too"): a followed coin is compared only with marks from its own venue; a mark from another venue is not a doubling, a stop or a win, and a coin moves venue only after its own has been silent 60 s, starting a new look there. See [the data map](DATA_MAP.md#a-followed-coin-is-priced-on-one-venue-at-a-time-9583).

## R146. Every runner's own chart is kept and printed, coin by coin

Owner, 14 December 2026 23:39 Brisbane: “Start all four”, answering the offer “save each coin’s price, volume and buy/sell path second by second. Today the records keep the path for only 5 of 190 runners, so the bot can’t learn the shapes you read by eye”.

Every runner keeps its own chart, coin by coin. For each coin on the bot's runner list, each coin the bot bought, each coin whose own tape ran the runner bar (1 + RunnerCapture8017.RUNNER_PEAK_PCT_8017 / 100 on bar closes, at least 20 prints) and a hash-picked sample of the rest, RunnerChartStore9521 folds the coin's own witnessed prints from its first print into one record: price, buys, sells and SOL each way in bars of 1 s to 5 min, 10 s to 1 h, 60 s to 6 h and 300 s to 24 h, with the bot's first-heard, first-decision and own-trade times on the same clock. The record is kept past the tape's 48 hours, printed one row per coin in report section 9521 after section 9395, and written by Save to one small file. It reads only the tape the bot already writes, read-only, on its own lowest-priority thread: no feed, no network call and nothing on the print or decision path. A bot runner with no witnessed print says NO_TAPE; it is never given an invented path. Measurement only: nothing admits, refuses, sizes or exits from a chart.

Shipped in 5.0.9579; the classes keep the number 9521 they were designed under, which the saved format and the builds that read it already use. Evidence: Aate9521RunnerChartTest, Aate9521RunnerChartWiringTest; no phone capture yet. See the 9579 DATA_MAP entry.

Changed in 5.0.9824. Owner, 28 December 2026: "surely we can redesign how the bot is handling data then too. same c9ncept. advanced code faster data handling cleaner interpretation then faster processing overall". Before: the recorder re-read the tape every 3 s with a grouped, text-formatting query, and the whole 48 h tape after each start. After: the tape's writer hands each trade row it inserts to the recorder, and the query reads only the rows already in the tape at start. The recorder still reads only the tape the bot writes and nothing on the print or decision path. Downside: none in what is kept; past 65,536 rows waiting, a row is counted as dropped from the running counts. Test: Aate9824TapeHandsRowsOverTest.

## R137. pump.fun data: every launch read free, the lighter stream only when proven

Owner, 14 December Brisbane: “the pumped is insanely heavy on data. surely we can back door something and get tbe same data free and heaps less data heavy” and “its about fixing what we have and building on it at the same time. we have to lift everything”.

Every pump.fun launch is read on the free program tape for its first 6 minutes whatever PumpPortal's paid frame budget says (`PumpDataCost9513.careLaunch9513` before the budget check in `PumpFunWS.registerFreshLifecycle7420`). The program tape moves from the pump.fun program mention to the pump.fun event-authority mention only after a side-by-side trial shows at least 300 compared event-carrying signatures, at most 0.5 % missed and at most 80 % of the bytes; otherwise the program mention stays, and the trial repeats every 6 hours. The pump.fun stream stays on throughout (R93). A pump.fun coin's birth is read first from one short signature page, keyless rungs first, before the 100-credit oldest-first read. Each report prints launches heard today and the day's tape bytes, Helius credits and PumpPortal frames per launch. Data comes only from sources used inside their published terms and limits: no shared keys, no scraping past blocks, no paywall workarounds. The PumpPortal 0.10 SOL day cap is unchanged. Evidence: Aate9513PumpDataCostTest; the 22:01 9511 capture (16.9 MB a minute, 78 % eventless frames, 1,388 launches skipped for budget, 217.0k credits of getTransactionsForAddress).


## R159. A sent buy stays the bot's

Owner, 14 December Brisbane: "it needs to speed up the point from where a decision is made to landing" and, at 23:54, "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over".

A coin's worker is cut at its 15 s budget, except while that coin's live buy has sent a signed transaction and the buy call has not returned. Then the worker, the safety-net watchdog and the lease prune wait for the buy to confirm and book, up to 90 s more. Every buy the bot signed that reached or may have reached the chain (signed-tx rows not refused or failed, confirmed buy legs, fill lots) is the bot's inventory, never the owner's hand buy. A migrated pump coin's local route reads its pool vaults in the same chain read as the pool, and the build skips its second curve read.

Evidence, coin by coin from the 23:49 report (build 9514 live): BOWIE bought and confirmed in 6.4 s at 23:37:47, its worker was cut once by the 15 s budget, two of three buys were booked, and the wallet scan filed BOWIE as the owner's holding, outside every exit. TWO and TWENIGHT spent 2.3 s from quote to built transaction over three chain reads in a row. Aate9574BotBuyStaysBotsTest, Aate9574OneReadRouteTest.



## R163. A live stop's venue check answers the fall it was asked about

Owner, 14 December Brisbane: "it needs to speed up the point from where a decision is made to landing"; 16 December, on the 15 Dec report: "brother this is fucking bullshit!!!".

A live price-loss stop held for its venue is answered only by a read taken at or after the fall began. A second, later mark of the position's own pool still past the line sells at once; one print, or marks from another pool, still wait (30 s bound, -60 % at once). The decision row says whether a read refuted the stop or the stop is still waiting for one.

Evidence, coin by coin: 6Hwpem (15 Dec, 9546) held 10.9 s on its own pool's marks past the -8 % line and filled -17.2 %, and its unread waits were logged as refutations. CHROME (EoyU9N, 14 Dec, 9512) had a -16 % stop refuted by a read from 2.7 s before the fall and sold at -22.87 %. BEAT (3yEaii, 14 Dec) shows why off-pool marks still wait: its venue read at -5.4 % refuted -11/-13 % marks. Aate9580StopVenueReadTest.

**9587 addition.** R103: the running window is the coin's own: 4x the median gap between its last observed marks, 15 s at least, 120 s at most, 45 s until three gaps exist (`MarkCadence9587`). A pool coin marked every 15-16 s stays the per-coin exit's; a silent coin is still released. Owner 17 Dec: "Stops cutting coins that then ran"; "we need to allow pins to be held long term".

**9606 addition.** A later mark of the same position 5 points or more below the mark the breach was first asked on fires the stop without waiting out the unread hold (`StopMarkConfirm8418.fallsThrough9606`); a wick comes back, a deeper later mark has not. The lines above are unchanged, a refuting venue read still holds the stop, and BEAT's two-point move still waits. Owner 17 Dec: "build the peak guard and stop landing fix,and anything else that will be additive". CIA (HkkuEc, 9605 live): stop asked 6.6 s after the buy, held 4.7 s, -25 % stop realised -42.8 %; its mark at each ask is not in the report.

## R166. Heap pressure is judged on the level a collection leaves

`MemoryGuard7977` judges pressure, trims and trim outcomes on the lowest used-heap sample of the last 20 s (`HeapFloor9588`, one sample a second), not on one instantaneous reading. An instantaneous reading at 97 % of the limit or over stands as it is, as does any reading before five samples exist; a failed allocation still trims at once. The report prints both figures. Owner 17 Dec: "now fix the memory churn". 17 Dec 02:43: heap read 84 % with 103 MB in the census and a 38 MB floor; 4 hard trims and 1,867 held fast-lane runs followed.

## R167. An early re-look reads the coin before it carries a record

A followed coin that steps 1.25x to under 3x from its last early look inside 15 minutes of its first qualification gets one ordinary pass (`SurvivorFollow9582.earlyStep9589`). It carries market evidence from that step only when its own readings match at that pass: the step fired in the last 60 s, observed top holders above 0 and at most 19 %, pool $15,300 or more (`EarlyReLook9589`). A missing or failing reading carries nothing. The step never opens a shadow buy, never moves the doubling rule's last look or limit, and the module sends no order; every later gate decides as for any coin. Owner 17 Dec: "it cant buy blind"; "live buys from the first build, go build it". Evidence, coin by coin: the 26 coins in the data map section (17 ran, 4 green, 2 flat, 3 trash: J78GJRKq -33.9, AU54v1Ku -23.1, 8ZXBsNbc -16.1). Aate9589EarlyReLookTest.

## R168. A missing or misdated reading is not evidence, and a cost multiple is not a veto

An unread lifecycle stage is counted and never returned as an entry refusal. A coin's hour move is used only when the hour move's own clock is fresh; otherwise it is unknown. The entry-economics bar is the coin's own modelled move covering its own itemised round trip (margin 1.0), not a fixed multiple of the cost estimate (S11). A move under its own cost is still refused; unknown move or cost never clears; execution controls are unchanged. Owner 17 Dec: "it still blocks trades on slippage and bot costs"; "it needs to look at each coin and token on its own merits and metrics". Evidence: 17 Dec report (18 unread-stage refusals incl. 63hc4n3M at 3 s old; 722 falling-hour defers; EXECUTION_ECONOMICS_8136 36 in samples, 20 model picks). Aate9590OwnReadingsTest.

## R169. A stale curve reading is not the coin's liquidity

When the lane liquidity floor would refuse an ungraduated pump.fun coin and its curve reading is absent or older than 30 s, the verdict is the unhydrated wait, not a below-floor refusal. The exit-safe curve exemption is checked first; a fresh reading under the floor still refuses; graduated and off-pump coins are unchanged. Owner 17 Dec: "blocking trades due to badly written/misfired data". Evidence: 17 Dec audit; a quarter of the 129 4x runners read $2 or less against the $500 floor on 5.0.9568. Aate9591StaleCurveReadTest.

## R170. A stale buy decision is not a failed coin

A BUY ended by `DecisionWindow9145` (decision older than 30 s, or price outside the 2 % band) clears its lease with no backoff and no failure counted, at most three times a minute per coin; the coin is decided again on its current price by every gate. Nothing is sent on the old decision. Every other ending keeps its backoff. Owner 17 Dec: late buys to be fixed by "watching the coin or a relook or a combo". Evidence: 14 of the last 16 failed buys on 5.0.9568 ended at this door or its neighbours; backoff 5/15/45/300 s. Aate9592StaleDecisionTest.

## R171. The next win tries to cover the last loss

The bot's last automatic LIVE losing close is a debt in SOL (`LossRecovery9593`); a newer loss replaces it, a winning close pays it down, a manual close does not move it. On the next LIVE position, once its net return has peaked clear of the level that repays the debt on its own cost (by 3 points or a quarter of the level), the profit lock's floor candidate is not below that level. Floor only: no size, order, stop, rung or gate change, no cap on a win, and no level above 40 % of cost. Owner 17 Dec: "I want a mechanism that tries to cover the last bot's loss by the bot's next win if possible." Aate9593LossRecoveryTest.

## R172. A followed coin stays in scope

When probation or the watchlist is full, the row dropped is the oldest one `SurvivorFollow9582` is not still following (lane-qualified, printed or first qualified inside 30 min). All rows followed: the oldest goes; both limits are unchanged; a held coin is never dropped. Owner 17 Dec: "coins that automatically qualify for a potential relook should go to the probation lane on the watchlist so they remain in scope". Aate9595FollowedStaysInScopeTest.

## R173. The early desk asks for a pass and counts coins by target

`EarlyDesk9600` hears each early engine's signal per coin (run tape, base break, early buyer, runner hunter, follow-list step and doubling, signal tape). Two different engines on one coin inside 180 s ask for one ordinary full pass, at most 10 a minute and once a coin; every lane, cheat-sheet band, safety check, admission and the final gate decide. A pair that needs the early-buyer book asks for nothing: that book stays shadow under R148 until the owner says yes (5.0.9601). The desk buys, sizes, refuses and exits nothing. Its ledger counts coins by the target their own live prints reached (+25 %, +75 %, +800 %) inside four hours before a print 15 % under the first live print that traded after the signal; it prints no mean and a count is not a booked result. Owner 17 Dec: "we have to build an early signal engine, tied to the cheat sheets, signal engines, llm and runner engines"; "its not on averages!!!! it has minimum profit targets". Aate9600EarlyDeskTest.

## R174. The coin's whole life times the buy

The stage read measures a coin against its own life peak, not its last 24 prices: the coin's own executed trades on the chain's clock, kept in its record (`CoinRecord9909`, folded in Rust) and seeded once from the stored executed tape (`CoinLifeTape9603`); since 5.0.9909 (R603) no USD mark, stored price row or phone-clock stamp is read. A peak needs trades in two different 5 s slots, so one trade or one burst sets none. A coin at 0.60 or less of that peak with the peak 10 or more minutes old, or under 0.85 of a peak 60 or more minutes old, is staged `PAST_PEAK` ahead of every 24-price stage (`CoinLife9603.pastPeak9603`). A LIVE buy of a `PAST_PEAK` coin is refused at step 1 of the single admission (`LIFE_SPENT_9603`), straight after hard safety and before every wait override; `DIP_HUNTER` on a confirmed reclaim is the one lane that buys it, and the coin is an ordinary candidate again when it trades back above the band. A coin 10 or more minutes old whose tape has not been read waits once, at most 5 s (`LIFE_LOOKUP_9603`), then goes on what is known. No advisory list, pick, fire, rank, launch edge or mirror passes either reason, and no record retires them. Paper is not refused: it keeps the stage's record. The report grades each refused coin by what it did next (COIN LIFE section), and each LIVE BUY row prints its decision, call, quote and fill price and the door that admitted it. Owner 17 Dec: "this is another stupid fucking regression. it has the ability to read the tokens way fucking better than that and has bought at the right time in the token life cycles successfully before". Evidence, the bot's own live buys in the 17 Dec 19:38 report (5.0.9601), share of the coin's own peak before the buy and that peak's age: DMR 0.32, 10 h 39 min, -3.7 %; TwEp1d 0.44, 3 h 45 min, -13.4 %; BCP7KB 0.80, 3 h 22 min, -16.0 %; 7JmUG1 0.58, 99 min, -21.4 %; jHT5o1 0.58, 50 min, -15.1 %; EQ4DWJ 0.42, 40 min, -1.5 %; BRZ5ae 0.34, 27 min, -9.3 %. No buy inside either band won; every winner was bought at 0.83 or more of its peak (DCzzug 0.83, +43.3 %). Aate9603CoinLifeTest.

## R175. Every live sell row shows its prices, and a slow buy names its waits

Each LIVE SELL row of the report prints the entry price of the position it sold from, the mark the sell was called at and the gap between them, with that position's SOL cost, proceeds and fees (`ExecTrace9087.sellPrice9604`); with R174's buy row this shows, per trade, whether a loss came from the fill, from the mark the stop read, or from costs. A buy's path names the end of its local pump build and of its sell-back proof, and the trade read's full ladder is timed (`TradeRead9258` `ladder9604`). These are records: none of them admits, refuses, delays or sizes a trade. Owner, 17 December: "everything it buys is immediately into a loss"; "I want it all fixed and on main". DATA_MAP: 5.0.9604.

## R176. A coin falling from a fresh top on a selling tape waits

Owner, 17 December: "nearly everything it buys has just pumped, is at peak or is flat"; "build the peak guard and stop landing fix,and anything else that will be additive".

A LIVE buy waits while the coin is under 0.90 of its own corroborated life peak, that peak is 20 s or more old, and its own executed prints of the last minute are 60 % or more sells by SOL over 6 or more prints read inside 30 s (`CoinLife9603.fadingFromFreshTop9606`). Both readings are the coin's own and current; a missing, thin or failed read is unknown and refuses nothing. The refusal is `LIFE_SPENT_9603_FRESH_TOP_FADING_9606` at step 1 of the single admission, covered by every list that covers R174, re-read every pass and graded coin by coin in the COIN LIFE section. A coin at its own high is not refused by this rule. DIP_HUNTER is exempt; paper is not refused.

Evidence: ON1 (ygUTcDWE, 17 Dec, 9605 live) bought at 0.56 of a peak 3.4 minutes old with its tape 6.83 SOL buys against 27.16 SOL sells, -27.0 % in 19 s. Counter-case kept: 23FGSW at x2.82, at its high, on its way to x111. Aate9606FreshTopAndStopFallTest.

## R177. Every live buy reads the coin's own chart first, and the price rows read the saved trades

Owner, 18 December 00:38: "I cant keep buying highs dude"; "all lanes should be trying to buy into a green chart as a priority! what its doing currently makes no fucking sense at all"; 02:34, on build 5.0.9607: "its blocking everything"; 02:35: "it pulls the full token history when it draws the data per m8nt. tbetes no excuse". (00:35: "bro i need it to make fucking money".)

Green chart, one definition for every lane (`ChartDirection9607`), read from the coin's own trade history (the lanes' tape `TradeTape8100`, which the live trade streams write and `HeliusCurveTape8354.hydrate9257` fills with the coin's stored prints): GREEN is up 1 % or more against the price 60 s ago and not below the price 5 minutes ago; RED is down 1 % or more against both; anything else is MIXED; no reference price is UNREAD. The current price is the newest trade; a coin younger than a window is read against its first trade (3 s old or more). The bot's polled candles are read only when the tape has fewer than two prints of the coin or none in the last 60 s.

Priority: a pass of the bot takes watched coins whose tape reads GREEN ahead of its other tiers, up to half the pass (`BotService.selectOrderedMintsForCycle`), and Core takes a GREEN coin no specialist qualified on (R178).

Wait: a LIVE buy waits at step 1 of the single admission (`CHART_NOT_GREEN_9607`) only on a real read (from the tape, 3 or more prints, the newest within 60 s): while that read is RED, and while the coin is at 0.97 or more of its own high without being GREEN, unless its chart cleared within the last 15 s. A missing chart, a polled-only chart and a two-print chart never make a buy wait. The wait is binding for a lane's own buy (`LaneAuthority8577`), hard in `PaperMirror8757`, never ranked past, and stops a model pick. It does not stop an armed launch fire or a launch door pass (R20). No lane is exempt; paper is not held. Not a learned door: it changes with a backtest and the owner's word.

Each LIVE BUY and SELL row (R174, R175) reads the saved buy and sell events first (`EconomicEventSchema6464`), so a restart cannot blank a closed trade's entry, cost, proceeds or fees; a sale with no saved buy prints `entry=?`. Each SELL row also prints the entry its stop measured against, read at the sell call (`stopBasis9607`), and each BUY row prints the chart read of its admission (`chart9607`). These rows are records: they admit, refuse and size nothing.

Changed in 5.0.9609 (his 18 Dec 02:33 report on 5.0.9607: 630 s up, no buy). Before: the read took the bot's polled marks only; a buy waited while RED, while it had no chart in the first 30 s, and at 0.97+ of its high unless GREEN; the wait also stopped armed launch fires. After: as above. Coins that show why: CT1ZRn refused NO_CHART_YET with 32 trades on its tape (x7.08 at 15 s, x12.0 at 30 s); 4kFXFn +116.6 % and CdsnnU +96.6 % since their NO_CHART_YET wait; 8hc8um +156.1 % since a `60s=+0.0%` polled read at its high; Ownix81 refused at 22 s old; Cq7vDL +64.5 % since a RED read on two polled marks; 95 + 9 launch fires stopped; 24 admitted buys taken back by the second read. Coins the 9607 rule refused that fell: 71MLU8 -42.1 %, H3wbaX -62.9 %, 6w6F53 -88.7 %. DATA_MAP: 5.0.9609.

Evidence, coin by coin (17 and 18 Dec live): bought below the previous bar, 7JmUG1 -21.4 %, jHT5o1 -15.1 %, ALTSZN -9.6 %, 4nudep -8.9 %, 63hc4n -3.7 %, 85cQsF -3.5 %, EQ4DWJ -1.5 %; flat at the high, 62d38G -10.6 %, HfMbPy -0.8 %; counter-cases kept, bought rising, DCzzug +43.3 %, APKu58 +25.8 %, 8i51XN +13.7 %, 7Z1rLv +11.2 %, 3HKKrX +6.8 %, DUeoVq +5.0 %. Bought with no chart and no longer held by this rule: Pablo -21.3 %, 4ABYVs -18.5 %, HMTwjQ -18.1 %, DuQSvq -12.2 %, NLDbMm -0.8 %. Modelled from the reports' bars and rows, not replayed. Aate9607GreenChartAndSavedRowsTest, Aate9609ChartReadsTheTradeHistoryTest. DATA_MAP: 5.0.9607, 5.0.9609.

## R178. Core buys a green chart
Owner, 18 December 00:38: "core should be hitting anything moving in a green direction"; "all lanes should be trying to buy into a green chart as a priority"; 01:25: "all the token data shows that we should be making real profits when grading on a token by token basis"; 01:42: "go wider".
Core qualifies a coin natively when the coin's own chart reads GREEN by the R177 definition (`ChartDirection9607`: up 1 % or more against the price 60 s ago and not below the price 5 minutes ago, read from the coin's own trade history since 5.0.9609), no specialist lane qualified on the coin, its pool is read and safety has not blocked it (`ChartDirection9607.coreGreen9608`, reason `CORE_GREEN_CHART_9608`, setup `GREEN_CHART_9608`). That ground can own the cycle as the ensemble ground does. Core's two older grounds stay. A red, mixed or unread chart never qualifies a coin for Core on the chart alone. Every door of the single admission still judges the pick (safety, costs, R151, R177).
Evidence, coin by coin (18 Dec 00:33 report, tape moves, not banked results): refused by Core's own bar and then rising, BKSdZS (x1.23 at the decision, x8.23 two minutes later), 8LdbxW (x2.21, then x19.9), CwvNak (x1.16, then x4.49), GkR2DA (x1.11, then x3.55), GxLp1h (x1.82, then x6.6); refused while falling and not taken by this rule either, AGAV8Y, H954NG, HAPPYFET, 6DWPca, $HEEHEE$. Risk on record: live buys on a rising chart on 17 and 18 Dec, 6 won and 15 lost.

## R179. The off-pump pocket buys

Owner, 18 December: "because there are hundreds of tokens a day that run on pumpfun hundreds dude!!! we've build ways to trade all of them"; "use the actual full fucking memetrader to back test trades"; "we have to work with the trading data not against it"; "they can fall 15% dude".

Changed in 5.0.9726: such a coin is now only recorded and is judged like any other, because 38 of 39 sampled coins in the band had their pools emptied. What follows is the rule as it stood from 5.0.9612. A LIVE coin that is not a pump.fun mint, with market cap $10k to under $30k and pool $15k to under $50k, with a fresh price and every critical fact read, is admitted (`OFF_PUMP_POCKET_9612`) ahead of the economics, data and edge steps of the single admission. Safety including the LP lock, structure, R174, R176 and R177 stand first and are unchanged, as are route, sellability, depth, wallet, position-risk, maximum execution slippage, sizing and exits. The lane's uncut move is carried when the spent-move cut zeroed it. Evidence: Owner's hours export (aate_hours_9597, 76.7 h, 5,027 coins with a one-hour outcome), first decision per coin, graded on that coin's own readings: a coin that is not a pump.fun mint, with market cap $10k to under $30k and pool $15k to under $50k, was 69 coins; 43 reached +25 % (62 %), 15 reached +100 %, 3 reached +800 %, 6 fell 50 % without reaching +25 % (9 %), 46 were up at one hour, and the share reaching +25 % was above the day's base on every day (per day coins/reached: 10/5, 20/15, 35/21, 4/2). The same band on pump.fun mints: 25 % reached +25 % and 35 % died. Base across all coins: 18 % reach +25 %, 24 % die. Aate9612OffPumpPocketTest.

## R180. A path-aware grade and one pocket signal

Owner, 18 December: "the grading tools are wrong, so is the trade calculator. i keep saying theres a heap of wrong things and im ignored"; "use the actual full fucking memetrader to back test trades"; "build an advanced data tool inside the existing code using already existing components that csn accurately identify this pocket of coins, the right time to enter the coin , generate a reliable buy signal , a clean signal to the fdg to check before buy and a fully simulated back tested code that runs at 50% or better win rate with positive ev"; "you need to be smarter and look deeper on pumpfun".

A coin's window is graded with its peak and low as well as its endpoint, uncapped, with both orders of the peak and low bounded (PathGrade9613); the frozen receipt stays beside it and no golden result moves. The off-pump pocket (R179) is one pure per-coin signal (PocketSignal9613) carried in the admission trace and counted by the final decision gate; it adds no veto and changes no stop, size, exit or order authority. A pocket is accepted only if tools/pocket_backtest.py shows pessimistic win of at least 50 % with positive EV overall and on every day of at least five coins. Evidence: Grader. FrozenEdgeTarget9043.compute grades the endpoint of the one-hour window (pathKind SAMPLED_ENDPOINT_ONLY), floors a coin at the stop whether or not the path touched it, and caps a win at +400 %. On the 16-17 Dec edge rows (2,360 coins), 72 of the 163 coins that ran +100 % carry a label at or below zero, the 14 coins that ran +800 % carry a median label of +400 %, 11 labels sit on the cap while 26 coins peaked above +400 %, and the whole population reads win 14 % / EV -15.2 % on the frozen label against 16 % / -2.7 % path-aware (pessimistic). Signal data. In the 16,582 edge rows seven decision inputs are zero on every row (secondWave, namedBuyers30m, ladderProven, devRugger, expert, beta, hlReclaim), llmP is absent on every row, volatility, holderVel, volAccel and solChg1h are absent on 80-89 %, liquidity exceeds market cap on 800 rows, the price is at its own peak on 25 %, and the age is zero or negative on 3 %. The writers exist (LearnerColumns8798, LanePlaybook7907); whether each is rarely true or never wired is not established, and devKnownRugger reads false when the creator is unknown. Not fixed in this build. Pocket. On the union of both hours exports (5,781 coins, four days), first one-hour decision per coin, path-aware: off-pump, cap $10k to under $30k, pool $15k to under $50k: 72 coins, pessimistic win 62 % (optimistic 72 %), EV +41.3 % (optimistic +45.2 %), 14 ran +100 %, 3 ran +800 %, 17 touched the 15 % stop; per day 59 %, 63 %, 66 %, 50 % win, every day positive EV; 3 more coins in the same band are stale-reference and are listed, not counted. tools/pocket_backtest.py reproduces this and fails the gate for pump.fun mints (3,894 coins graded, win 12 % pessimistic, EV -3.8 %; 238 stale-reference coins listed, not counted). Pump.fun, looked at deeper. 32 of the 49 coins that ran +800 % are pump.fun mints. On the edge rows 11 pump.fun coins ran +800 % in a window (0.7 % of 1,686), their readings at that look were ordinary (cap $2.4k-$15k, pool under $6k, age under 5 minutes), 5 of the 11 and 14 of 18 that ran +300 % to +800 % touched the 15 % stop inside the same hour, and a search of 361 readings and their pairs found no rule at 50 % wins with positive EV on the second day; the best positive-EV leads were 20-30 % win, +3 to +9 % EV, 15 to 75 coins. Buying every fresh pump.fun launch with a 15 % stop, half at +50 % and the rest trailing grades between -3 % and +5 % EV depending on the unrecorded order of the low and the peak; wider stops grade worse. The exports record the window's endpoint, peak and low, not the path, so the order, and therefore a real pump.fun entry-timing backtest, cannot be settled from them. Aate9613PocketSignalAndGradeTest, tools/test_pocket_backtest.py.


## R181. Grade per token; a stale reference is listed, not counted

Owner, 18 December: "bullshit. per fucking token."; "lock it in the rukes"; "the grading tools are wrong, so is the trade calculator"; "you need to be smarter and look deeper on pumpfun".

Every grade, pocket test and backtest is stated per token: each coin is listed with its own readings, its own window and its own grade, and a group rate is only a summary of that list and never accepts or refuses a coin or a coin class. A window whose low sits above the decision price, or whose decision cap was never read, has a stale or unread reference price; it is listed and is never counted as a win or a runner. A conclusion drawn from a group rate (for example that a coin class has no entry rule) is not a finding until the per-token record supports it. Evidence: Per token, from the hours exports (four days): of the 33 pump.fun coins that ran +800 % inside a one-hour window, a lane natively said NATIVE_READY at some look on 25 and on about 20 at the first look (for example 3Fss1H1M51yd, 9SSH6JPimGSG, 2e7K6UZ1nqWw, HRcYfjVCk4pV, jHT5o1s9yMBg), so the lanes already find them and they are lost after the lane's yes. Per token, the grade itself is also wrong for a class of rows: 73 coins (54 pump.fun) have a first decision row whose window low sits above the decision price, or whose decision cap was never read (9SSH6JPimGSG decided at a $3,863 cap and never traded within +2,814 % of it; 3HFzHSxaGQKC, AWuqdcuJYKy1, 2mQGg1PANyFh, 8nVNRa6kuadi likewise), so their +800 % is measured from a stale or unread price; 238 pump.fun coins in the 3,894 graded are of this kind. A group rate drew a pump.fun conclusion (no entry rule) that the per-token record does not support: that conclusion is withdrawn. Aate9613PocketSignalAndGradeTest, tools/test_pocket_backtest.py.

## R182. Every refusal rule is tested per token; no coin is dropped, the coins that ran are named

Owner, 18 December: "you keep excluding lanes best trades and grading on averages. ive banned you from doing that"; "literally one 500x trade would literally change everything"; "psper which is meant to basically mirror live is killing it nearly 50% winrate...."

Every rule that refuses or cuts a coin is tested per token against the same lane's own admitted coins (tools/rule_backtest.py on the hours exports) before it is loosened or tightened. The test never drops a coin, least of all the best one: every refused coin that ran at least +100 % is named with its own peak, low and managed grade, a rule that blocked a coin that ran +800 % is read first, and no win rate, daily mean or group average accepts or refuses a rule on its own. A coin whose window low never went below its decision price could not have been stopped, and that is stated beside it. Stale-reference coins are listed and left out. A refusal without a control group (a gate that is not a lane verdict) is not tested by this tool and is not changed on this evidence.

Earlier owner instruction: Owner, 18 December: "test those rules too. test all of them"; "so we have multiple on board data interpretation and supply issues as well. this is why I wanted an audit. your just brushing around issues"; "bullshit. per fucking token."

Evidence: Per token, from the hours exports (four days, 32,090 coin-lane-rule rows, first 1 h look of each coin): 36 lane refusal rules have at least 30 refused coins and a lane control. The same few coins that ran are blocked by many rules at once: 2e7K6UZ1nqWw (+2,038 %, low -7 %, managed +1,041) by QUALITY and BLUECHIP NATIVE_MCAP_TOO_LOW, SHITCOIN NATIVE_THRESHOLD_FAIL_SCORE, CORE NATIVE_CORE_YIELD_CLEAR_SPECIALIST, PROJECT_SNIPER NATIVE_SNIPER_TERMINAL and EXPRESS NATIVE_NO_CONTINUATION; 9m9k5ScL5jCY (+2,216 %, low 0 %, managed +1,124) by QUALITY and BLUECHIP NATIVE_MCAP_TOO_LOW, PROJECT_SNIPER NATIVE_SNIPER_TERMINAL and MOONSHOT NATIVE_SCORE; 2dDEL7xREjRq (+4,445 %, low 0 %, managed +2,242) by CORE NATIVE_CORE_YIELD_CLEAR_SPECIALIST; 3Fss1H1M51yd (+2,951 %, low 0 %, managed +575) by QUALITY and BLUECHIP NATIVE_MCAP_TOO_LOW. Of the 201 coins QUALITY NATIVE_MCAP_TOO_LOW blocked that ran at least +100 %, the first six carry managed grades +575, +1,124, -18, -20, +1,041 and +910. A test that required a positive daily mean, or removed a rule's best coin, would have hidden these coins (the 5.0.9615 tester did both and is replaced). In the phone report 5.0.9609 TUNING section, paper closes filed by what live decided: EXPRESS LIVE_REFUSE:EXECUTION_ECONOMICS_8136 n=274, 14 % win, 4 closes at +100 % or more, mean +16.6 %, +4.556 SOL on paper, the one live gate in that table whose refusals paid; CORE LIVE_REFUSE:LIVE_SETUP_LOSES_8714 n=6, 83 % win, +32.4 %. Paper in that report is not at 50 % on the meme lanes (6 to 17 % win in most rows); the crypto paper records read 43 % (CRYPTO_ALT 111 of 260 decided) and 47 % (CRYPTO_SPOT 34 of 72), both with a negative mean. No lane rule is loosened by this build.

## R183. A Sender tip buys no extra path

Owner, 18 December: "I need actual tangible improvements to trade quality, whete in the life cycle the tokens buy and actual profit capture on trades"; "do all 5 now please. push to main. it has to show real improvement mate so the changes have to be tested and proved functional".

Every Helius Sender envelope (`/fast?swqos_only=true`) carries the requested tip clamped to 5,000 to 25,000 lamports (`TradeCost9618.senderTip9618`): Helius documents one SWQOS path for any tip up to 0.001 SOL, and SB's buy and stop sale each paid 0.0002 SOL on a 0.0103 SOL swap. 5.0.9620 withdrew 5.0.9618's half-peak green floor under +20 %: a retained manual MOONSHOT winner (+12.5, +1.6, ... +80.8) would have been sold whole at +1.6 (DATA_MAP 5.0.9620). Evidence, trade by trade: DATA_MAP 5.0.9618 (ByMS9y2nee85 +16.7 % peak sold +0.0 %, now +8.3 % on its own path; no riding exit worse). Rollback: a Sender leg's land rate under 5.0.9617's, or send->confirmed p50 over 2.5 s. Aate9618TradeCostTest.

## R184. A coin an early engine just named is bought on its own readings

Owner, 18 December: "you have to fucking fix this!!! theres more than enough data in the chat history"; "I made the 15% stop fluid dude wtf!!!!! alot of coins drop more than 15% then run"; "no aggregate data thats a hard chat rule".

A LIVE coin an early desk engine named in the last 30 s, that a lane natively qualified, too young for the move model (history unavailable, or a hot launch), with a fresh price, every critical fact read and no safety, structure, life-spent, fresh-top or chart wait against it, is admitted as `EARLY_DESK_FIRST_9619`; its trip is recorded and never refuses it by itself (S11), through lane authority, the final-size re-quote and the send; the send keeps the 2 % band and the chase cap. No pooled record and no fixed stop decides it. The early desk stamps a 15 % dip and keeps following the coin (R173 revised). The spent-move cut is unchanged. Evidence, coin by coin: DATA_MAP 5.0.9619. Aate9619EarlyDeskLiveTest, Aate9600EarlyDeskTest.


## R185. A setup is governed by its own record, not by other setups' losses in its lane

Owner, 18 December: "the Cortex is showing marked improvement as far as trade identif8cation but we still reject the best trades the bot finds"; "im not giving you data the code itself needs to be fixed"; "no aggregate data thats a hard chat rule".

A setup's live authority (`Cortex7885.setupRealisedCap8291`) and its governed label record (`LanePlaybook7907.laneRealised8295` into `LaneRealisedGovernor8295.govern8295`, the runner tail) read only that setup's own labels and its own live closes. The lane's live closes under other setups no longer cap its authority, cut its n under the 30-label proof, or refute its runner tail. The setup's own live losses still govern it from the first losing close. The lane-realised admission refusal (8325) and the lane shut with its probe (8329/8424) are unchanged. Evidence, setup by setup: DATA_MAP 5.0.9621. Aate9621OwnSetupAuthorityTest.


## R186. One report save at a time, at background priority

Owner, 18 December 18:33: "thats done fuck all if anything its worse. disappointed mate".

The complete-report save (`ReportCopyDialog8198.saveToDownloads8381`) runs one at a time and at Android background priority; every file it writes is kept. The report shows `reportSave9622[...]`. Evidence: DATA_MAP 5.0.9622. Aate9622ReportSaveTest.


## R187. An admitted LIVE ticket is not re-decided at the send

Owner, 18 December 18:45: "it needs a trading pathway clean up. tools much stacked on tokens to get to a buy"; asked which part first: "All four in one build"; pinned vetoes: "Yes, with a replay".

A LIVE ticket carrying CandidateAdmission8136's admission proof is not observed-only by the style router or the MOONSHOT arbiter (their verdict is the advisory shape), and the send judges its move, not its trip (`BuyPath9623.sendMove9623`: chase cap, exhausted rally, a move that used the whole expected move). The 2 % band, slippage, route, quote and wallet bind; un-admitted tickets are unchanged. Each coin this sends that the old rules refused is kept in `buyPath9623[...]`. Evidence: DATA_MAP 5.0.9623. Aate9623BuyPathTest.

## R180. Every live buy sits inside its lane's market-cap zone

Owner, 18 December 2026 Brisbane (quoted in the 9627 DATA_MAP entry). Executor.liveBuy refuses an unread cap, a pump.fun mint under $10k, and a cap outside the lane's own zone; no pick, pocket or mandate answers it.

## R188. One zone door and one depth per coin

Owner, 18 December 2026 Brisbane (quoted in the 9628 DATA_MAP entry). A live pump.fun coin under $10k is refused once before any lane and woken on the print that crosses $10k; a yield names only a lane whose zone holds the coin; an active curve's depth is the curve; a pool's depth is its real vault SOL. Evidence: Aate9628OneCheckPerCoinTest.

## R189. A seen peak is locked even without the verified SOL view

Owner, 19 December 2026 (quoted in the 9633 DATA_MAP entry). A live green floor never disarms because the verified profit view is missing: it falls back to the confirmed peak and a fresh held mark. Evidence: Aate9633ProfitLockFallbackTest.


## R190. The stake follows the setup's own live record

Owner, 19 December 2026 (quoted in the 9636 DATA_MAP entry). The coin's selected setup re-sizes its live stake from its realised live closes: x0.35..x3, growth only on a positive 95 % lower bound after costs, inside the risk size and above the sealed minimum. Never a buy decision. Evidence: Aate9636SelfImproveTest.

## R191. An exit that proves itself walk-forward runs live

Owner, 19 December 2026 (quoted in the 9636 DATA_MAP entry). A simple shadow exit arm replaces CoinExit9452 only after it beats it on later, unseen coins (paired lower bound above zero, positive after costs) and is demoted when it stops leading. Evidence: Aate9636SelfImproveTest.

**Amended in 5.0.9880 under R280.** The owner's later prohibition on pooled decisions supersedes automatic promotion under R191. Walk-forward results remain visible only in research. A saved winner cannot take over the live stop, green exit or ladder. R103 keeps the coin stop and doctrine split, with the newer direct observation of that mint taking precedence over an older listed price. A stream heartbeat alone cannot replace a current listed mark. R270 retains the green hold while signed, timed buyers are present at decision time, buys reach 55% of both transactions and SOL, and the higher low holds. The verified lock releases when a known entry fee consumes the profit. Under R280 the pooled sliding verdict cannot change ownership or the runner clamp. The lot's existing style, risk controls and ratchet stay in force.

## R160. One liquidity answer before the final gate, and it reads the curve

Owner, 14 December 2026: "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over". Two liquidity bars ran before the final gate with no curve reading, against R39 and R71: BotService's own $1,500 floor (lane candidate builder and chart-buy shortcut) and FatalRiskChecker's $250 "collapsed" bar. Both now ask one owner beside the curve rule (LaneAgeLiquidityTruth8140.preFdgThinPool9576, IntakeUnknownTruth8418.v3CollapseRefuses9576): a pool under the bar is refused as before; a coin on an active, not-graduated pump.fun curve that activeCurveExitSafe8319 calls exit-safe is judged by its curve. BotService and FatalRiskChecker keep no liquidity number of their own. See the 9576 DATA_MAP entry.

## R158. Every feed fact is the coin's own, dated by its own chain clock, and never dropped silently

Owner, 14 December Brisbane: "got more? what else is broken? you barely looked", "we have to lift everything" and "nithing gets updated in full just passed over".

A heard or restored pump.fun create dates the coin's birth and is stored as proven (R122). A print stamped up to 5 s ahead of its arrival takes its arrival time; further ahead it is refused and counted, never silently. REST backfill never enters the live consumers. A paired curve print that agrees with its own live curve is admitted, and a print quoted in a pump.fun coin is priced from that coin's own fresh print or kept until it can be, never dropped. A stream slot goes to the lowest-ranked coin below the asker (held, graduated under decision, curve under decision, promoted launch, discovery). Every RugCheck caller goes through one door that shares one answer per coin and honours Retry-After. A truePath row with no path names its cause and venue. The vault follow paces a coin from its latest decision. Evidence: Aate9572FeedFaultsTest; the 22:01 9511 and 23:49 9514 captures.

## R147. The chart library's path read is shadow and coin by coin

Owner, 14 December 2026: "Start all four" (the pattern matcher among them); "you keep working on aggregate data which ive banned you from"; "the average needs to sit at 25%-200%! no exceptions". The chart library reads each new coin from its first seconds against named coins whose hour was already over at that second, never against itself, and prints one row per coin with what that coin then made under each give-back. On the 120 fetched coins the read cleared its bar on 31: 13 made money, 18 lost, so it is not proven. It admits, sizes and exits nothing until its forward rows clear the bar coin by coin and the owner says yes. See the 9575 DATA_MAP entry.

## R164. The launch replay starts on the bot's loop

Owner, 14 December 2026: "its still full of badly built code built on misinterpreted and old logic. nithing gets updated in full just passed over". The launch replay (LaunchReplay8744) is started by the bot's own loop every cycle a pass is due, and by the report through the same function; it is never started only by opening the report. A due pass is held while memory pressure is HARD or CRITICAL, and a pass that found no SOL price is due again a minute later. Measured before the fix: five saved reports of 14 and 15 December each read `launchReplay8744[not-run`. Because a pass also refreshes the proofs the launch sniper and the launch-age head read, the owner was asked, 17 December 2026 01:20 Brisbane: "Merge it". Tests: Aate9581ReplayStartsItselfTest. DATA_MAP: "The launch replay starts on the bot's loop, not only when the report is opened (9581)".

## R162. The growth ladder: $25 to $1,000,000 in 16 rungs, live size earned by the account's own closes

Owner, 14 December 2026 Brisbane: "give me something specifically around the $25 starting balance to $1,000,000 target", then "start it but actually make it work!!!! no aggregate data bullshit". The goal is 16 doubling rungs from $25. The live stake for a coin is the sealed executable minimum plus the share of the risk authority's size the account has earned back by its own closes: nothing at the start or after a halving, all of it after one doubling by trades. A deposit earns nothing. A drop shrinks the stake by the share of a rung lost and the bot keeps trading. On an active pump.fun curve the lift is cut so the curve holds 4x this coin's stake. The ladder reads this account's closes and this coin; it reads no lane record and no average over coins. It never lifts a stake above the risk authority's size and never cuts one under the executable minimum. Safety, the stop, every exit and every live-money door are unchanged. See the 9578 DATA_MAP entry.

Superseded live, 5.0.9713. Owner, 24 December 2026: "any rules that dont make sense change." The ladder's tracker, rung rows and stake calculation stay, but the stake is reported beside the lot and no longer sets the order size: held at the sealed minimum while the account's own closes are net negative it overrode R142 (the lane's learnt stake) and R190 (the setup's own stake), so wins could not be sized above losses. See the 9713 DATA_MAP entry.

## R157. The hunter's coins are read row by row

Owner, 14 December Brisbane: “because you keep working on aggregate data which ive banned you from”; 12 December: start from the coins that ran, coin by coin, then test those signals on the coins that did not run, trade by trade.

Every coin the runner hunter grades leaves its own row (`HunterCoins9570`): its 15 s chain facts, creator history, ticker origin, 35 SOL time, the hunter's score and pick, and two trades on its own bars at live costs. The report prints the row beside every runner and in its own section, with totals only as counts of rows. A trade on a coin that went quiet is booked at its last print only when the curve's own reserves prove it stood there (`CurveContinuity8859.quietThrough9570`); an unproven or broken quiet end is printed as such and never booked. The rows decide nothing: no buy, refusal, size or exit reads them.

**Pick rows (9570).** Every hunter pick, on time or late, and every shadow fire is its own row in "HUNTER PICKS, ONE ROW EACH": full mint, its bar's close on the chain clock, when it was scored, the lag and the learned allowance it was held to, score and cut, cap and price, and what became of it (NOT_SENT_LATE, NOT_SENT, SENT with the pipeline's own trace, or LANDED). The 9460 pick-lag line counts those rows; its unnamed histogram and counter are gone. Reason: the 23:49 Brisbane report on 14 December counted 19 picks and 18 late and named none.

**9570 change.** R55 amended: a shadow cell needs an average per trade of at least 25 % after live costs before it fires a live pick (`HunterShadow9375.LIVE_FIRE_MIN_AVG_PCT_9570`). The 22:01 report on 14 December showed six W+1 cells armed at +3.1 % to +5.9 % averages over every coin the hunter graded, the kind of read the owner has banned, and those cells could fire live under the old proof. The shadow book still grades every cell; nothing is removed. The report prints no shadow-fire coin by name, so the named coins for this change come from the R157 rows on the next capture.

## R195. An optional flow or stage read does not park a coin

Owner, 24 December 2026: "the data in complete defer ... this shouldn't exist ... fix it". A flow or stage read the bot cannot observe is optional for every coin whose price is fresh and whose critical facts (price, liquidity, route, sellability, cost, wallet, move) are all read. Such a coin is not deferred as DATA_INCOMPLETE_DEFER_8136; it carries on to the remaining gates and the read is recorded. A missing or stale critical fact still defers. R130 holds: this authorises no larger stake and no order of its own.

**9716: R195 is withdrawn.** The data-incomplete wait is back exactly as in 5.0.9714. The branch R195 loosened runs only for a coin with no supported setup record, no lane-specialist qualification and no positive edge forecast, so removing the wait admitted coins with no positive per-coin evidence; `Aate8521SetupAdmissionContinuityTest` caught it on CI. The per-coin grading that motivated it (data-deferred coins ran +100 % at 13 % against 12 % for the rest) shows only that waiting did not separate them, not that buying them pays.

## R196. A coin that has not moved in its own last hour waits

Owner, 24 December 2026: "fix the late buying and profit locks next as a priority!!!!" and "you can modify anyrule that is costing money and good trades". A live buy waits while every price of the coin's own last hour sits inside 4 %. The hour counts only when it was read: all twelve five-minute slots of that hour each hold a price, by the price's own clock, so a stuck feed or a four-point burst never reads as flat (text matched to the code in 5.0.9897; the code has needed twelve slots since 5.0.9885). An unread hour refuses nothing. The first price outside the band ends the wait. It reads no cost, lane, setup, cohort or other coin. Paper is unchanged.

## R197. A profit lock refused before it was sent asks again at once

Owner, as in R196. When the whole-position lock is refused with nothing signed, it is offered again 0.4 s later and its lease waits 0.25 s, up to 8 times for one crossing, then on the normal 3 s gap. A signed and unsettled sell, or one whose state cannot be read, is never asked again early. The floor, trigger, quantity and slippage cap do not change.

## R200. A live buy is 17 % of the balance

Owner, 24 December 2026: "trade sizing is too small. its literally trading with $1"; then, choosing between 10 %, 17 % and 25 % of the balance after seeing that each larger size lost more on the last 46 live trades: "17% of balance". A live buy is 17 % of the live balance (free SOL plus the cost deployed in open live positions). Only hard caps can lower it: the lane's position cap (15 % PROJECT_SNIPER, 10 % MANIPULATED, 20 % or more elsewhere), the lane's half of the book, pool and curve depth, the hard loss at the stop, spendable cash, and the absolute maximum. No lane, setup, council, lab or book record, drawdown or governor scales it. Every refusal and halt is unchanged. It supersedes R142 and R190 as the order's size; both are still printed beside it. Paper sizing is unchanged. The choice is the owner's and is not a claim of profit: on the last 46 matched live lots the same trades lose about 0.104 SOL at 17 % and 0.056 SOL at the old size.

## R201. Mayhem coins are banned

Owner, 24 December 2026: "mayhem coins are banned because they are shit". A coin pump.fun marks as Mayhem is never bought, paper or live, and no learned rule can except it. The mark is the program's own, on the launch event and on every trade event; a 2 billion supply still convicts. A marked coin is dropped at its first message: no clock, tape, chart, training row or watchlist place. A position already held keeps its prices until it is sold. It supersedes the earlier "only good mayhem coins can trade".

## R202. The whole of pump.fun is read

Owner, 24 December 2026: "theres a whole eco system on pumpfun that we are ignoring. the tokens paired with stocks and majors snd other tokens we totally ignore"; "not all pumpfun coins end in pump anymore either". Every coin pump.fun's program launches is a pump.fun coin whatever its address ends in, and a coin paired with a stock, a major or another coin is priced from birth from its own reserves and prints at its quote asset's chain rate. The program's own launch frame completes a launch filed without a price. A quote asset in use is re-read before its rate lapses. No rate is ever assumed: without one the coin stays unpriced.

## R203. A coin is graded at what it pays

Owner, 18 December 2026: "the grading tools are wrong, so is the trade calculator. i keep saying theres a heap of wrong things and im ignored". A coin's grade is what a small sale would be paid by its pool: a drained pool is never graded at its leftover token ratio, and a provider's copy of the old price cannot outrank a drained pool. The hunter trains only on coins the program itself stated are not Mayhem. Grading and learning only; no order reads it.

## R204. Found is fixed, and no averages

Owner, 24 December 2026: "when you do these audits your finding issues and ignoring them / moving forward you find thrm you fux thrm - hard rule." Owner, 24 December 2026: "no average fucking testing". An issue found in an audit or a test is fixed in the same build; one that cannot be fixed there is named to the owner with the reason, never left unsaid. A trading change is accepted on named coins, each with what was known at its decision and its own result, over every coin the change touches, losers included. An average decides nothing.

## R205. A held coin is heard to its exit

Owner, 24 December 2026: "holds are meant to ne fluid and metrics and signal aware"; "no average fucking testing". Every held coin with a proven PumpSwap pool has its own trade feed from the free node until it is sold, beside the older streams. Each live exit records the coin's own buying and selling in its last minute, or that none was heard. No lane average moves a stop, a take or a target (R100 amended).

## R206. A coin meets its own lane and its own score

Owner, 24 December 2026: "reassess rules as you go"; "no average fucking testing"; the cumulative engineering repair order ("follow the attached exactly"). A coin its lane qualifies goes to the final admission on that lane's own score. No live win rate, lane record, name theme or look-alike group raises a score bar, lowers a coin's score, or lifts the pool depth it needs; a paying record may still loosen.

## R207. The chart is read as it is now

Owner, 24 December 2026: "reassess rules as you go"; the cumulative engineering repair order ("follow the attached exactly"). A coin refused on its chart, stage or zone is judged again when its own trades turn; a closed minute never outranks later trades; a base starts a new move. A falling chart still waits, whoever asks.

## R208. A hunter pick earns its passes

Owner, 24 December 2026: "reassess rules as you go"; "no average fucking testing"; the cumulative engineering repair order ("follow the attached exactly"). A hunter pick is found, graded and offered to every lane; it passes a floor, cost test or learned door only when its own fire has earned that.

## R209. Missing facts are asked for once, first

Owner, 24 December 2026: "reassess rules as you go"; the cumulative engineering repair order ("follow the attached exactly"). A lane-qualified coin's missing proofs are asked for at once. A pump.fun coin's birth is read from the account only its creation names. The pool-lock reader takes the newest coin first and drops the oldest when full. A missing fact stays missing.

## R210. The owner's own trades teach the bot nothing

Owner, 24 December 2026: "reassess rules as you go"; the cumulative engineering repair order ("follow the attached exactly"). A coin the owner bought or sold by hand is settled and counted and never teaches a lane, setup, score or exit. The owner's sale of a coin the bot bought keeps its own follow-up book.

## R211. A held coin keeps its stop

Owner, 24 December 2026: "fix the late buying and profit locks next as a priority!!!!"; the cumulative engineering repair order ("follow the attached exactly"). A held coin's stop and lock survive a restart and only tighten. A stop does not wait for a second proof, a transaction that did not land is sent again at once, and a landed buy is published with its own cost.

Changed with these on the same authority: R04, R20, R40, R109, R151, R155, R177, R194. Each carries its own 5.0.9727 history entry.

## R212. One answer per metric per decision

Owner, 24 December 2026: "theres too much being reread constantly that has no use or benefit"; "one answer for the same metric should answer all subsequent questions on the same metric in that decision." Inside one decision on one coin, the first answer for a metric serves every later question about it. New market data, a wait, a new price or one second ends that answer. A fact that cannot change is not read again, and nothing is read again when its source has not changed. Quotes, balances, stops and the check before a send are always read fresh.

## R213. A cleaner read, not another refusal

Owner, 24 December 2026: "the 8dea 8snt more denials is cleaner reads a better more profitable trades" A repair to what the bot reads must not add a refusal. A read nobody answered is recorded as unanswered, says nothing about the coin, and is asked again within about a minute. A coin whose own trades are on the tape is read from them before it is held as unread. A read a waiting decision needs may use the decision reserve.

## R214. A coin is graded on its own merits

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A coin is found, listed, scored, sized and refused on its own facts. No record of other coins (its scanner source, pathway, depth or age bucket, phase, trend or look-alikes) parks it, adds to or takes from its score, or changes its size. The coin's own past losses, creator and holders are its own facts and stay.

## R215. The four hard rules of work

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A fault that is found is fixed in the same build. A repair replaces what it repairs; no second owner, overlapping patch or regression. An engineering order is completed item by item, and what is not complete is said to be so. Coins are graded one by one, never by a group's average.

## R216. A launch's opening is read where it happened

Owner, 24 December 2026: "the 8dea 8snt more denials is cleaner reads a better more profitable trades"; "fix issues as you find them!!!! hard rule!!!" A launch's first buyers are read from a signature just past its opening, never by paging back from today. No chain read of a transaction asks with version 0. An opening too padded to read is unread for good and not asked again; a read that failed is asked again within seconds.

Changed with these on the same authority: R20, R124 and R158, each with its own 5.0.9728 history entry. No verdict, floor or safety limit changed.

## R217. Heavy data stays outside the heap

Owner, 25 December 2026: "the garbage collector needs to be moved to advanced jvm or something else in a new advanced code type thats super smart and uses minimal memory!!!!!  th8s applies to any memory heavy processes. this is a hard directive" A large, long-lived table is held in packed blocks outside the managed heap, with a fixed limit, and gives back exactly what it was given. What a decision does not need is not built.

## R218. A price keeps its own clock

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A price carries the time of the trade or account state it came from. An account the chain reports as unchanged keeps its price. A new high that more than doubles is proven by two of the coin's own executed trades, one read from the chain, or by two outside feeds; never by one tick.

## R219. A pick is watched to its result

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" Time in which nobody looked is not a lost price. A live buy is bound to the completed opinion its lane was acting on, never to one finished after the fill. A confirmed total loss that fees carry past -100 % is settled and learned.

Changed with these on the same authority: R36, R101, R194 and R214, each with its own 5.0.9729 history entry and its downside. No safety limit, stake share, stop level or market-cap floor changed.

## R224. Each ticket and each reading stands on its own

Owner, 25 December 2026: "thats already getting done pick ten others"; "push to main". A ticket is judged on its own sealed size and share, never on another lane's or ticket's. A tape on which nobody holds anything is no holder reading. A launch curve the custody reader can still prove waits; it is not called unreadable. A runner bank proven net is not refused again on an estimate.

## R225. A refused read is not an answer

Owner, 25 December 2026: "do another 10?", after "push to main". A read nobody answered is never recorded as an answer: a tracked wallet keeps its last snapshot, a coin is not shut out of a supply read, and a header lookup does not lock the price feed. What a tracked wallet already held at the first look is not a new buy.

## R220. An older coin is not bought on its own spike

Owner, 25 December 2026, handover for this build: "After one of those refusals, the coin is bought only once its own chart shows a pullback and reclaim, or a new base. A new approval at the same or a higher price is not a new setup." "Keep the doors as they are otherwise. No lane, setup or group average decides any of this." A coin proven over ten minutes old is not bought live while its own one-minute chart is an unretraced spike, whatever word the setup reader stopped at; two traded minutes are enough. After UNRETRACED_IMPULSE, EXTENDED_PAST_BASE or CHASING_THE_HIGH it waits until its own chart shows a pullback and reclaim, or a new base. The send door asks again with or without a new price. An age not on file is read from the chain, not guessed. Launches under ten minutes keep their path.

Downside: it holds back some coins that run. rRwu79 (+7.7 %, sold by hand) is a live one; ten of the 51 unbought coins it would have held back later doubled. The ten-minute line was chosen after seeing these results. It stops losses of this shape and does not show a profit.

## R221. A sale that cannot land is not sent

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A sale built by an outside service is simulated before it is signed, like every other route. A route answers for its newest eight resolved sales and goes behind the routes that land when it lands under half. A part sale owns and releases its own lock and makes way for a stop unless it is already on the wire.

**9736 addition.** Owner, 26 December 2026: "not fixed". A stop whose Jupiter quote is already in hand is sent through Jupiter first even while Jupiter is slow: slowness is a reason not to wait for a quote, not to throw one away. MANYU (6YnRUC, 25 Dec): quote in hand 2.7 s after the stop fired, sent through PumpPortal at 3.1 s, expired unlanded at 37 s, sold through Jupiter at -28.4 %. A blocked Jupiter, a missing quote and a sale by hand choose their route as before. Downside: if Jupiter's build then stalls, PumpPortal is tried later than it was.

## R222. Nothing is read twice for the same answer

Owner, 25 December 2026: "the garbage collector needs to be moved to advanced jvm or something else in a new advanced code type thats super smart and uses minimal memory!!!!!  th8s applies to any memory heavy processes. this is a hard directive"; Owner, 24 December 2026: "theres too much being reread constantly that has no use or benefit" A coin whose last pass read exactly these inputs and stopped at a named check is not run again by the regular sweep. A new trade, a held coin, or a coin that reached its lanes is always run. Background timers share one clock and borrow a thread only while they work.

## R223. Money taken out is not a loss

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A confirmed withdrawal stays on file across a restart, so the day's profit and loss does not count it as a trading loss. Money that arrives and matches no trade is shown beside the day's split and is never counted as profit.

## R226. A held coin keeps a price, and a stop does not wait for the node

Owner, 24 December 2026: "fix issues as you find them!!!! hard rule!!! no regressions or over lapping bad cide and patches hard rule!!!! complete all directives when given to an engineering spec hard rule!!! grade coins on their on merits not aggregate data hard rule!" A held coin on its bonding curve whose streams are quiet has its own curve account read, one read at a time. A held coin's sale is built from the route its buy resolved and its streamed reserves when the node has not answered in 1.2 seconds; reserves older than 20 seconds are never used.

Changed with these on the same authority: R145, with its own 5.0.9733 history entry and its downside. No safety limit, stake share, stop level or market-cap floor changed.

## R227. A live buy is not taken high, flat or dying

Owner, 26 December 2026 00:31: "I want you to change any rule costing money."; "you built it to buy high flat or dying coins". A LIVE buy, launches and launch fires included, waits (CHART_NOT_GREEN_9607_...) while the coin has under 3 buys, or no more SOL bought than sold, on its own trades in the last 60 seconds (10 minutes once the coin is proven over an hour old), and while it is within 5 % of its own high without having pulled back 10 % from it. A coin with no trades on the tape waits. No lane, pick, rank, fire or launch pass goes round it.

**9742 addition.** Owner, 26 December 2026 17:11: "change any rules that no longer apply or make sense". A launch flat at its own high answers for its buyers and sellers too; before, "stalled at its high", which R20 passes, was returned first and hid them (Gemini, DkTQGi: 2 buys in its life, -52.0 %). With buyers ahead R20 passes it as before, and the pullback check is not asked of it: that check would have refused 5PTAjr (+113.3 %).

Downside: about four buys in five wait, winners among them, and the buys left over also lost. It limits losses; it does not show a profit.

Changed with it on the same authority: R20 and R177, each with its own 5.0.9735 history entry.

**9751 addition.** Owner, 27 December 2026: "they can go to probation and be watched. we dont use the relook or probation lane features enough."; "scratch the candles just probate early launches until they show a quality trigger". The same-run clock starts when the coin's outside money first reached 2 SOL if that is later than its third buy: a launch held in probation (R233) has its first wave when the money comes.

## R229. The lock follows the peak, and no setup is no buy

Owner, 26 December 2026 17:51: "the no set up bullshit needs to be fixed now! the ratcheting profit locks do not slide up and lock peak profits". From a +20 % peak a runner's floor keeps 65 % of the peak gain, then 35 points more for each 100 past +100 %; from about +214 % the 35 % trail under the peak price is higher and stays. Every hold reads the same floor and it only rises. Under +20 % the floor is break-even as before. A LIVE buy, whatever door admits it, needs a named setup that fired on the coin or that its own lane named; a launch door never passes stage NO_SETUP. Owner, 26 December 2026 19:11: "thete should never be no setup wtf". A coin on its pump.fun curve is named by its chart, buyers and clock, never left without a phase for its pool dollars.

Downside: a coin that gives back over 35 % of its gain and then runs is sold earlier (7dwDRT, BesbnK in the replay). A lock cannot sell inside a gap (ALIEN). It changes R130's level, on the owner's word.

## R230. A confirmed buy is booked at once

Owner, 26 December 2026 18:33: "fix it", of "Buys are booked up to 46 seconds late, and the bot can't sell until they are. ˣFly's stop took 113 seconds to land. That's the next build." The receipt of a confirmed buy is read from the moment it confirms, from several nodes, and a node that has not got it does not answer for the others. The booking runs on its own threads, never in the shared side-effect queue, and uses that receipt without reading it again. A sale whose wait ended is looked at every 3 s for two minutes; a new one is still signed only when the old one is proven dead.

Downside: more small reads while a node is slow. Without a receipt in 12 s the older poll decides, as before.

## R231. A built sale is not lost for a blockhash

Owner, 26 December 2026 18:33: "fix it", of "ˣFly's stop took 113 seconds to land". The blockhash is asked of several nodes beside each other, a slow read keeps its answer, one read in the last 20 s is used when a new one is not there, and one is kept at hand while a live coin is held. A sale without one says so and its coin is offered to the fast route again in 2 s.

Downside: a transaction may carry a blockhash up to 20 s old and so has about 40 s to land.

## R232. A live buy needs a live yes

Owner, 27 December 2026 01:11: "maintain the good behaviour, while eliminating the bad behaviour it keeps repeating", "i want proper fixes"; 26 December 2026 00:31: "I want you to change any rule costing money." A LIVE buy of a meme coin goes on only when its own live admission says ADMIT. A refusal is obeyed whether or not it is marked specific, an admission that could not be read is LIVE_ADMISSION_UNREAD_9746, and a coin on a confirmed run or with a measured edge may answer only its unread flow or stage: every later check still reads it.

Downside: fewer live buys. It closes the ways round the checks; it does not show a profit.

Changed only with a backtest and the owner's word.

## R233. An early launch waits in probation for its money

Owner, 27 December 2026: "they can go to probation and be watched. we dont use the relook or probation lane features enough."; "scratch the candles just probate early launches until they show a quality trigger". A LIVE pump.fun launch of known birth under an hour old is not bought until its own tape holds 2 SOL more bought than sold after its opener's first 3 seconds (CHART_NOT_GREEN_9607_EARLY_PROBATION_9751). Until then it leaves the watchlist for the probation lane, where its trades are still heard. No timer, second scanner, price tick or other engine's fire brings it back: the trade that completes the trigger does, as one ordinary full re-look with every gate standing. The same-run clock of R227 then starts at that money, not at the third dust buy. A held coin, paper, a coin of unknown birth and a coin with no tape are not moved by this rule.

Downside: the fastest runs move before any outside money can be counted and are missed (AhkqDU, 5oyBbw, 6ejNms). Most ordinary launches that pass the trigger still lost in the replay. After an app restart a launch needs 2 SOL of new money. It limits losses; it does not show a profit.

Changed with it on the same authority: R227's same-run clock, with its own 5.0.9751 history entry.

Changed only with a backtest and the owner's word.

**9754 addition.** Owner: "moving forward you find thrm you fux thrm - hard rule."; 27 December 2026: "keep working on the discovery changes while it builds." One buy that more than triples the price is one wallet taking the curve, not buyers arriving: its SOL is not counted towards the 2 SOL. A sale of any size is.

## R234. A trade proves its own price move

Owner: "moving forward you find thrm you fux thrm - hard rule."; 27 December 2026: "keep working on the discovery changes while it builds." A trade whose own size explains a price move is taped at once, up or down. A constant-product venue prices a trade at the geometric mean of the price before and after it, so a pump.fun curve trade states the price it started from (executed squared / price after), and a PumpSwap event names its pool's reserves before the swap. When that starting price is within 3x of the coin's own recent trades, the print is accepted and the coin's price consensus restarts from the price the trade left. A price that is wrong at the start as well is refused as before.

Downside: charts, buyer flow, holder shares, the hunter and the learner now see trades they never saw, so their readings of these coins change. A coin that falls to nothing in one trade is seen at once but cannot be sold ahead of it. The replay is not a live result.

Changed with it on the same authority: R233's outside money, with its own 5.0.9754 history entry.

Changed only with a backtest and the owner's word.

**9757 addition.** Owner, 27 December 2026: "yes build the feed fix and push it when green. thete has to be more to this tho. this is just another stack of stupid fucking regressions that should never ever happen". R198: Since 5.0.9757 delivering means on time and without holes: of the last 30 chain seconds, three quarters must each have brought a trade within 8 s of the best delay seen, and it stops when under half did. A link that answers but stays short for 30 s is given a rest (1 minute, doubling to 4) instead of a second full stream; meanwhile the per-coin streams and PumpPortal carry the tape and Helius's uncompressed copy is not opened. A silent node is still replaced by Helius.

## R235. A buy that waits on unread trades gets them read

Owner, 27 December 2026: "yes build the feed fix and push it when green. thete has to be more to this tho. this is just another stack of stupid fucking regressions that should never ever happen". A coin whose LIVE buy waits only because no trade of it was ever read has its pool's trades read: the request goes ahead of other pool-trade reads except a held coin's, waits up to 15 s for its GeckoTerminal slot instead of being dropped, and candle reads give up every other slot while it waits. When the trades land the coin is checked again with every gate standing. The limits stay at 6 trade reads a minute and one per coin per 90 s. A coin whose trades were read and show no buyers still waits (R227).

Downside: while the stream rests, launches are heard only from PumpPortal and coins not under decision have thinner tapes. A coin whose own trades show buyers can now be bought where it was refused, winners and losers alike. The link itself is not made faster: a send over a slow link still takes what the link takes. Whether the cause is the phone's connection is not proven. Not yet run on the phone.

## R236. A live trade never waits on one hung server

Owner, 27 December 2026: "yes build the feed fix and push it when green. thete has to be more to this tho. this is just another stack of stupid fucking regressions that should never ever happen". A live trade never waits on one hung server. Once the signed copies are out to every endpoint, the Sender and ladder copies run beside the confirmation instead of before it: their answers could never end the transaction. The confirmation takes a signature's status from the first of three RPCs that has seen it, an unread status is a pause and not the end of the wait, and a signature is called expired only when its blockhash is proven dead and every RPC that answers has not seen it (no answer counts as seen). A trial simulation asks the next RPC after 600 ms instead of after a timeout; no answer is still not a pass.

Changed only with a backtest and the owner's word.

**9758 addition.** Owner, 27 December 2026: "thete has to be more to this tho. this is just another stack of stupid fucking regressions that should never ever happen" and "not test fixes"; standing word: "you can modify anyrule that is costing money and good trades". R180: Since 5.0.9758 a live buy stopped by the entry zone gives its reason to its ticket. What the zone refuses is unchanged. R170: Since 5.0.9758 a quote's own price impact explains only a price above the decision, up to that rise. A quote at or under the decision is measured as it is: within 2 % it is sent, beyond 2 % below it is not.

Downside: a coin quoted just under its decision is now bought, whether it then rises or falls; Hu7o93 fell. Nothing here shows a profit; that needs the phone.

**9760 addition.** Owner, 27 December 2026: "dude wtf it doesnt trade at all anymore ... here's a complete data set. fix the issues push it to main asap. do not skip data"; standing word: "you can modify anyrule that is costing money and good trades". R198: Since 5.0.9760 the stream is never switched off for being late. A link that answers but stays short for 30 s (doubling to 2 minutes while it stays short) has its connection ended, which drops the backlog, and one fresh one opened in the same tick; it never holds a second full stream meanwhile. Its late trades are filed as before, and the per-coin streams and PumpPortal run beside it. R235: Since 5.0.9760 the read goes first to the coin's own pool or curve history on Helius: one 100-credit page, 10 a minute, 3 at once, one per coin per 90 s, 5 minutes after a pool with no swap in half an hour, paid from the swap-candle share and then the stage half of the decision reserve. GeckoTerminal's 6 a minute serve a coin that reader cannot take. The trades are filed as history. A coin whose polled price moved 1 % or more in a minute while its own tape heard nothing is read too. A coin whose trades were read and show no buyers still waits (R227).

Downside: a stream that stays on uses the link the phone has, so a slow phone is busier than under 5.0.9757's rests; bytes stay counted. Up to 1,000 Helius credits a minute more, inside the day's pace. Coins refused for want of data can now be bought, winners and losers alike. A read that lands late can miss the move. Nothing here shows a profit; that needs the phone.

## R237. The chart gate is removed (5.0.9762)

Owner, 27 December 2026, on the 5.0.9759 report: "new pipeline. it no longer trades at all. thete a green chart gate that will never work it needs to be removed." Standing word: "you can modify anyrule that is costing money and good trades".

No reading of a coin's chart refuses or holds a LIVE buy: not a red or stalled chart, not too few buyers or sellers ahead, not a place at its high, not a late run, and not a chart or tape that was never read. That holds at approval and again before signing. The chart is still read and written on the buy's row and in the report, and rising coins are still looked at first (R177). One wait stays, the owner's own: a new launch sits in probation until its money comes (R233). Safety, the $2,000 floor, lane zones, the three-buyer read under $10,000 (R180), life and stage reads, economics and the send's checks are unchanged.

Supersedes the refusals of R177, R207, R227 and R235; their readings stay. Downside: more of the coins named above fell than rose, so live buys resume and some will be stopped out. This makes the bot trade; it does not show a profit. That needs the phone, coin by coin.

## R238. A probation coin is checked when its own trades move (5.0.9764)

Owner, 27 December 2026: "a probation coin gets checked when the metrics trigger a move". Same day: "need more changes like this that will boost the mechanicals. and work on the trading logic tied to the drag".

A LIVE coin in probation gets one full check at once when its own trades move: a pump.fun launch under an hour old when its money comes (R233, 2 SOL more bought than sold after its first seconds), any other coin when at least three buyers turn its tape green. It does not wait for a timer, a second scanner or a price poll. At most six checks in its window. The check approves nothing by itself: every gate stands, the $2,000 floor included.

Downside: coins that fell are checked sooner as well, and more checks run. The replay shows when a check would come, not that the gates would approve the coin or that a buy would profit.

## R239. Longer lists, and a flat coin gives up its seat (5.0.9764)

Owner, 27 December 2026: "the watchlist needs to be bigger obviously same as probation. shit coins flat etc get dropped faster".

The watchlist holds 400 coins (was 220) and probation 1,500 (was 500). A LIVE pump.fun curve coin, seated at least a minute, gives up its seat when its own tape has had no trade for 90 s or its trades stayed inside 3 % for 3 minutes, and a full list drops such a coin before it turns a new one away. It waits in probation, where its next move wakes it and seats it again (R238); the 90 s probation timer does not seat a coin that is still flat. After 30 minutes without a trade it leaves probation too, unless the re-look follows it. A held coin, a coin holding above the floor after crossing it, a base being watched, a graduated coin, a coin with no trade of its own on the tape, and any coin while the trade feed itself is silent are not judged flat.

Downside: three named risers would not have been woken by the approximation, and a longer list costs memory and pass time if its coins all move at once; in 5.0.6286 a list of 331 without a flat rule averaged 25 s a cycle.

## R240. A paired coin's pick stands on its own score (5.0.9764)

Owner, 27 December 2026: "please remember it still not trading paired coins on pumpfun and its still ignoring pretty much the entire sol network. theres lots of tokens on sol we never look at." Earlier: "no aggregate data ever."

A runner hunter pick on a paired pump.fun coin (quoted in USDC, another coin or another asset) is dispatched on that coin's own score on its own SOL-converted bars, as R155 already says for every pick. The record of other paired coins' picks grades and prints only. Every coin-level gate after the dispatch is unchanged: the $2,000 floor, safety, the route, one unproven paired sell at a time.

Downside: the paired picks of the 4 December walk-forward lost as a group; a losing paired coin can now reach the ordinary gates. The wider sweep reads more data and offers more coins to judge; what those coins do is not yet measured.

## R241. A process moved to native code gives the same answer (5.0.9765)

Owner, 27 December 2026: "the scanners hunters and runner Hunter need rebuilding. same deal move them to rust or something super fast"; "find more processes we can flip to rust test and prove while continuing the process"; "theres others things than rust we can use! ... just make sure they are andriod compatible"; "any thing that can be flipped to an advanced pr9cess ... far faster, less memory isdues and shows compatible if not better trading results".

A process moved to native code gives the same answer as the Kotlin it replaces, to the last bit. The Kotlin stays in the source as the reference; the phone runs both until a set number of answers in a row agreed, then still compares a share of them; one difference puts the Kotlin back for the rest of the process and is counted in the report. A missing library means the Kotlin runs. No score, threshold, gate or size changes by moving a process.

Downside: a native fault ends the process where a Kotlin error would be caught, so every read in the library is bounds-checked and sizes that do not add up return a refusal. The library adds about 160 KB. The compile uses the phone's processor for a minute or more and its result is used only from the next start. None of the savings is measured on the phone yet, and no trading result is claimed.

## R242. A launch is seen before it is signed (5.0.9770)

Owner: "it cant buy blind"; 26 December 2026: "scratch the candles just probate early launches until they show a quality trigger"; 27 December 2026: "implement them but on a per Token state that would work. same as the bands and pockets they should be starting to show"; "fix all remaining known issues. sweep for more additive work while you go."

A LIVE buy of a pump.fun launch of known birth under an hour old with no trade on file reads the coin's own trades just before signing, for at most 2 seconds, and the launch probation (R233) then answers on them. Unread after that, the buy goes on as before. An older coin, a coin of unknown birth and a launch already seen wait for nothing. A history whose first trades are missing gives an unknown sum, which is not a wait. A coin its own lane qualified that waits only on its trades asks for them. No removed chart gate returns.

Downside: a launch nobody has seen trade can be signed up to 2 seconds later, inside the ten-second limit, and its price can move in that time. One that shows no outside money waits in probation and can be missed if it runs before the money is seen. Up to six more reads of 100 credits a minute can be spent, inside the paced share. No profit is claimed.

## R243. A coin hardly anyone trades is not signed (5.0.9771)

Owner: "it cant buy blind"; 28 December 2026 (phone time): "9763 was trading a lot better than this"; "keep working on trading please".

A LIVE buy of a coin past its launch hour, or of unknown birth, whose own tape does not show it trading reads the coin's own trades just before signing, for at most 2 seconds. Read, with trades older than ten minutes and trades in fewer than six of the last ten minutes, it waits for buyers and every gate stands when it returns. Not read, or a page that cannot say, it goes on as before. One coin's own read, never a group's.

Downside: a buy of an older coin with no trades on file can be signed up to 2 seconds later. A quiet coin that then runs is bought only once its buyers show, or missed. The reads use the turns 5.0.9770 already set aside. No profit is claimed.

## R244. A pretend trade grades no live layer (5.0.9771)

Owner, 28 December 2026 (phone time): "Cortex trades are absute garbage and its training the live bot".

A shadow outcome, of a coin the bot refused and never held, grades no scoring layer that a live decision reads. Its own record stays with the shadow engine.

Pretend trades: a refused coin's shadow outcome was graded into every layer's accuracy at 0.4 weight, and UnifiedScorer reads that accuracy to weigh a live coin. It no longer does. Grades already saved on the phone keep what they were taught. Cortex itself has zero authority over live buys in the owner's screenshots, and that is unchanged.

## R245. A stop the per-coin exit owns is held by nothing else (5.0.9773)

Owner, 28 December 2026 (phone time): "smaller losses bigger wins is the obvious target"; on 5.0.9771: "massively improved but some suss".

A loss stop that CoinExit9452 owns, its own line or the scheduler's latched stop it takes as its own, is held by no other exit's hold (the launch window, the runner hold, the net-profit hold) at either sell door. Money-safety and lot checks still run.

Downside: a launch-window position's latched stop now sells at the scheduler's line, where the window used to hold it toward -35 %. A launch that would have recovered inside the window is sold.

## R246. A launch's buyers are read once, after its trades (5.0.9773)

Owner: "it cant buy blind"; 28 December 2026 (phone time): "massively improved but some suss".

The live zone door checks the coin's market cap against its lane's zone and the pump.fun floor only. A launch's distinct buyers are judged once, at signing, after its own trades are read, and only for a pump.fun launch in its first hour under $10k. Past its launch hour, or of unknown birth, the coin's own traded minutes decide (R243). A launch that waits for its buyers is woken by them.

Downside: a coin past its launch hour under $10k is no longer asked for three distinct buyers; R243's read is its check.

## R247. A data wait names its facts, and the heard clock names its coins (5.0.9773)

Owner, 14 December 2026: "you keep working on aggregate data which ive banned you from"; "you can't guess here it has to be exact".

Every runner row carries the facts its last data wait named (waitedFor=[lane:wait:facts]), kept across a restart. The brief lists, by mint, the slowest decided coins and the longest-waiting open coins of the heard-to-decision clock, with what each coin's hand-offs ended on. Measurement only.

Downside: the report is about 26 lines longer.

## R248. A crash mark the coin's own trades deny does not sell (5.0.9774)

Owner: "you can't guess here it has to be exact"; 28 December 2026 (phone time): "smaller losses bigger wins is the obvious target".

A catastrophe-sized mark, -50 % or worse, is contradicted when the coin's own executed trades within 15 s of its buy and a trade in the last 10 s show a move at least 40 points higher. The latch stays and is asked again. No fresh trade, no trade near the buy, or trades that fell too: the sale goes as before.

Downside: a real crash still printing trades above the mark waits until a mark agrees.

## R249. A price pause hands a coin to no clock (5.0.9786, amends R100)

Owner, 28 December 2026 (phone time): "I need to start seeing win with a return of over 100%-1000%!!! this is a mandate"; approval: "Build 9785" (built as 5.0.9786).

Before: CoinExit9452 held other exits only while its own mark loop had run in the last 15 s; when a coin's prices paused, any ordinary exit could sell it. After: while it owns the coin, a time exit (TIME_EXIT, TIMEOUT, FLAT_EXIT: sold on the clock, an AI suggestion or past trades' average) stays held, running or not. Stops, floors, rug checks, the crash stop and every other exit release as before.

Coin: 2egvfkeD, sold at 378 s on FALLBACK_SHITCOIN_TIME_EXIT during a 39 s gap in its marks, -7.6 % net; +244.9 % within the hour after the sale. Downside: in a long price outage a losing coin is no longer cut by a sub-trader's clock; its stops still pass.

## R250. The runner bank sells its quarter on the climb (5.0.9786, amends R131)

Owner, 28 December 2026 (phone time): "I need to start seeing win with a return of over 100%-1000%!!! this is a mandate"; approval: "Build 9785" (built as 5.0.9786).

Before (R131, owner 14 December): "Arm at +25% net and bank 25% only when the sliding floor breaks"; with no taught level the quarter was never banked while the coin climbed. After: the quarter is banked on a verified sliding break, or on the climb at the taught level, or at +25 % net when none is taught.

Coin: XPAY, +25 % net from about 5,900 s to +41.2 % at 14,902 s, then -95.3 % on the next mark; sold -94.4 % with nothing banked. Downside: a coin that crosses +25 % net and keeps running carries three quarters of its size from there.

## R251. No average decides (5.0.9787)

Owner, 28 December 2026 (phone time): "0 averages should have influence. aggregate data and scoring is banned"; "it cant go backwards the longer it runs"; "change what ever locked rules no longer make sense. back tested changes".

No buy, size, hold or exit decision may read a pooled outcome: an average, win rate, streak or score made from other trades. Each decides from the coin's own live evidence. CI counts every remaining pooled read in production code and fails a build that adds one; every rewrite lowers the count in the same build.

Before: OutcomeGates cut a flat coin when the lane's past closes at the same hold time averaged under -4 %, and stretched a winner's time cap when the lane's past time exits had. After: the cut needs the coin's own last 60 s to show no buyer and money leaving; the stretch needs its own buyers coming in. Coin: 2egvfkeD, sold on a time exit at 378 s whose only sources were this cut or the AI exit guess; +134 % over its buy price afterwards. Still to rewrite at this build: 143 pooled reads in 74 file-kinds, listed in ci/no_average_baseline_9787.json.

## R252. A launch past its first ten minutes that hardly anyone trades is not signed (5.0.9788, amends R243)

Owner, 28 December 2026 (phone time): "smaller losses bigger wins"; "change what ever locked rules no longer make sense. back tested changes".

Before (R243): a pump.fun coin in its first hour was never read for how often it traded. After: only its first ten minutes are left to the launch probation; from ten minutes old it is read on R243's line (fewer than 6 traded minutes in the last ten waits for buyers). Coins: BxhRFAin -11.1 %, CLuLCwPt -4.3 %, C1qyL1Q6 -8.2 %, rushTurR -14.4 %, 4cvzoThg -10.4 %, 2q68mqEb -12.4 %, all bought 10 to 60 minutes old on a tape with almost no trades. Downside: a quiet launch past ten minutes that then runs is bought only once its buyers show, or missed (5T9YnDW6 +5.9 % may be one).

## R253. The saved book of open observations is not rewritten to clean terminals it already leaves out (5.0.9789)

Owner, 28 December 2026 (phone time): "those CPU heavy processes need to be flipped to rust asap"; "ok go".

Before: every 30 s the label clock unpacked the whole gzip book of open observations three times and packed it again to remove acknowledged terminals (3.4 s of 6.4 s in the label clock in his 16:20 CPU sample). After: terminals the newest full save already leaves out are cleaned by removing their receipt rows only; the book is filtered as before only when the newest save is older than 360 s. Downside: a terminal acknowledged after a save keeps its receipt row until the next save, at most 180 s on a normal run.

## R254. No closed-trade count, pooled win rate or outcome streak moves a threshold (5.0.9790)

Owner, 28 December 2026 (phone time): "0 averages should have influence. aggregate data and scoring is banned"; "it cant go backwards the longer it runs"; "Do that next".

Before: the learning progress rose with the closed-trade count and was capped and nudged by the pooled win rate, and every bootstrap-to-mature threshold (106 reads in 46 files) moved with it and with a running sum of past wins and losses. After: the progress is a fixed 0.0; only the owner's own Behavior-screen dial moves a threshold. On his 28 Dec 16:20 report (105 live closes, progress about 0.0105) every threshold sat within about 1 % of its bootstrap value, so live entries change by at most that much plus the removed outcome-streak shift. Downside: nothing tightens as the record grows; any tightening has to come from the coin's own evidence.

## R255. The hours file is cut from each row in place, in Rust, with the Kotlin as the reference (5.0.9792)

Owner, 28 December 2026 (phone time): "those CPU heavy processes need to be flipped to rust asap"; "ok go".

Before: pressing Save built every research row's whole JSON tree with org.json to keep 30 fields (15.2 s of thread time in his 16:20 CPU sample). After: native/aate_core copies those fields byte for byte from each row; the Kotlin cut of the same algorithm is the reference, checked on the first rows and every 16th megabyte, and one difference puts the Kotlin back. On 20,000 test rows, interpreted: 21.4 s before, 0.44 s after, same rows, same values. Downside: numbers and strings keep the row's own spelling, and a row with an escaped key is skipped.

## R256. A market-wide index scores no coin, and is not read on the decision thread (5.0.9793)

Owner, 28 December 2026 (phone time): "0 averages should have influence. aggregate data and scoring is banned"; "ok go".

Before: FearGreedAI moved every coin's score by up to 10 points on the market-wide Fear & Greed index blended with the bot's own past-outcome sentiment, and read the index on the decision thread (8 reads, 37.0 s of wall time in his 16:20 CPU sample, because a failed read was retried every pass). After: it scores 0 for every coin; the index is read behind the call at most once every 5 minutes and only named in the reason. Downside: a coin bought in a market-wide panic no longer gets the contrarian points.

## R257. Earlier named coins remain available for comparison only (5.0.9794, amended 5.0.9880)

**Amendment in 5.0.9880 for R257, R269, R272, R273 and R289.** The owner's 30 December ban on aggregate decisions applies to a vote of two or three other mints as well. Prior returns remain in the research record. The LIVE gate receives no wait, stake adjustment or stop room from those matches. The Kotlin and Rust searches remain checked against each other. The coin's own chart still seeds its risk. Plans, runner and doctrine floors and cost protection remain in the ordinary stop. This supersedes the earlier references below to widening and sizing from neighbours.


Owner, 28 December 2026 (phone time): "it is meant to be a self improving engine which means wins should increase in volume and size over time and losses should shrink in size and volume. but still maintaining trade volume, wallet growth and self sustaining trading"; "Build 9794".

Before: R254 held every threshold at its starting value and nothing learned. After: each LIVE buy is matched to the 3 nearest earlier closed coins of its setup (on its own facts at the buy); all stopped before +5 % waits; each failure cuts a quarter of the stake and each run past +25 % gives it back; a winner's survived dip widens the doctrine stop (stake shrunk to keep the SOL at risk). Every run's report compares its named wins and losses with the run before and flags smaller wins, deeper losses, fewer wins, more losses or fewer trades an hour. On today's 34 trades: ywrgG12D waits, CBXQ4kVP and CLuLCwPt at three quarters, D2RVGRk1 full. Downside: a setup's third coin after two stopped coins is not bought even when it would have run.

## R258. The safety check never reads the holder list on the decision thread (5.0.9796)

Owner, 28 December 2026: "those CPU heavy processes need to be flipped to rust asap"; "ok go".

Before: TokenSafetyChecker.check read the top-holder list itself, 23 reads holding the decision pass 97.4 s in his 16:20 sample. After: it uses the cached read or asks for one behind the check; a report made before the read landed is redone once it lands. A live buy still waits for the chain read at the pre-trade gate. Downside: a coin's first safety report can show its holders unknown for the few seconds until the read lands.

## R259. A paired coin with a fresh chain price does not wait on the pair host in the decision pass (5.0.9797)

Owner, 28 December 2026: "ok go".

Before: only a fresh curve coin skipped the Dexscreener pair read; every other coin waited on it in the pass (18 reads, 27.6 s in his 16:20 sample). After: a coin paired once whose price is a chain reading under 5 s old uses its cached pair or asks for one behind the pass. Open positions, never-paired coins and provider-priced coins are unchanged. Downside: such a coin's liquidity and pair metadata can be up to one batch-lane round old.

## R260. Last run's hosts are held DNS answers at start, refreshed at once (5.0.9798)

Owner, 28 December 2026: "ok go".

Before: the DNS cache started empty, so the first call to each host waited on the system resolver (76 cold lookups over 63 hosts, slowest 8,988 ms, in his 16:20 report). After: the newest 256 hosts and answers are kept in the app's files, loaded at start and refreshed behind the call at once; only a host the app has never named waits. Downside: an address that changed since the last run is served once before its refresh lands.

## R261. No pooled exit book decides a coin (5.0.9799; amends R131 and R250)

Owner, 28 December 2026: "0 averages should have influence. aggregate data and scoring is banned"; "it cant go backwards the longer it runs".

Before: the runner bank's climb level could come from all operator sales pooled (R131/R250), the lane regret book could stretch every coin's underwater horizon, the layer's first-minute mean set an early-death cut, and the ShitCoin lane's scratch streak doubled its flat cap. After: +25 % net climb bank, 45-minute underwater horizon, -1.5 % cutoff, no streak multiplier; the ratchet refuses any new call to those books. On today's reports none of them was active yet, so no coin changes; they would have started moving coins later in a run.

## R262. A missed runner names its refusal and the lane that gave it (5.0.9801)

Owner, 28 December 2026: "the pipeline should show its still missing most trades completely. thats a regression and a new error".

Before (5.0.9778): a runner decided by another lane was "unverified, split lanes", with no refusal (35 of 94 runners on 28 Dec). After: it shows the furthest stage it reached and the refusal, tagged with the lane that gave it.

## R263. Speed is measured from the buy or sell decision to its landing (5.0.9801)

Owner, 28 December 2026: "the probation wait doesn't count"; "its only once a buy or sell decision is made. thats where i want it super fast".

The report's acceptance line is the buy ticket or sell trigger to its confirmation on chain, target 5 s. The time a coin is watched before its decision is shown as that and is never a speed fault.

## R265. At its own high a live buy needs buyers arriving (5.0.9805, amends R237, brings R227 back for the top)

Owner, 28 December 2026 (phone time) 22:48, on 5.0.9803 with the trade stream back: "immediately gone back to buying tokens that are immediately in negative the moment it hits my wallet"; 22:54 "all now" to the fix put to him: buying at a high only with buyers arriving.

A LIVE buy of a coin at 0.95 or more of its own whole-life high (CoinLife9603, R174) waits, at the admission and again before signing, while its own trades show it stalled at that high, fewer than 3 buys or no more SOL bought than sold in its flow window, a fresh turn, or no 10 % pullback from the top. A coin under 0.95 of its high is held by none of this. The chart's green or red direction still refuses nothing (R237).

Evidence: 94gHQf bought at its high with 0 buys in its wave, -13.2 % open; 8pyD4T bought stalled at its high, -3.3 %. Kept: 613w3AVZ, bought 11 % under its high with sellers ahead, +33.5 %. Downside, owner-accepted: CM8HcX49 (+0.5 %, at its high, one buy) waits.

R243 amended in the same build: the hardly-traded refusal holds until the coin's own trades change (a newer read that it trades, or its own tape trading). It lapsed a minute after its read, so E9TE8T was refused at 22:43:38 and signed 81 s later on the same facts (-7.1 % open).

## R266. The protected replay, and every live buy keeps its tape (5.0.9805)

Owner, 28 December 2026 22:50: "we cant keep building blindly over what is working without preserving it"; 22:54 "all now".

Every build replays each coin of ci/protected_winners_9805.json through ChartDirection9607.verdict9805, the function the LIVE admission and the send use (Aate9805ProtectedReplayTest). A protected winner whose verdict changes, or a locked loser that would be signed again, fails the build. Coins are only added: each one's mint is pinned in ci/locked_rules.json. Every LIVE buy keeps the coin's own prints from 10 minutes before it to its close (BuyTape9805), saved beside the report as aate_buy_tapes_9805_*.jsonl.gz, so a winner the owner confirms is added with its whole tape.

Winners: 613w3AVZ +33.5 % and CM8HcX49 +0.5 % replay from their buy rows; 8LfGm2V7 +42.4 % and CBXQ4kVP +20.8 % had no chart read kept and replay once taped. Losers locked: 94gHQf, 8pyD4T, 2H3oWMkN, E9TE8T. The replay covers the at-top and quiet reads, not the whole pipeline or the exits; exits replay once the tapes exist.

## R267. No stage read, no buy; the stage is read at the buy, the hold and the sell (5.0.9806, amends R168)

Owner, 28 December 2026 (phone time) 23:14: "we have to have setup and stage at time of buy, during hold and at time of sell. keep going on all items".

A LIVE meme buy whose lifecycle stage is unread waits unless its launch phase is read. No record, advisory, pick or the paper mirror stands it aside. The coin's stage is read again while it is held and at the sell, and the SELL row carries the buy's, the hold's and the sell's stage with the buy's setup.

Evidence: 94gHQf (stage UNKNOWN, -16.6 %) and 2H3oWMkN (UNKNOWN, -0.3 %) were bought live on 5.0.9803. Owner-chosen downside: CM8HcX49 (+0.5 %, UNKNOWN) waits. 5.0.9590's reason is kept: a launch seconds old (63hc4n3M) is read by its launch phase.

## R268. No group record refuses a live coin (5.0.9806, completes R194)

Owner, 28 December 2026 23:03: "the gates that let them thru are build totally wrong. probably on aggregate data".

The live edge gate's 8536 verdict (no group this coin belongs to is proven, or every source that found it has a losing pooled record) is filed on its record and never refuses a LIVE coin. A certified per-coin negative of this coin still binds. Evidence: it refused humanslop at MOONSHOT on 28 December; the report lists it +507 % after.

## R269. The governor reads no pooled record (5.0.9806)

Owner, 28 December 2026 23:03, and his standing rule: "0 averages should have influence".

The live confidence governor always applies BASELINE size and floor. The state the pooled record of recent closes would have chosen is printed beside it on the LIVE ENTRY AUTHORITY line. The case book contributes no sizing adjustment (R257 as amended in 5.0.9880).

## R270. A running coin is held past its green exit while its own buyers arrive (5.0.9807)

Owner, 28 December 2026 (phone time) 23:22: "wins are still way to fucking small". His bar: 25 % to 200 % a trade after costs.

When the profit-lock floor or the per-coin trail is due on a LIVE position in profit, the sale waits while the coin's own last minute shows buyers arriving (more SOL bought than sold, 55 % or more of trades buys, 3 or more distinct buyers, a buy in the last 15 s) and the position is above its own last higher low. The first mark that shows either break sells. A position at or under entry is never held. Stops, safety and hand sales are unchanged.

Evidence (10:47 PM report, each coin's own trades): CBXQ4kVP sold at +22.1 % with 141 SOL bought against 117 sold in the hour after, then x4.78; 4wDAvK (+20.6 %) and 7zkB5M (+13.3 %) sold with buyers still ahead. Cx6gJ9 sold at x2.39 with sellers ahead, so nothing here holds it. The minute flow at each sale was not saved, so these exits replay only once their buy tapes (R266) exist. Downside: a held coin can turn faster than its last minute shows, and give back more than the floor would have kept.

**R270, 5.0.9809 addition.** Owner, 28 December 2026 23:30: "the paper meme trader used to hit wins into the thousands of per cent so what evers killing huge trades is everywhere". The same hold applies to the shared green floor every hold reads (GreenFloor8363.breachedFor8363: RunnerGrab7967 and LifecycleHold8065, paper and live) and to the runner doctrine's ladder rungs and trails. Every bot-made live win of 27 and 28 December closed on that floor (best +20.8 %).

## R271. Live binds no door whose subject is a group's record (5.0.9810)

Owner, 28 December 2026 23:07: "l9cks and all the trading tools work in paper fine. what the fuck mate"; 23:30: "the paper meme trader used to hit wins into the thousands of per cent so what evers killing huge trades is everywhere".

Before: live's admission bound learned doors through recordDoor9256 (stage at the high 8545, launch stage 8559, native opinion 8536), and LiveEdgeGate7877 refused on the lane playbook's and stage sheet's pooled priors (PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948 refused 12 on 28 Dec). Paper binds none. After: none of these refuses a live coin. The coin's own reads keep refusing: R265, R267, R243, holders, safety. Downside: live now takes the coins paper takes, with real fills and costs. Test: Aate9810LiveRunsPaperDoorsTest.

## R272. Cortex sizes nothing from pooled records; the nearest named coins run in Rust, off the loop (5.0.9811)

Owner, 28 December 2026 23:53: "rebuild both in rust"; 23:56: "they should just train on the out of trading loop cycle and be full redesigned so they are of actual benefit ... trust it the same and flip to rust".

Before: Cortex7885.convictionMult sized a live stake up to 2.5x from pooled lane and evidence records, and CaseBook9794 joined closes and scanned up to 3,000 cases in Kotlin inside each buy decision. After: convictionMult is 1.0; the case book's upkeep runs on its own thread and its nearest-coin search runs in native/aate_core (cases.rs), checked against the Kotlin reference every 16th answer. As of 5.0.9880 those matches remain diagnostic only (R257). Test: Aate9811CaseBookNativeTest.

## R273. Cortex's exits and the stop learners decide nothing from pooled records (5.0.9812)

Owner, 28 December 2026 23:56: "they should just train on the out of trading loop cycle and be full redesigned so they are of actual benefit ... trust it the same and flip to rust".

Before: CortexExit7897 held and sold positions on a lane's pooled forecast record, and stops came from the lane's pooled path stop, the lane tuner's multiplier and the key profile's pooled winner dips. After: the hold is the coin's own buyers (RunnerHold9807), the forecast sells nothing, and the stop retains its plan or lane base, with no widening by named neighbours as of 5.0.9880. Downside: a stop the pooled learners had widened or tightened is back at the lane's base. Test: Aate9812CortexExitsPerCoinTest.

## R274. A Settings switch decides the whole pump.fun trade stream on mobile data (5.0.9813)

Owner, 28 December 2026: "its fine extremely mobile data heavy again. over 50 gig in 48 hours"; asked whether the whole stream should run on mobile, he answered "A switch in Settings".

Before: the free node's whole pump.fun trade stream (about 24 MB a minute) ran on every link, with Helius's copy behind it. After: Wi-Fi always runs it; on mobile data it runs only with the switch on (default on). Off on mobile, the held and near-decision coins keep their own streams and launches are still heard on the create-signer socket. R06 and R198 amended. Downside: off on mobile, a coin the bot is not already following is not taped from its first trade. Test: Aate9813WholeStreamMobileTest.

## R275. Each coin's last-minute buyer flow is read in Rust (5.0.9814)

Owner, 28 December 2026: "rust work first then changes after"; "work thru the full list".

Before: BuyerFlow8666.calculate built a HashMap of wallet objects for each read. After: the same numbers come from native/aate_core flow.rs on reused arrays, checked against the Kotlin every 16th answer; one difference puts the Kotlin back for good. Downside: none in the verdicts (identical to the bit on 20,000 books). Test: Aate9814BuyerFlowNativeTest.

Changed in 5.0.9822. Owner, 28 December 2026: "trust it the same and flip to rust"; "make sure its cleaning out bad code conflicting patches etc as it goes". Before: the Kotlin kept a Print object per swap, copied the book per read, packed it for Rust and ran itself beside the Rust. After: the coin's rows are one primitive store and flow.rs reads them in place, the live view and the research evidence in one pass; the Kotlin read, the packing and the parallel check are gone. Downside: if the library does not load there is no buyer view (counted), not a Kotlin one. Test: Aate9822BuyerFlowStoreTest (every read identical to the 5.0.9819 store).

## R276. A buy needs the coin's own buyers in its current wave, on every door (5.0.9816, amends R237 and R265)

Owner, 29 December 2026 01:21: "still blocking everything and buys are in the wrong wave. how hard is too literally just get back to behaviour that was already shown to be working???"

Before: no buyers, no tape, a stalled high and a fall waited only at 95 %+ of the coin's own high, so C44Mhq (NO_TAPE, 0.85, -24.0 %) and OBLIT (RED, 0.89) were signed. After: they wait at any height; a fall passes once its own wave shows buyers reclaiming; a dip with buyers arriving (613w3AVZ, +33.5 %) is bought. Downside: a rising coin whose trades are not on the tape yet (6oC6iD, 27 Dec) waits until its trades are read; they are asked for at once. Test: Aate9805ProtectedReplayTest, Aate9762ChartGateRemovedTest.

## R277. A report Save exports only the coin grades that are new since the last Save (5.0.9817)

Owner, 28 December 2026 (his plan, relayed from the main chat): the report Save exports only what's new since the last save.

Before: every Save read the whole permanent coin grades table in key order and wrote it again (15.0 s of the 33.3 s CPU sample at 29 Dec 00:44). After: every write numbers its row (changed_seq); a Save writes the rows above the last landed Save's mark, with a first line naming the store and the range, and moves the mark only once its file is saved. Downside: one Save's file holds only that Save's new rows; the whole table is the chain of files, which the range line and the file name make checkable. Test: Aate9320CoinGradePersistenceTest.every_new_row_and_every_settled_row_takes_the_next_change_number_9817.

## R278. pump.fun's buy-and-burn after graduation is not buyers arriving (5.0.9819, part of R276)
For 5 minutes after the bot first sees a pump.fun coin graduate, its trade wave counts no buyers (its sellers stay), because pump.fun's own BOOST buy-and-burn fills that window. Mayhem coins, which get no boost, are read as they are. Owner, 28 Dec 2026: "buys are in the wrong wave". Check: Aate9819BoostIsNotBuyersTest.

## R279. A paper coin rides the same one exit as a live coin (5.0.9820, amends R100)

Owner, 28 December 2026 23:30: "the paper meme trader used to hit wins into the thousands of per cent so what evers killing huge trades is everywhere".

Before: CoinExit9452 owned only LIVE meme positions; on a PAPER position about a dozen older exit layers raced, and the first to fire sold it (00:41 report: RAPID_TRAILING_STOP x15, RUNNER_GREEN_FLOOR_8363, TICK_PROFIT_LOCK, PEAK_CAPTURE_TRAIL_6394, CHART_STOP_7950, SETTLE_MFE_FLOOR). After: a paper coin is owned the same way as a live one (stop at -R from its own swings; on a runner lane the doctrine ladder and trail, held while its own buyers arrive; every other ordinary exit held at both sell doors). Safety, catastrophe and the lifecycle hold pass. Downside: a paper loss now runs to the coin's own -R line (15-25 % on a runner lane) instead of the tighter paper fluid stops, as a live loss does. Test: Aate9820PaperRidesOneExitTest.

## R280. No pooled grade sets a live runner's trail line (5.0.9821)

Owner, 23 December 2026: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule".

Before: the live doctrine trail kept 70 % of a 2x+ peak, a share chosen by LaneExitGrade8888's grade pooled across each lane's coins (SHITCOIN n=623) or 9669's default from the same pool. After: every doctrine position keeps the 9060 doctrine's own 55 % (from 2x: max(1.5x, 55 % of the peak multiple)), held above that while its own buyers arrive (R270). Per coin (14 Dec match on each runner's own trades): XRPUP dipped 36 % then ran 1,700 %, Funny 1,703 %, RICK, uinhim and EED2GB all needed a wider give-back than 30 % to be held into their runs. Downside: a coin that turns at its peak and falls straight gives back up to 45 % of its peak multiple instead of 30 %. Test: Aate9135LaneKeepWiredTest.

## R281. A sniper-heavy launch waits for its snipers' exit, never refused outright (5.0.9823)
A pump.fun launch with snipers on 10 %+ of supply is not refused: it waits until its own tape shows the snipers' exit bucket (sellers won) and a later bucket where buyers won with the price held above that bucket's low, then is admitted like a clean launch; R276 still needs its buyers at the call. Owner, 28 Dec 2026: "buys are in the wrong wave"; research §7 (NORA, RIGZ, Pumpdit). Check: Aate9820SnipersWaitTheirExitTest.

## R282. The meme families that fired on a coin's own tape are its setups at admission (5.0.9825)
A MemeStrategies8546 family that fired on the coin in the last two minutes is one of the coin's fired setups at admission (NO_SETUP, DUMPING reversal and the named-setup check read it). No pooled record decides it. Owner, 29 Dec 2026 02:23: "ensure the already built trading tools are actually put to use". Check: Aate9824FamiliesAreTheCoinsSetupsTest.

## R283. A launch's first block comes from the bot's own decoded trades, for every reader (5.0.9826)
A pump.fun launch whose create transaction the bot folded has its first block (its creation second: what each wallet acquired in it, whether it sold after and how soon, and the first ten traders) read from its own trades by the same classification the Helius scan uses, and every reader of the bundle analysis gets it: the safety report, the lanes, the Cortex voters, the playbook and the learners. The paid scan is asked only for launches the tape did not see from birth, and a held paid scan stands first. A safety report made before the first block was readable is redone once it is. Owner, 28 December 2026: "ensure tbe already built trading tools are actually put to use". Before: bundle, firstBlockSupply and firstBlockBuyers reached 0 % of 14,443 decisions (29 Dec 01:16). Downside: the tape's first block is the creation second, which spans two or three slots, so it can hold a wallet the slot read would not; the readers' bands were set on the slot read. Test: Aate9826FirstBlockFromTapeTest.
 Changed in 5.0.9838 (R295): both producers pass the coin's supply, so a pump.fun first block reads as a share of its billion tokens.
## R284. Buyers arriving are distinct wallets, at admission and at signing (5.0.9827, part of R276)
When the coin's signed prints include one from the last minute, its wave's buyers are at most that minute's distinct buyers: one or two wallets pumping is no buyers, and the buy waits. The same read, with the graduation boost (R278), runs at admission and at signing. Owner, 29 Dec 2026 01:21: "buys are in the wrong wave"; cheat sheet #8. Check: Aate9826BuyersAreWalletsTest.

## R285. Each DexScreener list endpoint draws on its own budget (5.0.9828)
The pair, token and search reads share one DexScreener budget; each list endpoint (token profiles, token boosts, community takeovers, ads, metas, orders) has its own, under the 60 a minute DexScreener states for each; a 429 on a list endpoint rests that endpoint only; a websocket handshake is never charged. Owner, 28 December 2026: "ensure tbe already built trading tools are actually put to use". Before: every trend, ad, profile-update and Dex Paid read was a bulk call on the pair lookups' bucket and was refused (29 Dec 01:16: bulk refused 1,783 of 1,873, provider 429s 0; eight learner columns at 0 %). Downside: up to 50 more DexScreener calls a minute per list endpoint when callers ask for them. Test: Aate9828DexListBudgetTest.

## R286. The creator's record is the bot's own, and the SOL trend outlives a restart (5.0.9829)
When Helius holds no creator report, the playbook frame and the Cortex voter read the coin's creator from the launches the bot itself decoded, as of the coin's birth: tokens created as prior launches plus this one, the rug rate as the share of prior launches the creator dumped (unobserved with none), and a known rugger after two dumps. The SOL trend's minute samples are saved and read back after a start. Owner, 28 December 2026: "ensure tbe already built trading tools are actually put to use". Before: devTokens, devRugRate, solChg1h and solChg24h reached 0 % of 14,443 decisions (29 Dec 01:16), so CLEAN_DEV_LAUNCH could never fire. Downside: the record counts only launches this phone saw, so a creator active before the phone watched reads as newer than it is. Test: Aate9829CreatorAndSolTrendTest.

## R287. Every Helius Sender send asks to avoid sandwich-linked validators (5.0.9830)
The Sender endpoint carries `mev-protect=true` beside `swqos_only=true`. Owner's goal list item 4 (29 Dec 2026 02:33: "we shall call everything in motion currently our current goal list"), research 1.5 (Helius docs). Check: Aate9477SenderMigrationTest.

## R279 amended (5.0.9831). Paper keeps its own exits again

Owner 29 Dec 2026 02:29 (Brisbane): "the sliding profit locks only run in paper. alot of it only runs in paper theres still hundreds of features tools setups tactics cheat sheets that are already built and function but sit dormant".

Before (5.0.9820): CoinExit9452 owned paper positions as well as live ones and held every other ordinary exit at both sell doors, including paper's sliding profit lock. After: CoinExit9452 owns live positions only (R100); paper's sliding profit lock, peak capture trail, give-back lock, moonbag slices and the other 500 ms monitor exits sell paper as before 9820. Test: Aate9831PaperKeepsItsExitsTest.

## R288. A green live coin sells with paper's profit exits (5.0.9831, amends R100 and R103)

**5.0.9880, R270 and R288.** The two whole-position runner trails check continuation before the generic green pass. The early quarter, six-times bank and green partial rungs retain their own dispatch. Only a fresh, matching live lot in profit over its entry charge with current signed demand can delay a whole trail. A delayed sale can give back profit. A stale reading releases that delay. See Aate9807RunnerHoldTest.

Owner 29 Dec 2026 02:29 (Brisbane): "the sliding profit locks only run in paper. alot of it only runs in paper theres still hundreds of features tools setups tactics cheat sheets that are already built and function but sit dormant".

Before: on a live coin CoinExit9452 held every ordinary exit, paper's profit exits included, and without the verified net return the 500 ms monitor's peak lock and the sweep's peak lock compared NaN (29 Dec 01:16 report: live floor offers=0, NO_VERIFIED_RETURN). After: while the coin is green, the profit-side exits paper sells with (peak lock, peak capture, take-profit and spike slices, green floor) sell a live coin too, every lane's rungs and scalp exit are offered, and without the verified return they read paper's mark and peak. The loss side stays CoinExit9452's. Downside: exits race on a green live coin as on paper. Test: Aate9831LiveSellsWithPapersProfitExitsTest.

## R289. Every line of the per-coin exit moves with its coin (5.0.9833, amends R100, R103, R109, R257)

Owner 29 Dec 2026 02:23 (Brisbane): "they need to move fluidly with each coin"; 02:23: "ensure tbe already built trading tools are actually put to use".

Before: R = 3 x the coin's median 10 s move clamped to 8-15 % (doctrine lanes: from 15 % up to 25 %), 12 % until three closes; break-even after +R; half at +2R; trail max(R, 30 % of the peak gain). After: R is the wider of 3 x its own move and its deepest recovered dip plus one move, never under its own pre-buy minute chart's room, with no fixed floor or cap and no neighbour adjustment as of 5.0.9880; from +R the line is the higher of its own last swing low and its peak less R; half at +2R; trail and half wait while its own buyers arrive (R270). Downside: a coin with deep past dips gets a deep stop (the catastrophe net still sells at -30 % after 60 s). Test: Aate9452CoinExitTest.

## R290. Every Sender send carries Jito's anti-front-run key (5.0.9834)
The Sender envelope adds a read-only `jitodontfront…` key to its tip transfer, so Jito's block engine refuses a bundle that puts another transaction ahead of ours. Owner's goal list item 4 (anti-sandwich sends), 29 Dec 2026 02:33; research F2. Check: HeliusSenderEnvelope7250Test.

## R291. The distribution window sells the coin (5.0.9835)

Owner 29 Dec 2026 02:44 (Brisbane): "fix everything you find along the way"; goal list item 9 (distribution exit).

Before: no exit read the coin's buy and sell flow by window; after big runs the heaviest even window (pumpers selling into late buyers) passed unsold, e.g. ORBITCOIN 84 SOL bought / 100 sold after x16.9, then x1.48. After: on the coin's own trades in 30 s windows, after a 3x run from its tape low, the heaviest window with sold at least 90 % of bought sells half, sellers winning sells all, and the rest sells when the next window closes below it. Paper and live. Downside: a heavy even window mid-run can be a handover, not the top (NORA had several before x25); half is sold, not all. Test: Aate9835DistributionExitTest.

## R292. Sell waits follow the 215 ms block clock (5.0.9836)

Owner 29 Dec 2026 02:44 (Brisbane): "fix everything you find along the way"; goal list item 9 (sell speed).

Before: an unproven sell signature waited 180 s before a new one could be signed, an abandoned live close waited 90 s, a wedged sell unit 120 s, all sized for a 60-90 s blockhash. After: 65 s, 45 s and 40 s, from the measured 213-215 ms mainnet block (150 blocks about 32 s). A double sale stays impossible: past two blockhash lives the old signature cannot land, every new sale is sized from a fresh wallet read, and the signed-transaction ledger still refuses a second order while its row is open. Test: Aate8144SellRouteTest, Aate8189ExitBankingTest, GoldenTapeRegressionTest.

## R295. The volatility, order flow and smart money votes read the coin's own trades, and a first block is a share of supply (5.0.9838)
VolatilityRegimeAI, OrderFlowImbalanceAI and SmartMoneyDivergenceAI, their votes, their Cortex readers and the executor's size shape read one window of the coin's own decoded trades (the last 30 completed 30-second bars, built once per bar); each analyze() is pure on its window and keeps only its last signal, so asking again inside a bar gives the same answer. Nothing feeds them from DexScreener candles. A pump.fun coin's firstBlockSupplyPct is its first block's tokens over its billion-token supply. Owner, 28 December 2026: "check what they actually do and redesigned them so they do what they were built for or actually give a real benefit". Before: the volatility vote always read "Insufficient data"; the flow and smart-money layers read DexScreener candles split by hourly trade counts from four feeders, re-appended on every call; firstBlockSupplyPct read 100 % for most launches. Downside: a coin with fewer than five traded bars in 15 minutes gets neutral reads from these layers. Test: Aate9838CoinTapeLayersTest, Aate9838FirstBlockSupplyShareTest.

## R296. A Jupiter buy is proven on its real pools, never on Dynamic Swap's placeholder (5.0.9839)
The live buy's /swap/v2/build call opts out of Dynamic Swap (`dynamicSwap=false`). Any route step whose ammKey is Jupiter's DynamicSwap placeholder is read as its candidateSwaps: every candidate pool that touches the coin needs its own LP ownership proof, and its venue label comes from the candidate. A Dynamic Swap step with no readable candidate refuses as BUY_ROUTE_DYNAMIC_SWAP_UNREAD_9836 (pending). Source: Jupiter changelog Dec 2026. Owner: goal list item 4, "fix everything you find along the way" (28 Dec 2026). Test: Aate9836DynamicSwapPoolsTest.

## R297. An urgent sale pays for its own coin's crowd (5.0.9839; numbered R296 at push beside the buy worker's R296, renumbered 5.0.9840)

Owner 29 Dec 2026 02:44 (Brisbane): "fix everything you find along the way"; goal list item 9 (sell speed).

Before: every sale paid one network reading over the pump.fun, PumpSwap and Jupiter programs. After: an urgent sale pays the higher of that and its own coin's accounts' high level (curve PDA, pool, mint), read in the background for live positions. Ordinary slices keep the medium price; no fee is ever lower; the 2,000,000 micro-lamport cap stays. Cost: one Helius getPriorityFeeEstimate per live position every 15 s. Test: Aate9839CoinSellFeeTest.


## R300. Each crypto coin decides on its own read (5.0.9842)

Owner 29 Dec 2026 03:06 (Brisbane): "start another one solely on the crypto trader. its meant to trade well crypto. all of it. theres already an inbuilt bridge from sol to usd to allow it to trade everything." / "it also used to trade sol xstocks and other stocks and stopped." / "same as the "paired coins" on pumpfun. still never touches them".

Before: a LIVE crypto candidate that the meme-built expectancy or a learned door refused was admitted only when its lane's paper / twin record, its trend cell's twin record or its strategy's record backed it (5.0.8788, 8806, 8883, 8886, 8910), and a tier/score losing-pattern bucket could hold it to shadow; the wallet lock tested max(size, the doctrine floor) against an in-memory counter. After: the coin's own read backs it: its chart rising over the horizons read or a down day reclaimed, its own buyers leading its last five minutes, those minutes above its own day's pace. The lock tests the size bought, and the crypto lane's deployed SOL is the live book's. Coins: on 28 Dec 19:11 (live) 98 of 231 crypto candidates died on the lock with no live crypto position held; on 29 Dec 01:16 the lane records read none and 32 of 43 reads had no five-minute flow, which still refuses. The volatility layer asked for regimes the module never returns (HIGH, LOW, SQUEEZE) and now reads CALM / ELEVATED / EXTREME and the SQUEEZE pattern. Downside: the trader's own buys are no longer held by a losing lane record; the 4-an-hour cap and -0.1 SOL stop bound them. Test: Aate9842CryptoXStocksPairedTest.

## R301. Each xStock arms on its own history (5.0.9842)

Owner 29 Dec 2026 03:06 (Brisbane): "start another one solely on the crypto trader. its meant to trade well crypto. all of it. theres already an inbuilt bridge from sol to usd to allow it to trade everything." / "it also used to trade sol xstocks and other stocks and stopped." / "same as the "paired coins" on pumpfun. still never touches them".

Before: the legacy stocks trader's entries were switched off every 30 s since 5.0.8797; the xStocks desk ran only while armed or while the phone charged (5.0.9133), and only its daily evaluation could arm it, so it never ran (gecko and quotes never asked, history 0 d); ARMED was one flag for one blended book over ~35 tokens and was lost on restart. After: the xStocks and Hyperliquid desks are live learners (they run unless memory is HARD/CRITICAL); every xStock is graded on its own panel and armed on its own second half; each verdict is saved; live opens only armed coins at their own weight and exposure. Downside: the desks use data and CPU off the charger. Test: Aate9842CryptoXStocksPairedTest, Aate9133EngineBudgetTest.

## R302. A paired curve is priced on its own curve, and only a held paired buy holds the next (5.0.9842, amends R31, R75)

Owner 29 Dec 2026 03:06 (Brisbane): "start another one solely on the crypto trader. its meant to trade well crypto. all of it. theres already an inbuilt bridge from sol to usd to allow it to trade everything." / "it also used to trade sol xstocks and other stocks and stopped." / "same as the "paired coins" on pumpfun. still never touches them".

Before: CurveTruth9352 priced no paired curve (R31); the buy's own curve read stored SOL curves only; a paired buy noted as held when it was BUILT shut every other token-paired buy for 2 h even when it was refused or never sent; failed paired builds were silent. After: a paired curve prices from its SOL-converted row or print while its token side says tokens remain; the buy's own read stores it converted; the hold lasts while the buy is in flight (2 min) or the live book holds it; each stopped build is counted. Coins: C2mSFCWt (paired) qualified at 4.43e-6 USD and ran to 7.25e-6; HjDa1xro (paired with SPCX) +66 % after a CORE refusal. Downside: paired coins now reach every ordinary gate. Test: Aate9842CryptoXStocksPairedTest, Aate9352CurveCoinsReadAsCurvesTest.

## R305. A new high on fading buyers sells the coin (5.0.9844)

Owner 29 Dec 2026 03:19 (Brisbane): "honestly just build all that in rust bro".

Before: no exit read the coin's buyer arrival rate against its own earlier rate. After: in Rust, on the coin's own chart buckets (5 s ... 24 h, the report's path), the first bucket after the buy whose close is a new high, at least 1.3x the close at the buy, with 3+ buys and a buy rate under half the previous bucket's, sells the whole position, paper and live; CoinExit9452 and LifecycleHold8065 pass it. It holds no other exit. Downside: eCash BWJM5M paper sold 1.72x where the fade sells 1.34x; on the 15 trades it fires on in the 27-29 Dec reports AATE's own exit sold first. Test: Aate9844LabEdgesTest.

## R306. A copy farm's third same-cap copy is refused (5.0.9844)

Owner 29 Dec 2026 03:19 (Brisbane): "honestly just build all that in rust bro".

Before: a ticker launched again and again with the same dev buy (hedwig, 2027, tapp, falcon9) was bought like any launch. After: in Rust, the same ticker launched 3+ times within an hour with the opening cap within 1 SOL (over 29 SOL) is refused from its third copy, paper and live, in its first hour. Downside: 2027 FdUW1r7p (3.9x at 70 s) is refused. Test: Aate9844LabEdgesTest.

## R307. In a copy war only the copy with the most early buyers is bought (5.0.9844)

Owner 29 Dec 2026 03:19 (Brisbane): "honestly just build all that in rust bro".

Before: every copy of a new ticker was a candidate. After: in Rust, when a ticker gets 2+ launches inside 20 minutes, the copy with the most buyers at 15 s among those born in the wave's first 10 minutes leads and every other copy is refused, paper and live, in its first hour; a copy in the first 10 minutes waits up to 90 s for its own 15 s buyers. Leaders kept: NORA HBmEsQ, RADIUM Bwt9tT, CASTRO 6FHoeW. Downside: Hedwig 4tEE3K (x5.6) is refused. Test: Aate9844LabEdgesTest.

## R304. A forming run passes live on its own coin's buyers, never its lane's pooled trial (5.0.9845, amends R13)
In PROJECT_SNIPER, MOONSHOT and CORE, a LIVE coin forming a run (its RunnerPlay ticket or RunnerGrab) passes the chase rule only when its own buyers are arriving in its current wave, with no fresh selling turn, and it is not at the top of that wave (ChartDirection9607.runNow9840). A lane's trial record never passes or refuses a live coin. Every live forming coin joins the trial and is followed on chain to its horizon so it is graded on its own path. The stage read (R267), R276 at signing and safety still bind. Owner 28 Dec 2026: "0 averages should have influence"; "the sliding profit locks only run in paper... hundreds of features... sit dormant"; "any locked rule that is in conflict needs to be changed". Tests: Aate9257LanesGradeOnThePhoneTest, Aate9302FormingRunProofTest, Aate9526SpentMoveWiringTest.

## R308. The runner grab is the coin's own run, not a pooled proven cell (5.0.9846)
RunnerGrab7967 grabs a coin when its forming run is observed on its own chart or trades and its own buyers are arriving in its current wave, not at the top of it. No lane cell's pooled record, proven or losing, and no pooled grab record decides a grab; they are counted and reported. Hard safety and Mayhem refuse; R276 at signing, the stage read and safety still bind. Owner 28 Dec 2026: "0 averages should have influence. aggregate data and scoring is banned"; "hundreds of features... sit dormant". Test: Aate9846GrabIsTheCoinsOwnRunTest.

## R309. The live floor reads a sell quote as fresh as the quote is (5.0.9847)

Owner 29 Dec 2026 02:44 (Brisbane): "fix everything you find along the way".

Before: the live profit floor, its bank and its re-check refused any held sell quote over 5 s old; the quote is stamped when asked and a Jupiter round trip runs over 4 s, so on the 28 Dec 16:20 live session the floor waited on 645 of 645 polls while the same verified return passed the 30 s profit read 356 times. After: they take the quote while it is fresh by its own rule (20 s). The venue's own reserve-read clocks keep 5 s. Downside: the floor can trigger on a quote up to 20 s old; the sale itself re-quotes at send. Test: Aate9847FloorQuoteFreshTest.

## R303. The learner budget runs: every learning job is its own timed slice off the bot loop (5.0.9850)
Each learning job (shadow proof, labeler, exit regret, exit cortex, decision reasons, timing cortex, cortex invariants, launch tape, the label clock's labeler tick) runs on a learning thread inside its own LearnerRuntimeBudgetGuard6441 slice and AllocMeter9261 meter under its own name, with a 2 s budget; one slice per name at a time; the exit-regret tick keeps the rest of its due lots for its next tick once over budget. No learning clock rides inside another job's tick. Owner, 28 December 2026: "they should just train on the out of trading loop cycle". Before: the guard had no caller (slices=0 every run) and ExitRegret7752.tick carried six other clocks, so its 11 MB a run had no owner. Downside: a job that overruns is counted, not stopped, except the exit-regret lots. Test: Aate9850LearnerBudgetRunsTest.

## R310. No buy on a leg past its distribution window until a new base with the coin's own buyers (5.0.9851)
Paper and live: once a coin's own trades show R291's distribution window (after a 3x run, its heaviest 30 s window with SOL sold at least 90 % of SOL bought), no buy is admitted on that leg. A new leg starts from a new base: the coin pulled back below that window's close, made its low and held above it for 4 closed windows, and its own buyers are arriving now (R276's read). Source: the cheat sheet's tactic 1 (NORA, FLOWER, 8LfGm2V7, 2027; 3fgkgq re-bought at $189k, -35 %). Owner 28 Dec 2026: "fix everything you find along the way"; goal list items 5 and 9. Test: Aate9847SameLegTest.

## R311. At its own high, buyers arriving means real SOL bought (5.0.9852, amends R265 and R276)
At 95 % or more of a coin's own whole-life high, a buy (paper and live, admission and signing) needs its current wave to show at least 3 SOL bought and at least 1.5 times the SOL sold; a thinner wave waits as CHART_NOT_GREEN_9607_THIN_BUYERS_AT_TOP_9852. Below its high this read changes nothing. Source: SPEED (-78.3 %, a few buys of 0.29 SOL at its high after the creator's 85 SOL buy) and UMBERFINCH (-25.2 %, 51.4 SOL bought against 37.6 at its high). Owner 28 Dec 2026: "fix everything you find along the way"; 28 Dec 22:54 "all now" (buy at a high only with buyers arriving). Test: Aate9852ThinAtTopTest.

### R311 amended (5.0.9853): no fixed numbers
At 95 % or more of its own whole-life high, the current wave must buy at least at the coin's own pace (its whole tape's SOL bought, scaled to the wave's length) and with a buyer share at least its own whole-tape buyer share. The fixed 3 SOL and 1.5x of 5.0.9852 are gone. Owner (relayed 29 Dec): lines move fluidly with each coin.

## R500. Two sell routes race on one durable nonce, and one at most lands (5.0.9854)

Owner 29 Dec 2026 03:45 (Brisbane): "yes" to the two-route sell race and to opening its nonce account from his wallet once (about 0.0015 SOL rent, refundable if closed).

Before: a pump-first sell sent but unconfirmed blocked every other route until its signature was seen or its blockhash proven dead, up to 65 s. After: every live sell signs on the wallet's durable nonce; when the pump-first sell is unconfirmed, the Jupiter sell goes out at once on the same stored value, and the chain lands one at most (landing moves the value; the other carries the old one). A nonce-signed sell is dead when the account's finalized value has moved on and no RPC has seen it. The account is the wallet's own seeded address (seed aate-sell-nonce), created once, authority the wallet, rent the chain's minimum for 80 bytes (refused above 1,600,000 lamports). Downside: a nonce-signed sell does not expire on its own; it stays able to land until the value moves, so the only other sell allowed beside it is one on the same value. R236 amended: its expiry proof reads the nonce for such a sell.

## R600. The wallet grader runs on its own schedule, and bump bots are left out of every wallet's record (5.0.9855)
SmartMoney8756 is an EngineBudget9133 live learner: it grades wallets on the launch replay's schedule, held back only by HARD or CRITICAL memory pressure, whether or not its grade is armed. A wallet whose traded SOL in a coin is more than 50 times its net position change, over at least six trades, is a bump bot there, and its follows in that coin are left out of its record (window fit and kept ledger). Owner, 28 December 2026: "ensure tbe already built trading tools are actually put to use". Before: the grader ran only while charging and never armed (smartMoney8756 not-run, smartBuyers5m 0 % of 14,443 decisions, 29 Dec 01:16). Downside: one more background evaluation per replay pass on battery. Test: Aate9855WalletGraderRunsTest.

## R700. A paired launch is priced at birth from its own quote side, and every quote pump.fun lists stays priced (5.0.9890, amends R202)

Owner 29 Dec 2026 04:51 (Brisbane): "it has issues with graduation and new pools still and still no "new paired tokens" on pump tuned to crypto and stocks"; 31 Dec 00:05: "yes".

Before: a paired launch with no creator buy was priced from the SOL curve's field, and one whose quote had no rate that second was dropped; quote rates were warmed only after a trade had missed one; pump.fun's QuoteControl list was never read; a paired curve's create depth used the 30-SOL arithmetic; a paired curve had no progress until its first trade, so its first promotion ended NO_PRICE. After: the birth price is the event's virtual_quote_reserves at the quote's rate; the birth's token side is the curve's progress; a launch waits up to 30 s for its quote's rate; every listed quote stays warm; depth is the curve's own real quote reserves. Coins (29 Dec 04:46): 3jJW4yw9 (PUMP) NO_PRICE twice; BTC 9eds7vnM, 5jChmBGz, 3C8UW8bK, SPCX HjDa1xro, B8PUTnCS, 48EEoPTS and PUMP BgaDc5X5, B67cvmiw, 7ADNRVei never decided; 18 of 66 paired launches dropped unpriced. Downside: about 100 more routed price reads every 25 s while the tape runs. Test: Aate9890PairedBirthTest.

## R400. Every watched coin's Jupiter token read every 3 s in one request (5.0.9855)
Each 3 s Jupiter /tokens/v2/search request carries up to 100 watched coins (asked about in the last 2 minutes), the stalest first, at api.jup.ag. Each coin's holders, organic score, top-holder share and 5-minute buys, sells and volumes are kept at their own time; a missing field stays missing. Source: Jupiter's Tokens docs; research top 10, item 8. Owner 28 Dec 2026: "fix everything you find along the way". Test: Aate9854JupiterBatchTest.

## R401. A curve before its first buyers waits and is asked again (5.0.9856)
In a launch lane, a below-floor liquidity refusal on a fresh read of an active, not-graduated pump.fun curve is a wait (LANE_LIQ_UNHYDRATED_DEFER_8140), and the lanes are asked again on the coin's next curve reads; R15's bar still answers then. Pools, graduated coins and established lanes keep the refusal. Source: chill frog +9,703 % / +9,556 % refused at 1 to 3 s with liquidity $1 to $2. Owner 28 Dec 2026: "fix everything you find along the way"; goal list item 3. Test: Aate9856CurveUnboughtTest.

## R146 amended (5.0.9857). A held coin's chart fold may be read by the fuel fade

Owner 29 Dec 2026 05:30 (Brisbane): "Yes, push CI fixes"; 28 Dec: "any locked rule that is in conflict needs to be changed".

Before: "Measurement only: nothing admits, refuses, sizes or exits from a chart." R305 (5.0.9844, owner "ok") sells a held coin on its own chart buckets, read through RunnerChartStore9521.live9521. After: the recorder itself still decides nothing and never reads an exit; FuelFade9844 (R305) is the one reader that sells from a chart fold, off the print and decision path on its own thread. Test: Aate9521RunnerChartWiringTest.

## R402. Each graduated coin's own boost window from its chain events (5.0.9861, amends R278)
A coin's PumpSwap BoostBuyAndBurnEvent / InitBoostEvent, decoded from its own transactions, set its boost window: running while its vault has SOL left and it bought inside 60 s, over when the vault is empty or quiet. That window replaces R278's fixed 5 minutes; a coin with no boost record keeps the 5 minutes. A boost transaction is never a buyer's print on the per-mint or PumpSwap program stream. A boost transaction with no event line is read whole only on Wi-Fi or with the mobile whole-stream switch on (R274). Source: pump.fun's pump_amm IDL. Owner 28 Dec 2026: "fix everything you find along the way"; coordinator 29 Dec, option 1 tied to R274. Test: BoostEvents9857Test.

## R403. A coin past its peak that built a new base with its own buyers is a new leg (5.0.9862, amends R174)
A coin R174 stages PAST_PEAK is not refused LIFE_SPENT_9603 when its own trades show a new base after the highest price its tape holds (pulled back below that window's close, low held 4 closed windows, closing above it) and its own buyers are arriving now (R276's read). Source: 6n4ev4Eu, refused at x9 to x13 after a x37.8 peak, then x187. Owner 28 Dec 2026: "any locked rule that is in conflict needs to be changed"; "fix everything you find along the way". Test: Aate9862PastPeakNewLegTest.

### 5.0.9879 clarification of R265, R276 and R284

Owner 30 December requested per-coin decisions and preservation of the winning runner. A red read requires the wallet-adjusted wave to show positive net buying and no fresh reversal. Keep a live launch's distinct signed wallet proof separate from its volume. A later receipt cannot establish earlier breadth. The opportunity can return through ordinary review. See DATA_MAP 5.0.9879 and Aate9879CoinRepairTest.

R251 sizing clarification for 5.0.9879. Owner on 30 December explicitly prohibits pooled outcomes. Supersede the old source expectations for lane feedback, sample ramps, global Kelly, cold streak, tactic and paper bridge sizing in SmartSizer, buySizeSol, ExecutableEntryAuthority and OrderSizeResolver. The request can change in either direction, including removing protective soft reductions. Account limits, balance stake, liquidity, quote, and finality remain binding. Never transfer a gate reduction on thread reuse. Both modes keep the pooled cost comparison advisory. At the minimum only the current admission or existing exploration slot can proceed to repricing. Never use a pooled result to excuse a moved entry.


### 5.0.9882 owner reaffirmation — R237 restored

Owner, 30 December 2026: "go thru and method8cally fix all issues one by one. repairs must prove qualifying tokens are able to pass gates as they qualify and make trades. we basically keep going in fucking circles dude! the chart gate was killed!!!"

R177, R237, R243, R265, R276 and R311: chart/wave/quiet readings are diagnostic only at common approval and signing; only verified new-launch probation binds here. Retain historical comparison functions and independent lane setup, life, stage, safety, execution and economics requirements. R76: protect live holder-proof requests from background eviction. R179 and R284 maintain their own measured facts without the generic chart veto. R242: request stage and flow evidence via existing reserved read authority. See DATA_MAP 5.0.9882.

### 5.0.9884 owner probation clarification — narrow observation watch

Owner, 30 December 2026, requested longer probation for unstable coins that are bought and then immediately sold. Before spending, an otherwise admitted LIVE ungraduated pump candidate of unknown birth with 1–5 sized executions in its fresh retained tape, first execution observed under 20 s ago and less than the existing 2 SOL demand reference in buys, waits in the existing probation/relook path. This is a deliberately scoped trial, not a chart direction gate and not a claim that a thin observation predicts price loss. A missing tape, known birth, established tape or strong observed flow does not create this new wait. Once parked, require at least six sized executions, a fresh execution extending the originally observed span to 20 s, and signed independent buyer follow-through after the park timestamp. A clock or quote alone cannot qualify the token. Paper/shadow, existing launch rule R233, all hard safety, stake, plan, stop and bank authorities remain. A review grants no order authority. Preserve first-heard clocks, count all delayed/expired cases and compare each affected coin, including profitable and missed ones, before acceptance.

## 5.0.9885 trading path repairs

The owner's 30 December instructions require per-token repairs, preservation of qualifying buys and real protection, and a pre-buy watch on unstable launches. This candidate includes the short observation work on top of main 9884. A wave wait requires observed trading as defined in 9884. The 8018, 8200, 8203, 9138, 9275 and 9455 tests check the updated call order and decision boundaries. The Cortex host fixture now checks both values of signed demand. The final verdict cache separates raw and displayed signals.

* R194, R232, R237, R268 and R271. Allow specialist evaluation without a score-bucket loss veto or a prediction from placeholder features. The 6604, 6605 and 7406 source checks now protect this boundary and retain sniper and rug exclusions. The named native event must pass its original trigger, critical inputs, measured size and cost checks. Three signed buyers with current demand on this mint may answer a generic WAIT. SELL, hard refusals and independent route checks stand. The chart direction remains advisory. A lane-local allocation refusal cannot consume the other lane's decision.
* A short observation measures actual execution span. A sale or a clock tick cannot release it. Signed follow-through with sustained net buying can release the watch, including an earlier strong net inflow of at least 2 SOL with the most recent buy after the last sell. Sparse unknown-birth or brief sell-led activity can wait. The observation grants a review only.
* R200 and R251. Keep the existing maximum risk, wallet and position caps. A measured native promotion carries only for the exact current proof and still needs full repricing at the minimum. Skip optional headroom above the stake. Label route minimum exceptions separately. Unrelated cohort loss is neither a quoted cost nor a deduction.
* Keep source observation and receipt clocks separate. A pending input owns its own completion. Do not consume a holder wake for missing evidence or duplicate a subscription awaiting acknowledgement. A changed price or recovered demand may prompt a bounded review without reopening first-heard time.
* Freeze the lot's usable stop seed at entry. One-way micro drift cannot infer a tight stop. Preserve catastrophic protection, exact quote quantity and lot, bank and trail. Stop comparisons may use a current executable net quote, with the gross mark retained for route retry. Deduplicate receipts and losses by lot. A genuinely newer confirmed run can earn another review without a pooled veto.

These changes can alter which token is reviewed first, delay a thin launch, allow a weak generic score through on its own evidence, or change the first stop. Hold the existing safety, adverse, winner and partial-sale controls. No additional order authority is granted. Real fills, missed-token upside and after-cost performance remain open until observed.

R237, R265, R276 and R311 reflect main 9884. Direction alone and unobserved waves cannot hold. Only observed trade evidence can activate the late same-run, insufficient buyers and near-high wave waits. Keep the independent launch probation. The original 9882 pins conflicted with main. The 9884 observed-wave tests retain positive and adverse controls at approval and signing. Admission accepts only known execution wait reasons. A raw direction string such as the 9678 BTCC control cannot become a wait when passed directly.

The 30 December owner review also covers the 25% runner bank, cost diagnostics, hunter handoff and disconnected gates. A queued or locked bank retains its original trigger across higher marks. A failed unsent offer can retry after release. Expired, under-level, changed-lot and already-sold controls still apply. A busy lock can defer a new offer. Preserve whole-position protection throughout. Report the actual cost margin. Keep unearned discoveries separate from entry authority. Retire nine uncalled gates from the APK and preserve the seven used in historical tests as fixtures. The disconnected classes supplied no live veto and removing them grants no approval.

## 5.0.9886 opening and protective exit mechanics

On 30 December the owner reported rapid losing round trips and asked for profit locks while positions are green. Preserve the existing buy path, permissions and maximum risk. During repricing an underwater print that has never been above the tighter line can remain at its previously armed stop while flat or improving. A first observation, an actual fall through either applicable stop, a prior crossing and emergencies still act. A confirmed half freezes the active risk. Decimal take and trail labels retain the risk used by the decision.

R138 retains its signed trigger rule and counts the separate proved entry charge on the same untouched lot. A red sale still has protection. Accept one exact red suffix with the same terminal proof. Below the existing +20% runner tier, after the first minute, the runner floor can keep R229's 65% of the gain above the known entry charge only when the existing fee-covered floor is armed and fresh distinct held quotes have stayed above the target for at least one 10-second bar. A higher target, dip or expired gap restarts confirmation. Never lower an armed level. Strong buyer continuation, exact pre-send checks, the existing quarter bank and independent exits remain in force. This can surrender later upside after a pullback. Neither a time-only hold nor a profitable fill is implied.

A first eligible unsigned emergency swap build transport failure can use the unused serial rescue in the current lease. Never retry an ambiguous signed sale or downgrade owner, size, slippage, proceeds, quote or cancellation protections. Keep signed terminal setup reporting separate from speculative labels. No new entry veto or price direction test.

## R601. The watched-wallet stream carries only the keys and balances its readers read (5.0.9887)
HeliusEnhancedWS subscribes the watched wallets at the "accounts" detail level, and both readers (HeliusPushSwapParser7277, HeliusCadence8361) read the account keys through TxShape9887 in either shape. A frame without the SOL and token balance lists puts the subscription back on the full shape once. Owner, 29 December 2026: "new pipeline. looks heavily congested still and over blocking and veto". Before: full parsed transactions, 604 MB allocated in 528 s by the socket handler (119 KB a frame), 52 MB of watched-wallet frames in 528 s. Downside: if Helius ever drops a balance list from this shape, one frame is read in the old shape before the fallback. Test: Aate9887WhaleAccountsShapeTest.
Amended 5.0.9900: a frame with no status meta does not move the subscription; only a frame whose meta lacks a balance list returns the stream to full (5.0.9894 test run: a meta-less whale notification retired the live subscription).

## R501. Other layers' trails sell at the coin's own line (5.0.9888)

Owner 29 Dec 2026 02:23 (Brisbane): "they need to move fluidly with each coin".

Before: on a green live coin the live profit floor sold at a fixed share of the peak gain (65 %) and the rapid trail at its lane's learned width, ahead of the per-coin trail (R289). Gd4z3p, the first live trade: peak +108 %, sold at +56 %, then +475 % over the buy. After: such a full sale waits while the coin is above its own line (peak less its own R, or its last swing low); below the line it sells as before. Only on the coin's own fresh marks and at least three of its own 10 s closes. Downside: a coin whose own R is wide gives back more before these trails sell. R130 amended.

## R404. A graduation names its pool and its opening reserves (5.0.9889)
When pump.fun's migration event is heard, the coin's PumpSwap pool, quote and opening reserves are taken from the event itself: the pool is the coin's canonical pool from that second, a SOL-quoted coin is priced and given its pool's SOL side as liquidity at once, and it is admitted without waiting for an indexer. The DexScreener wait only covers a graduation heard without the event. Owner 28 Dec 2026: "it has issues with graduation and new pools still"; "look at the pumpfun pumpswap pumpirtal and raydium dex etc documents on them". Test: Graduation9887Test.

## R930. One live chart verdict; a read silence is seen (5.0.9891)

Owner 30 Dec 2026 14:07 UTC: "chat gpt broke it repeatedly. any good t4ading behaviour is fucking gone"; 14:25 UTC: "start all 5 now".

Before (5.0.9884 to 5.0.9889): the live gate counted a coin's trades as seen only when SOL traded in the window, never held a falling coin, and CI replayed a different, unused function, so the locked losers 94gHQf, C44Mhq and 6tnF34 would be signed again with CI green. After: the admission note, the signing door and the protected replay use one verdict (verdict9805 = executionWait9884). A flat silence on a coin is seen and its no-buyers wait applies; a quiet tape while the price moved is unread and holds nothing (6oC6iD, HRgXGX stay free). A fall waits unless the coin's own buyers reclaim; the stall at its high and a fresh selling turn wait at any height (R276); sellers ahead at the top is not a top wait (R265). Colour alone never waits. Amends R237, R265, R276, R311.

## R920. No setup means nothing fired on the coin (5.0.9892, restores 5.0.9793)

Owner 31 Dec 2026 00:05 (Brisbane), to the code review against known-good 5.0.9793: "any good trading behaviour is fucking gone"; 31 Dec 2026 00:25: "start all 5 now"; 28 Dec 2026 23:43: "lock known good code and trading logic and build forward off that when identified". A LIVE coin at stage NO_SETUP with no supported record is refused only when no setup fired on its own frame (any lane setup executable on it, its lane pick, its native name, or R282's families). 9885 had asked the chosen setup itself to be among them. Source: 613w3AVZ, bought by 5.0.9793 at stage NO_SETUP on HIGHER_LOW_PULLBACK, +33.5 %. Downside: a coin whose menu pick did not fire but another setup did is admitted on that other setup's firing. R229 stands. Test: Aate9892Restore9793Test.

## R921. A runner is held on its own minute as 5.0.9807 read it (5.0.9892, amends R270)

Owner 31 Dec 2026 00:05 (Brisbane), to the code review against known-good 5.0.9793: "any good trading behaviour is fucking gone"; 31 Dec 2026 00:25: "start all 5 now"; 28 Dec 2026 23:43: "lock known good code and trading logic and build forward off that when identified". RunnerHold9807 reads the coin's own one-minute flow (BuyerFlow8666.read): more SOL bought than sold, 55 % of the SOL bought, three distinct buyers, a buy in 15 s, above the position's own higher low. The doctrine hold reads the lot's verified net when a fresh held quote gives one (an entry fee that eats the gain releases it) and the coin's own price on entry otherwise, so paper holds again. 9880 had read only signed, timed, live-socket prints, asked a second 55 % share of the trade count, and sold whenever no verified quote was in hand. Source: CBXQ4kVP, sold at +22 % with buyers ahead, then x4.78. Downside: a few large buys can keep a hold while many small sells come in; an unsigned provider print counts. Test: Aate9880MemeExitTest, Aate9892Restore9793Test.

## R922. Every lot's stop starts from its own pre-buy room (5.0.9892, restores 5.0.9793 for paper)

Owner 31 Dec 2026 00:05 (Brisbane), to the code review against known-good 5.0.9793: "any good trading behaviour is fucking gone"; 31 Dec 2026 00:25: "start all 5 now"; 28 Dec 2026 23:43: "lock known good code and trading logic and build forward off that when identified". A lot's stop seed is its own seal's, in its own mode (paper or live), frozen at entry; a seal without one reads the coin's own closed pre-entry minute bars once. 9885 read a LIVE seal only, so paper lots started from the default R. Downside: a paper lot whose seal had no chart reads its bars at its first close, not at the buy. Test: AateLotExitAuthorityTest.

## R923. An unknown-birth launch waits only for its first wave (5.0.9892)

Owner 31 Dec 2026 00:05 (Brisbane), to the code review against known-good 5.0.9793: "any good trading behaviour is fucking gone"; 31 Dec 2026 00:25: "start all 5 now"; 28 Dec 2026 23:43: "lock known good code and trading logic and build forward off that when identified". A launch parked by ShortObservation9884 (unknown birth, thin first minute) is released when its first wave comes: R233's trigger, 2 SOL more bought than sold after its opener, on its own tape (ChartDirection9607.moneyCame9751). It is not parked if that wave already came. A tape whose start was not heard keeps 9884's release (six prints over 20 s and new signed buyers). Downside: a launch that gets 2 SOL net in and is then sold is bought on the next ordinary re-look with every gate standing. Test: Aate9892Restore9793Test.

## R910. An unread own tape waits for the next print (5.0.9893)
A lane below its bar while the coin's own volume, buy share, momentum or control read is unread, where those at their best would carry it over, waits (OWN_TAPE_UNOBSERVED_DEFER_R910) instead of refusing; the coin's next executed print runs its full pass again, for its launch hour. Before: 9ZhVhB scored 21/30 on two unread inputs at 2 prints and was never read again; it ran x19.4. After: it waits and is read on its 9 min 50 s print. Downside: a waiting coin is re-run on prints (bounded: 3 per 5 min, one per 10 s). R86 amended.

## R911. MOONSHOT at its high is open while its own buyers take it (5.0.9893)
Before: within 8 % of its peak after a 40 %+ run, refused (8555, pooled). 6n4ev4 refused at x3.33 with its last minute 28.0 SOL bought / 13.9 sold; went x187. After: refused only when its own last 5 minutes or last minute sold more SOL than bought; unread waits.

## R912. SHITCOIN judges a run on its own trades (5.0.9893)
Before: every move over +20 % docked 10, over +40 % docked 14-30, buy share 78 %+ docked; 6n4ev4 scored 6. After: a run its buyers take is not docked; over +40 % sold into is refused by name; unread waits. Downside: a +40 % run being sold into that the old dock let through is now refused.

## R913. EXPRESS: a thin own-trade read waits (5.0.9893)
Before: HNzERF 0.4 % on 2 prints, 6E2mMA 0.3 % on 1, Starknet -4.1 % on 3 refused NO_CONTINUATION for good. After: fewer than 6 prints is not a reading; the refusal waits for the next print; a pass stands.

## R914. SHITCOIN: unread is unread (5.0.9893)
Before: -8 confidence per unread input, +10 for the 20 % holder default, unread momentum read as a flat 0 %. After: unread earns and costs nothing, holder share counts only when measured, unread momentum is NaN. Downside: a coin whose only confidence was the 20 % default no longer clears the bar.
## R900. The LP lock is a fresh launch's question (5.0.9894)
Owner, 28 December 2026: "the lp lock rule. alot of big sol tokens even main stream ones sometimes dont yeah? on fresh launches it makes total sense to enforce that rule."

Before: the LP lock refused every coin pump.fun did not make, at any age: under 30 % or 70 % locked (TokenSafetyChecker section 4), the LP-unlocked rug overlay, and LiquidityOwnership8522's LP_UNLOCKED_CONFIRMED_8522, LP_LOCK_BELOW_REQUIRED_8522 (including the 9408 own-read refusal) and LP ownership wait. A refused coin was stamped for good. After: the lock is asked only of a fresh launch. A coin the bot holds proof existed six hours ago or earlier (its own birth witnesses, any pool's creation, a history floor or the bot's own dated sighting), and not proven Mayhem, is not refused on its LP, and a stored LP-only refusal of it lifts on its next read. No proof of six hours means fresh, and the lock applies as before. Six hours is the codebase's established proof (the birth walk stops proving an exact age there).

Coins: RUSHPAD (CtjJU6..ub3t, +505 %, proven older than 144 s only, $11k cap) stays refused, a fresh launch. The reports name no old non-pump coin refused only on its LP, so no lifted winner is proven yet. Downside: a coin six hours or more old whose LP is still unlocked can have it pulled; holders, authorities, RugCheck, liquidity floors, sellability, the Meteora bar and the Mayhem ban still decide. R57 and R83 amended to match. Test: Aate9894BigCoinLanesTest.

## R901. A big coin's pullback is too deep only when it breaks its base (5.0.9894)
Before: every tier used the meme line, a pullback giving back more than 0.65 of the impulse was PULLBACK_TOO_DEEP. On a $1M+ coin the impulse is 5 to 12 %, so that line is a 3 to 8 % dip. Hn459m ($59.8M) was admitted by CASHGEN, refused NO_PLAN_WAIT_7739 PULLBACK_TOO_DEEP, and ran x4.08. After: at $1M+ the pullback is too deep only below the impulse's own base (retrace over 1.0); under $1M the 0.65 line stands; the stop under the pullback low must still fit the tier and the reward must still be 2R. Not proven on Hn459m's own bars (not in the report).

## R902. A pool wave reaches CASHGEN only through its own band (5.0.9894)
Before: any PumpSwap or Raydium wave named CASHGEN a reader by venue, under its $50k pool floor. After: CASHGEN takes a wave only through its own hunter profile (band and floor), and keeps the wave's rank lift on rows it fits.

## R903. TREASURY reads the coin's own dated observations (5.0.9894)
Before: TREASURY scored ts.meta's composite (momentum, pressure, velocity, EMA fan), which holds 50 / 50 / 0 / FLAT on a coin the main loop has not scored, so continuation never confirmed and every coin was SKIP (Hn459m: 66, SKIP). After: the dated 5 m change, executed buy share, signed momentum, the bot's own recent history move and the native read's liquidity; a missing read waits, an observed failure refuses; the role floor reads that same liquidity. Test: TreasuryObservationTest.

## R904. CYCLIC's sellability is read from facts (5.0.9894)
Before: the word "unverified" anywhere in the safety text, an LP read of 0 % and a pool under $15k all made a live entry UNKNOWN. After: the structured hard block, an unread price or pool, an unread or under-3-minute age, an open LP question (not answered by pump.fun's program, an established coin or a 70 % read), a 65 %+ top holder, or a pool under the lane's own $5k floor.

## R905. DIP_HUNTER judges age and depth on what proves them (5.0.9894)
Before: a proven lower bound was passed as the age (proven older than 13 s read as 13 s old: DIP_STATIC_TOO_YOUNG), and under four bounce points the lane waited even with the dip's depth known. After: a bound is an age only once it proves two hours (otherwise unread, the birth is asked for and the lane defers); the depth is read from an observed high above the price or the dated row; the bounce witness still needs its four points.

## R906. A desk guess is qualified only in its lane's band (5.0.9894)
Before: every generic desk guess was QUALIFIED for every lane, so two-minute pump coins became BLUECHIP, TREASURY and CASHGEN residents, read out of band and refused on every pass. After: QUALIFIED only inside the lane's discovery band (launch readers: under their ceiling, with an unread cap allowed) and not just refused by the lane's own evaluator. READY is unchanged.

## R940. A launch's fade is evidence at its moment, not its fate; a READY sniper keeps its owner on the launch's facts (5.0.9895)
A launch read as fading (DISTRIBUTION) inside its 3-minute window is read again on its own buyers: once the fade read clears and its swap-proven buying (2+ buys, 55 %+ buy share, no dev sale) is back, its stage is taken from that evidence (PRE_IGNITION, IGNITION or EXPANDING), so the sniper assesses it or hands it to its runner lane by name. Past the window only a base of its own ends DISTRIBUTION (9727), and it is never a launch again. A dev sale keeps it in DISTRIBUTION. Election proposes the sniper on the trader's own one flow test; a sniper that already gave a READY verdict at this candidate version (or holds a sealed election) keeps the owner on the launch's facts (identity, market floors, age window, birth, lifecycle route) and the flow is not re-derived on a newer 60 s window. Owner 30 Dec 2026: "start all 5 now"; "put a worker on each make them socially aware but autistic". Owner 3 Dec 2026: do not ignore or sideline pump.fun, "make the pump.fun trading work". Owner 18 Dec 2026: "the Sniper lane, should see buys from 5k market cap up". Evidence: 2027 (2Ntc3gW..pump, 29 Dec 04:46 report) wicked to x0.87 at 68 s, was SNIPER_TERMINAL for life with no hand-off, then ran to x9.39; SNIPER_TERMINAL was the sniper's largest native refusal (334); nativeFired 6, ownerOffered 6, reached the gate 3. Downside: a launch that reclaims and then fails is assessed again; every sniper gate (flow, price basis, buy pressure, rug proof, admission, FDG) still decides. Tests: Aate9895SniperReclaimTest, Aate9727NewLifeTest.

## R941. Every create frame files its creator and create signature, from either source (5.0.9895)
A launch's creator and create transaction reach LaunchFacts8840 from every create frame, PumpPortal or the chain decode, first or second: the chain decode's `creator`, else PumpPortal's `traderPublicKey` (PumpPortal's create frame has no `creator` field). PumpPortal's own creator buy goes on the tape by the same rule as its trade frames (signature, venue, stated time). Owner 30 Dec 2026: "start all 5 now" (build 5: MANIPULATED bundle facts). Evidence: 29 Dec report launchFacts8840 creates=284 against NO_CREATE_HEARD_9348=927; without a creator and create signature no first-block (bundle) read exists, so MANIPULATED read 0 for those coins. Downside: when the create's signer is not its creator and PumpPortal is heard first, the signer is filed as the creator. Test: Aate9895CreateFactsTest.

## R942. CORE takes a green pump.fun coin on its own read, and stops yielding to a refused lane (5.0.9895)
CORE may own a pump.fun coin under $69k when its own fresh native opinion is eligible and the coin's own chart reads green; QUALITY stays off curve coins (7388). CORE no longer votes for or yields to a lane the gate refused on this coin on that lane's own judgement in the last 90 s; a wall or a token verdict (safety, liquidity, rug, dev) keeps the yield. Owner 30 Dec 2026, answering the three build 5 questions: "1 yes 2 it should wait 3 yes own score". Owner 18 Dec 2026: "core should be hitting anything moving in a green direction". Before: 7388 barred CORE from every pump.fun coin under $69k, and CORE stayed yielded to a lane after that lane was refused. Coins: PCT +6267 %, 6n4ev4 +2459 %, DONROE +1356 %, Porsche +790 % (29 Dec report): CORE yielded and could never own them. Downside: CORE now buys green curve coins; every CORE gate (named setup, admission, FDG, safety, sizing) still decides. Test: Aate9895CoreAndPickTest.

## R943. A hunter pick earns its passes on its own score (amends R208) (5.0.9895)
A runner-hunter tree pick earns its passes on its own coin: this coin's current pick, inside its 30 s window, with its own positive model score over the cut. Before: it also needed its model's pooled forward book of 60+ graded picks with mean - 2 SE > 0 (29 Dec: n22), so no pick earned; 95 sent, 0 landed. Coins: SPEED +659 %, Starknet +858 %, Porsche +790 %, GKiNVV +406 % were picked and then refused by lanes' own scoring. Owner 30 Dec 2026, answering the three build 5 questions: "1 yes 2 it should wait 3 yes own score". A shadow (replay cell) fire earns nothing; safety, holders, chart, sizing and loss gates bind. Downside: every positive-score pick now passes the lane floors, cost gap and learned doors. Tests: Aate9727BaseAndPickTest, Aate9895CoreAndPickTest.

R20 amended (5.0.9895), R281 wins. Before: a launch in its first hour was bought only when snipers held under 10 % of supply. After: with snipers on 10 %+ it waits for their own exit and buys when buyers win with the price held, never refused for its snipers (the code since 9823). Owner 30 Dec 2026, answering the three build 5 questions: "1 yes 2 it should wait 3 yes own score". Coins: NORA (44.9 % snipers at 15 s, ran x17.8; refused LAUNCH_SNIPERS_9275 on a build before 9823), RIGZ (41 %), Pumpdit (55 %).

## R950. The coin's own reads that 5.0.9878-9885 turned off are restored (5.0.9896)
The quiet read binds at signing again (R243, R252): a coin past its first ten minutes that traded in fewer than 6 of its last ten minutes waits for buyers. A live new leg reads the coin's own run, not stalled at the top of its own wave, as paper does (R310, R403). Background holder reads are served newest first and a full queue drops the oldest background read (R76); a read a live candidate waits on goes first and is never evicted. Before: 9882 counted the quiet read only, live read buyers only, and background holder reads were served oldest first. Coins: E9TE8T, BxhRFA, CLuLCw, C1qyL1, rushTu, 4cvzoT, 2q68mq; 8LfGm2 and HyzRYs waited on holders.

## R951. The structural stage is the coin's own (5.0.9896)
An active pump.fun curve is known by its reserve read or by its curve key while not graduated, so the thin-pool run-up test never stages a curve. No pooled record turns STRUCTURAL_RISK_8136 on or off. A thin pool that ran and is still at its high is bought only with its own buyers arriving in its wave; valuation air binds. Before: 14 curve runners refused as thin pools on 9842 (PCT +6267 %, soup +856 %, 9NxrSC +609 % and 11 more), and a lane's record of graded refusals decided whether it bound.

## R952. Data supply repaired (5.0.9896)
The free program tape stays on the free node until its own link there is lost; a late joiner of a shared provider read makes its own read; a signed, chain-timed trade the buyer book missed is added once; a landed proof re-runs its coin after a PAPER/LIVE switch; a USD mark more than 2x off the coin's own newest trade was read at that trade (FUeQC7; superseded in 5.0.9909 by R603: the life read takes no mark at all); a full quote book keeps what fits; a regrade keeps the coin's own proven buys.

R76, R243, R252, R310, R403 restored (5.0.9896): see R950. R243's 9882 sentence ("no synchronous quiet chart veto at signing") is struck; the rest of each rule stands as locked.

## R953. A shadow cut is never printed as a refusal (5.0.9897)
A MANDATE_MOVE_SPENT_9526 row whose proof does not bind (LIVE_UNGRADED, MISSING_CONTEXT) prints verdict=SHADOW_ONLY and counts as advisory: the admission costed that coin on the full lane number. A binding proof, or a row with none recorded, keeps REFUSE. On 5.0.9891 the report printed 44 such rows as REFUSE; ELONGATE, 7AUhpG, FpC2Ng were stopped by other doors and QUANT was bought.

Amended in 5.0.9897 on the owner's "fix it all" (31 Dec 01:44 Brisbane), each with before, after and coins in its history:
- R174 / R403: a coin past its life peak is a new leg when its own lowest trade since that peak is followed by a base and its own buyers arrive (67Wboo, 2TLmZs, PERC, 8swZnH, dINU were refused while running).
- R20: a creator is refused only on its own record: two or more launches dumped, or every prior launch dumped (BIND, NORA, QRL).
- R163 / R289: a held stop fires on a later mark of the same pool still under its own line; the line still moves with the coin (HyzRYs -22.4 %, C44Mhq -24.3 %, E9TE8T -24.5 %).
- R306 / R307: a farm copy or follower is bought on its own run and waits while it has none, never refused for being a copy (Hedwig x5.6, NORA follower x4.1).
- R229: under +20 % the floor is break-even again, as locked (CBXQ4k, 7zkB5M, 4wDAvK).
- R279 / R131: paper's quarter bank at +25 % is removed; paper sells on its own exits.
- R196: text matched to the code's twelve slots.

## R931. A top wait wakes when the coin's own wave clears it (5.0.9901)

Owner 27 Dec 2026: "thete a green chart gate that will never work it needs to be removed"; 30 Dec 2026 15:16 UTC: "stack and fix the last one to fail".

Before: a coin waiting at its own top (thin buyers, no pullback, stalled) was woken only by a turn to GREEN, so a coin already green at its top stayed refused while it ran: ELONGATE (+1528 %), FpC2Ng (+457 %). After: the print that clears its own top read wakes the ordinary full pass. SPEED (-78.3 %) still waits while its wave is thin. R930 amended: a coin with no trade heard and no price read is unread, not a seen silence.

## R502. A fresh buy's stop room is its own pre-buy pace (5.0.9903)

Owner 31 Dec 2026 05:20 (Brisbane): "it buys and then sells things 30 seconds later a longer probation wait is needed".

Before: the per-coin exit measured R from the first three 10 s closes after the fill, so a just-bought coin with a quiet first half minute got R 0.1 % to 3 % and its normal wobble sold it (5.0.9902 live: Genie -1 % after 38 s, 20267 -3 % after 100 s, Max trail at 0 %, NEO, PLAY at 0 %, TRENCHES; all seven closes losses). After: the coin's own traded 10 s bars before the buy are its first closes, so R is its own pace from the first mark. Downside: a coin that swung hard before the buy gets wide room at once. R289 amended.

## R602. The Rust paths and memory bounds stay, and CI fails if an old path or a raised bound comes back (5.0.9904)
Each Rust or memory change on the Rust worker's list (R146, R275, R285, R295, R303, R601) and the sweep's three entry-time stores are pinned both ways: the replacement must be in live code, the Kotlin it replaced must not be, and each bound has a ceiling. EducationSubLayerAI's entry snapshots leave 30 minutes after nothing needs them unless the coin is held; candidate components leave after 45 s; forensic stamps leave past the longest cooldown and are held to 4,096. Owner, 31 December 2026: "same as the fucking memory issues. we all but fixed them now they are back. we had a list of rust changes and none stuck because chatgpt.....". Test: Aate9582MemoryBoundsTest, ci/test_locked_rules_check.py.

## R933. A fall waits for its own buyers, heard or not, at every door (5.0.9905; amends R276, R237, R930)

Owner 31 Dec 2026 on 5.0.9902 LIVE: "not really improved or back to what we had"; "more wrong still". Standing word 28 Dec: "any locked rule that is in conflict needs to be changed".

Before: R276's fall-without-reclaim wait applied only when the coin's trades had been heard, and the admission's filter (executionChartWait9882) dropped it entirely: 20267 (-4.9 %), Genie (-3.4 %) and NEO (-9.5 %) were bought on a RED read with no trade heard; the locked loser 6tnF34 was held by the replay and passed by the admission.
After: a RED read waits unless the coin's own wave shows buyers reclaiming, whether or not its trades were heard, at the admission note, the admission filter and the signing door. An unheard rising coin still holds nothing; a reclaim still passes; the protected replay is unchanged.

## R934. No Meteora buy (5.0.9905)

Owner 3 Dec 2026: no Meteora-based buying or pockets, "we just get rugged".

Before: nothing refused it; PLAY (5UPrufCV) was bought on 5.0.9902 through its own Meteora DAMM v2 pool (-1.6 %, sale late on failed quotes).
After: every live buy route is checked before signing; a Meteora venue on the route, the local Meteora DBC build, or a non-pump.fun coin priced from a Meteora pool refuses the buy (BUY_ROUTE_METEORA_BARRED_9905). A pump.fun coin is judged by its route alone. Sales are not touched.

## R503. A watch-only coin waits for its own trades before the buy is sent (5.0.9906, amends R187)

Owner 31 Dec 2026 05:20 (Brisbane): "it buys and then sells things 30 seconds later a longer probation wait is needed".

Before (R187): the style router's watch-only verdict was advisory on an admitted LIVE ticket, so the buy went out at once. 5.0.9902 live: Genie (-4.1 % within 35 s, sold at 39 s), 20267 (-6.5 % at 87 s, sold at 100 s) and PLAY (-2.3 %, sold at 140 s) were all bought on that verdict. After: such a ticket waits for the coin's own trades since the watch began: 3 of its own traded 10 s bars, the last at or above its price when the watch began, more SOL bought than sold. The wait is the coin's own pace, not a clock; its trades wake its next pass. A coin that never shows it is not bought. Downside: a coin that runs straight up from the watch is bought a few of its own bars later, at a higher price.

## R935. An admitted coin on its own positive evidence is promoted to the minimum (5.0.9907)

Owner 31 Dec 2026: "build anything thats common sense as you come across it"; 14 Dec: "Small stake"; 28 Dec: lock known-good code and build forward.

Before: from 5.0.9879 only a measured admission proof or a free exploration slot promoted a sub-minimum live order; 6kB76i (+618 %) and 5cFEkJ (+349 %) were refused SIZE_NO_EDGE_7877 at their first qualified prices.
After: 5.0.9793's test: a positive-evidence admit, the measured proof or the edge gate's allow promotes; MinPromotion8188 still reprices at the minimum.

## R405. A meme buy's size is not cut by the wallet's drawdown (5.0.9908)

Owner 31 Dec 2026: "build anything thats common sense as you come across it mate"; 23 Dec: no code built on aggregate data.

Before: 5.0.9880 scaled every meme buy in the decision gate by the wallet's drawdown (DrawdownCircuitAgg, 0.2x to 1.0x). Live buys were already set to R200's balance stake, so only paper was cut. After: no wallet-wide scale on a meme buy; paper sizes as live.

## R603. A coin's life is its own trades, in its own record (5.0.9909)
Each coin has one record (`CoinRecord9909`), written only by its own witnessed executed trades at the chain's time (the same call that files the trade with LaunchHour8628) and by its chain birth, and folded and read in Rust (life.rs). The life peak is the higher trade of its two best 5 s slots (ties to the later trade, so arrival order never changes it); one trade or one burst is not a peak. CoinLife9603 and every check that reads it (the stage read, LIFE_SPENT_9603, the fresh-top wait, the refusal grades, SameLeg9847's peak time) read the record; no USD mark, stored candle row, phone-clock stamp, invented slot or SOL-rate crossing reaches it. The seed reads the two best slots and the first and newest trade. Owner, 31 December 2026: "its making up the tokrn lifecycles again"; "all that data is in the bot. we were meant to have built a smart rust data processor to solve the internal data interpretation speed and supply issues". Evidence: 5.0.9902 report, 9pzDNj refused x14 at 0.88 of a peak 0 min old, EPdynH and 2is7Hz peaks 2,820 and 2,288 min old. Test: Aate9909CoinRecordTest, Aate9603CoinLifeTest.

## R936. At its own high, a coin its own buyers carry is bought (5.0.9910; amends R265 and R227's top wait)

Owner 31 Dec 2026: "1 is ok if the token supports it"; "you don't treat a 2k market cap fresh launch like you treat a coin at 2 million".

Before: at 95 %+ of its own high a LIVE buy waited for a 10 % pullback. mimbo (+740 %) waited 118 times; 71yxWD (-28 %, x1.28 with no dip) was the reason it was kept.
After: the pullback wait is lifted when the coin's own last minute shows three or more buying wallets and net SOL of at least 10 % of its own cap in SOL. mimbo (16.4 of 67 SOL) is bought; 71yxWD's recorded tape (no wallet read) still waits. Thin buyers at its own pace (R311), the fresh selling turn and the stall still bind.

R935 amended (5.0.9910): a collapsed conviction is passed only by the measured admission proof; the edge gate's pooled lane and cohort allow no longer promotes.

R936 amended (5.0.9911): support at the high is the coin's own pace once it has a full window of earlier tape (twice its own earlier buying, buyer share no lower than its own), and its size only in its first minute. Before: 10 % of its cap net in a minute for every coin (a $2M coin would need ~3,400 SOL). Coins: FpC2Ng and Dittmann supported, FELON and Hovericius wait, mimbo supported, SPEED waits.

## R604. A curve the coin's own newest buy filled is not read at $0 (5.0.9912)
On an active, SOL-quoted pump.fun curve, when the coin's own newest trade is a buy filed after the curve reading the bot holds, the curve's real SOL is read at no less than pump.fun's invariant at that buy's own price, fees off (`CoinRecord9909.curveBuyFloorSol9912`, written by `LiquidityTruth8037.hydrate8037`). A sell after the buy, a newer reading, a graduated or non-SOL curve, or a price beyond a complete curve gives no floor. Owner, 31 December 2026: "all that data is in the bot. we were meant to have built a smart rust data processor to solve the internal data interpretation speed and supply issues". Evidence: 5.0.9902, Ck1sZx (+6,380 %) and 8w3PDT (+376 %) deferred at liq=$0 while their own buys priced the curve at about 10 SOL. Test: Aate9912BuyFloorTest.

R935 amended (5.0.9913): the second promotion proof is the coin's own run (runNow9840), not LiveEdgeGate7877.positiveAdmit7975, which lane cells, playbooks and tail-hunter cells set (pooled; R251 refused it and main was red since 9907). Coins: 6kB76i, 5cFEkJ.

## R605. One read of a coin's own trades (5.0.9914)
A part of the bot that needs a coin's trades with side, SOL and wallet reads them through `CoinTrades9914.read9914` from the rows LaunchHour8628 already files, into its own reused arrays, at most 20,000 rows a read, off the trading thread. No second store of a coin's trades. Owner, 31 December 2026: "we literally have an on board token manager thats supposed to database all that shit. if its not there make it in rust". Test: Aate9914CoinTradesTest.

## R504. Early gains are locked on each coin's own numbers (5.0.9915; amends R100, R103, R229, R289)

Owner 31 Dec 2026 05:32 (Brisbane): "shouldn't the idea be to minimum lock 10-20% gains on early trades while it learns? or trigger the minimum give back?"; 05:54: "Build the lock"; 05:57: "you don't treat a 2k market cap fresh launch like you treat a coin at 2 million. and everything in between".

Before: on a doctrine lane (SHITCOIN, MOONSHOT and the other meme lanes) this exit sold only the loss side and the doctrine's trail arms at +25 %, so under +20 % only the break-even floor stood between a gain and a loss; on other lanes half sold at +2R. 5.0.9902 live: UXK6kw held +13.8 % for 6 minutes (peak +15.8 %), fell to -0.9 % in 11 s and sold at -2.1 %.

After: every lane banks a part at its round trip plus 30 - 2R net, held to 10-20 % (UXK6kw, R 15 %: +10 % net; a quiet coin with R 2 %: +20 %). The part is what its own pullbacks give back (30-70 %). The rest then never falls under its round trip plus one own move, and above that rides its own trail or the doctrine's as before. Both sells go at once and race the sell routes. Downside: a runner sells 30-70 % at +10-20 %; the protected winners' rests (CBXQ4k, 7zkB5M, 4wDAvK, Gd4z3p) are not sold earlier than they were.

## R505. Every level moves with the coin's stage (5.0.9915)

Owner 31 Dec 05:57: "you don't treat a 2k market cap fresh launch like you treat a coin at 2 million. and everything in between". Every CoinExit9452 level is re-read from the coin's own trades on each mark; no one number for all coins.

## R406. The score floor reads the coin's own setup in every lane (5.0.9916)

Owner 31 Dec 2026: "if you see old out dated modules ... do it"; 23 Dec: no code built on aggregate data.

Before: non-meme lanes could clear the generic V3 floor on five pooled records (7932, 7941, 8112, 9462, 7937), none of which fired in the 5.0.9842 and 5.0.9902 reports. After: the admission's answer, then the coin's own fired setup at a positive sized net, in every lane. Also amended: R109 (no record door on the floor; its pooled sides had no authority already) and R102 (its pin follows the floor's last line).

## R606. The Cortex holds no veto at the decision gate (5.0.9917)
`Cortex7885.entryRefusal` answers null in every mode: no Cortex rule (scoreboard, relative bar, timing wait, operator inverse) refuses an entry, and no assess runs on the decision path; its read is scheduled off the path and what it would have refused is counted as advisory. This holds until its rebuild on the coin's own record replays better than what it replaces on named coins. Before: in paper it refused on its pooled scoreboard and timing; live it stood down unless proven over the stack (5.0.8539), and on a cache miss it assessed synchronously (166 ms average on 5.0.9902). After: no refusal and no wait at the gate. Owner, 31 December 2026: "the Cortex is garbage". Test: Aate9917CortexNoVetoTest.

## R607. A curve's depth is the chain's own last statement of its reserves (5.0.9918)
The coin's record keeps the curve's reserves as the chain last stated them, from a decoded trade event at its chain second or an account read, newest first, and never from a stream frame stamped with the phone's clock. The lanes' liquidity for an active SOL pump.fun curve is that statement when it is at least as new as the held reading, or under 30 s old against a phone-stamped frame; the coin's own newest buy floor (R604) is the fallback without one. Owner, 31 December 2026: "all that data is in the bot. we were meant to have built a smart rust data processor to solve the internal data interpretation speed and supply issues". Test: Aate9918ChainReservesTest.

## R608. CORE waits while its voters wait on the coin's own data (5.0.9919)
When no specialist took a coin and at least one specialist is waiting on the coin's own data (an unhydrated, reserve or own-tape wait), CORE waits too (`CORE_VOTERS_UNHYDRATED_DEFER_9919`) and is asked again when the data lands; CORE's own bar refuses only a coin its voters have read. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: 5.0.9902, Ck1sZx (+6,380 %) refused by CORE's bar 1 s after birth with no voter having read it. Test: Aate9919CoreVotersWaitTest.

## R506. A filled curve is not sold on its kept route (5.0.9920)

Owner 31 Dec 05:55: "build anything thats common sense as you come across it mate".

Before: a held coin's sale, when the chain read took more than 1.2 s, was built on the route kept from its buy; for a coin bought on its curve that is a curve hop, and once the curve filled and stopped trading its last streamed row still read as fresh. UXK6kw: the curve filled about 1,047 s after the buy, and the floor's sale landed through the pool at 1,077 s, about 20 s after the coin fell, -2.1 %. After: a kept curve hop whose streamed row shows the curve filled is not built; the sale waits for the fresh read, which names the pool. Downside: such a sale waits for the chain read (it no longer has the 1.2 s cut-off).

## R407. The stage and the expected move read the coin's own trades at any age (5.0.9922)

Owner 31 Dec 2026: "build anything thats common sense as you come across it mate"; 23 Dec: no code built on aggregate data.

Before: the tape stage stopped at 20 minutes and the move read only stored price rows, so coins with hundreds of their own trades were deferred as missing data (Adobmp, CZ64Zh, prGVMC on 5.0.9902). After: both read the coin's own trades, behind the life read, under the same density bar.

## R609. The Cortex has no say that comes from pooled records (5.0.9923)
The Cortex clears no refusal, offers no admission evidence, picks no paper coin, gates no data fetch and sizes no stake. Each of those read a lane's pooled STRONG record, never the coin. Owner, 31 December 2026: "the Cortex is garbage"; owner, 23 December 2026: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule". Evidence: 5.0.9902 audit overrule=0 fullAuth=0 paperChoice=0 sizedUp=0, authority 0.00 on every lane. Amends R272 (convictionMult is removed, not kept at 1.0). Test: Aate9923CortexPooledDoorsGoneTest.

## R506 correction (5.0.9924)

The UXK6kw account under R506 was wrong: read again on chain, its curve still held about 655 M tokens at its sale (slot 487907938). The sale was a local multi_hop_swap through its curve that landed once at +1,077 s, about 15 s after the coin fell from about +14 % to +4 % gross between +1,058 s and +1,063 s. R506 stays as a guard for a coin whose curve fills while held; no behaviour change.

## R507. A floor sale's row says how late the floor saw the fall (5.0.9925)

Owner 31 Dec 05:55: "build anything thats common sense as you come across it mate".

Before: a floor sale's row showed its send timeline only. UXK6kw fell from about +14 % to +4 % in 5 s on chain and its sale landed about 15 s later, one send, nothing failed on chain, and nothing on the bot's side said where the 15 s went. After: the row also prints the floor's own clock: first mark under water to sale, the gap between the last two marks, and the triggering mark's age at the sale.

## R610. The Cortex reads each coin from its own trades only, and decides nothing until it is graded (5.0.9926)
The Cortex's read of a coin uses only that coin's own executed trades (coin_read.rs, CoinCortex9926): no lane record, no other coin, no pooled mean. It runs off the trading thread, lands in the coin's record, and is graded 15 minutes later on the same coin's trades beside the old Cortex's would-be refusal. It refuses, admits and sizes nothing; giving it a say is a new rule with named coins. Owner, 31 December 2026: "the Cortex is garbage"; owner, 23 December 2026: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule". Test: Aate9926CoinCortexTest. Amended 5.0.9927: it reads a coin on every trade in its first 5 min (at most once a second), then by its own tape speed (3 s, 8 s or 15 s); the grade lives in the coin's record and shows as one field on its runner row, with no report section of its own.

R936 amended (5.0.9928): support at the high is read without the wave's largest single buy, and that buy may not be more than half of its buying. Before: all buys counted. Coins (chain tapes): mimbo's 14 s support was the creator's 15.98 SOL; its 31 s minute was one wallet's 59.0 SOL. Both now wait.

## R611. CORE's own bar waits while the coin's own tape is too thin to read (5.0.9929)
When CORE would refuse a coin on its own ensemble bar and the coin's own record holds under 8 trades or under 20 s of them, CORE waits on the coin's tape and is asked again on its next print, for at most 180 s from its first trade. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: 5.0.9902, MIL (+1,495 %) refused by CORE's bar 6 s after birth on 5 trades; its run started at 76 s. Test: Aate9929CoreTapeWaitTest.

R936 amended (5.0.9930): support at the high is read by wallet (each wallet's net SOL in the window, the creator's buys left out, three or more net buyers, the largest wallet no more than half and left out). Before: by buy print. Coins: mimbo's creator buy at birth and one wallet's 59.0 SOL at 31 s both wait.

## R612. A coin heard after its birth gets its gap's trades from the chain, once, free nodes only (5.0.9932)
When a lane first looks at a pump.fun coin whose first heard trade is 30 s or more after its chain birth, its curve's history between the birth and the first heard second is read once from the free public nodes (never Helius) and every program-emitted trade of that coin is filed as history in the coin's record. Bounded: one coin at a time, 800 transactions a coin, 47 h back, no new store. The record states FILLED, PARTIAL or FAILED. Owner, 31 December 2026: "we should literally be able to build a full chart from birth on any token that hits aate by all rights"; "anyone can read from the block chain tho. the data is free"; "make sure the database doesn't become a huge issue. we can store it on phone but it must not become a new problem". Evidence: 5.0.9902, CZ64Zh, 6mP1gz, EoVeHc, 8Z9DXC, prGVMC, 4EFfD8, MOLLOP first heard 2.3 h to 21.6 h after birth. Test: Aate9932ChainGapTest.

Amended 5.0.9934: a gap of more than 800 transactions is read as 400 transactions spread evenly over the whole gap, then every transaction around the highest prices those showed (before: its first 400 and last 400, the middle unread). The whole signature list is walked first (16 pages of 1,000). Owner, 31 December 2026: "I always want the better faster smarter".

## R408. A coin heard after its birth waits for its gap's trades before its life is judged (5.0.9933)

Owner 31 Dec 2026: "id rather it miss a little than keep buying losers"; the per-coin record is filled in full on the first read.

Before: a late-heard coin's life was judged on the trades heard since, so a peak made before was invisible. After: the first live look waits while the chain gap read is queued, at most 9 minutes; then the life read judges it from birth.

## R613. A coin whose buy waits on its gap is read at once through the trade reads, six an hour at most (5.0.9935)
When the buy gate holds a coin on its queued gap (R408), that coin's gap read starts at once on its own thread through the trade path's own RPC reads (Helius first), at most 6 coins an hour, with R612's caps. Every other gap read stays on the free nodes; a coin is read by one route only. Owner, 31 December 2026: "anyone can read from the block chain tho. the data is free". Evidence: 5.0.9932 reads gaps one coin at a time at 450 ms a call; 5.0.9933 holds such a coin's first live look up to 9 minutes. Test: Aate9935UrgentGapTest.

Amended 5.0.9936: the paid route reads the gap with Helius getTransactionsForAddress in pages of 100 whole transactions, oldest first (before: 16 signature pages and one getTransaction call per transaction, sampled past 800). Cost cap: 6,000 transactions a coin (about 600 credits by Helius' price of 10 credits per 100) and 6 coins an hour. If the first page is not served the coin is read on the free nodes at once. Owner, 31 December 2026: "I always want the better faster smarter".

## R614. Each Helius call is charged at its documented price (5.0.9937)
The credit meter that admits Helius calls prices getTransactionsForAddress from its own request: 10 credits in signatures mode, and in full mode 10 per 100 of its limit, rounded up, 10 at least (100 only when the body cannot be read). Every other method keeps Helius' documented price: standard and archival calls 1, getProgramAccounts and DAS 10, getTransfersByAddress 10, sendBundle 10, Enhanced Transactions 100, Sender 0. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: 5.0.9511, 2,170 signatures-mode birth reads counted as 217.0k credits for about 21.7k spent; the count gates the day's pace, the enrichment share and the decision reserve. Test: Aate9937HeliusPriceTest.

## R508. One wallet that can drain the pool sets the hold's limit (5.0.9938; amends R504)

Owner 31 Dec 2026 05:55 (Brisbane): "build anything thats common sense as you come across it mate"; 05:57: "locks, exits holds flips strategy all moving with the coin as it changes".

Before: a held coin's risk was read from its price alone. mimbo climbed about 10.6x on broad buying, then one transaction took its 103.6 SOL pool to 13.5 SOL, -97 %; two early wallets that had never sold each held a bag that could take over 70 % of that pool. No trail survives one transaction. After: each held coin's wallet bags are kept from its own signed trades; the lock banks at least the share of the pool the largest bag could take (mimbo: about 73 %, up to 90 %), and the first sale from a wallet that could take half the pool sells the whole position at once. Downside: a coin with one huge holder banks most of the position at its lock, so a runner like mimbo keeps less of its run; and when the drain is one transaction (as on mimbo), only the banked share is saved.

## R509. The drain exit follows what the sale signals; a liquidity pull is a drain (5.0.9939, amends R508)

Owner 31 Dec 2026 05:55 (Brisbane): "build anything thats common sense as you come across it mate"; the coordinator relayed the refinement (scale the exit to the sale; watch liquidity pulls).

Before (R508): the first sale from a wallet that could take half the pool sold the whole position, so a whale taking a few percent of profit sold a runner. After: that wallet's sale sells twice the share of its bag it sold (at least 10 %), everything once it has sold half its bag or one sale took a quarter of the pool. And a liquidity pull, seen as the pool's product of SOL and tokens falling between reads (no trade lowers it), sells twice the share removed, everything from 25 %: mimbo's drain transaction removed about 28 %. Downside: a small trim followed at once by the dump sells only the part before the dump.

## R615. A pump.fun coin's supply is on record from the program's own create event (5.0.9940)
Every program-emitted pump.fun CreateEvent's token_total_supply is filed as the coin's supply record (6 decimals, source CREATE_EVENT_9940, the weakest rank), so the coin's cap is price x supply from its first trade. The mint account's own read or DAS replaces it, and the account read is still asked while only the event is held. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: 5.0.9902, 9 runners waited NATIVE_MCAP_UNHYDRATED with a fresh price and curve reading (2G7Yn5, zuzqTt, 2VbLWt, NOVALUE, 8w3PDT, 7KXBFA, TCARP, 2p3mLg, A3aVsz); MCAP waits p90 55.8 s. Test: Aate9940CreateSupplyTest.

R937 (5.0.9941): a coin a lane refused on its read (below its own score or ensemble bar, or no continuation) while it was not running is asked again when its own wave starts (runNow9840), inside its launch window and 10 minutes of the refusal. Safety, structure and data stops are not. The re-ask buys nothing by itself. Coins: MIL, DRIPNODE, 68 and the other 12 MOONSHOT "score_21_below_30" runners of 5.0.9902.

R937 amended (5.0.9942): a remembered refusal of a coin that has left the watchlist is read from its own tape; when its own wave starts inside its launch window it is put back and passed through every lane once. Before: only a coin still on the watchlist was asked again. Coins: MIL (buying from 60 s), DRIPNODE (run from 65 s).

## R616. A coin's 5 minute change and buy pressure come from its own trades when the tape holds no fresh read (5.0.9943)
When the lanes' trade tape has no fresh 5 minute change or buy pressure for a coin and no provider observation stands, the lanes read the coin's own record: its move over the last 300 s (since its first trade while younger, 3+ trades) and its 300 s buy share, from its own trades in Rust, only from a read under 60 s old of a coin that traded in the last 5 minutes. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: 5.0.9902, 8 runners waited NATIVE_MOMENTUM_UNOBSERVED (5J1jLq, 8TPMc2, TOKENS, zuzqTt, HbRcia, 2VbLWt, EoVeHc, 6mP1gz). Test: Aate9943OwnFlowTest.

R938 (5.0.9944): MOONSHOT's cap points read where a coin sits inside its own size stage, and its depth points read liquidity against its own cap, not fixed dollar bands. Coins: the 15 runners at "score_21_below_30" on 5.0.9902 (18 + 3 each), 13 of them 39 to 45 after.

R939 (5.0.9945): MANIPULATED reads the coin's own first-block share (the safety row's, else the coin's own analysis); an unread share is a wait on the coin's tape, never 0 %. Coins: 19 runners of 5.0.9902 refused "no known manipulation evidence".

R940 (5.0.9946): a launch's move (chase test, lifecycle multiples, chase ticket size, MOONSHOT curve progress, move since launch) is measured from the curve price at the close of its creation second (its own decoded first block), never below the create frame's price. Coins: DRIPNODE (bundle of 37.3 SOL in the create slot, closed 5.28x; refused STRUCTURAL_RISK_8136 at 9 s, ran +1660 %), Dittmann, 22M.

## R617. The trade tape measures a young coin's change from its launch base (5.0.9947)
While a coin is younger than the 5 m or 1 h window, the trade tape's change for that window is measured from its launch base (LaunchFacts8840.launchBaseSol9946, R940: the creation second's close, never below the create frame), not from the create frame alone. Owner, 31 December 2026: "build anything thats common sense as you come across it mate. think like a degen trader thats seen it all traded for ten years and a elite level software engineer". Evidence: DRIPNODE, three wallets 37.3 SOL in the create slot, closed at 5.28x the frame; its tape change read about +400 %. Test: Aate9947YoungChangeBaseTest.

R941 (5.0.9948): no buy, on any coin at any age, while one wallet's whole bag sold at once into the coin's present venue would drop its price 75 % or more (OneWalletDrop9948; admission and signing). Owner, 31 Dec: "2". Coins: mimbo waits (81 % on its curve at 45 s, 92 % in its pool); DRIPNODE waits from 5 s (75 %); FpC2Ng is bought (67 % at 15 s).

## R954. The live chart wait is 5.0.9793's again (5.0.9952)

Owner 31 Dec 2026: "9793 and 9771 / I want whats here now but the good behaviour and trading found"; "you need to fix the code".

A LIVE buy waits on the coin's chart for four reads only: a launch in probation (R233); a fall read on its own price that its own buyers do not reclaim (R933); and, when its trades were seen, a wave in which nobody bought, or at its own high a wave buying under its own pace or buyer balance (R311). At its top without a pullback, stalled at its high, a fresh selling turn, the same run bought late, one or two buys and sellers ahead are records, as on 5.0.9793.

Before and after, by coin: 3fX1NG (+177.9 %), FZaB3k (+202.3 %), 6Hk8DB (+35.2 %) and CM8HcX49 waited, now bought. 94gHQf, C44Mhq, 6tnF34, SPEED and UMBERFINCH wait before and after. 8pyD4T (-3.3 %) and 2H3oWM (-0.3 %) waited, now bought.

Amends R227, R237, R265, R276, R311, R930, R933 (each rule's history names its 5.0.9952 change).

Amended 5.0.9953 (R408): a live look waits for the gap read at most 5 s (5.0.9793's tape wait, SEED_WAIT_MS_9603), not 9 minutes. Before: 60 live looks refused and 5 of 7 admitted coins held at the final gate on 5.0.9951; CZ64Zh (+5180 %) held on 5.0.9902. After: the look goes on what is known after 5 s and the filled gap is judged on the next look.

## R955. No pooled research pocket carries a buy; the agreement, base and lane pockets are not loaded (5.0.9955)

Owner 23 Dec 2026: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule"; 31 Dec: "you need to fix the code".

Before: AgreementPocket8874, BasePocket8904 and LanePocket8934 (cohort records over other coins) admitted coins as market evidence, admitted unread-LP explore buys, picked coins at discovery and loaded 215,791 rows at every start (1,442 MB on 5.0.9951). After: no decision reads them and they are not loaded. Coins: 5.0.9793's buys carried none of them (613w3A, CLuLCw, 8LfGm2, CM8HcX, 2H3oWM, mittens).

## R618. Every coin's trades live outside the Java heap; the Cortex reads them there (5.0.9958)
Every executed trade LaunchHour8628.trade files is also held in TradeRing9958 (shared-memory blocks the collector never walks), deduplicated by signature and side, and the Cortex (CoinCortex9926) reads a coin from there in Rust (coin_read.rs ring_read), never by a SQLite query a read. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955, 24.9 GB made in 21 min, 57 % of the time blocked in collection; the Cortex's per-read SQLite query was 3.2 % of the hot frames. Test: Aate9958TradeRingTest.

## R619. A coin's minute candles are built in Rust from its trades outside the heap (5.0.9959)
TapeCandles9291 builds a coin's closed minute bars in Rust from its run in TradeRing9958 (with each trade's venue), by the same rules its SQL used, and reads SOL/USD from a primitive table by minute (no TreeMap a read); the table read stays only for a past moment, no Rust, or a coin that has dropped trades older than the window. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: the last crash, 5.0.9862, tape-candles thread out of memory in TapeCandles9291.read. Test: Aate9959RingBarsTest.

## R620. A coin the trade tape dropped or never kept is rebuilt from the trades held outside the heap (5.0.9960)
When TradeTape8100 has no tape for a coin, its readers (onTape9737, chartMarks9609) and its own add rebuild it from TradeRing9958's held trades of this run (never the table), newest 800 within 65 minutes, as executed chain-timed prints; the print being added is not counted twice. Owner, 31 December 2026: "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955, HcweHz read NO_TAPE 258 times with 765 prints stored; 6wf1t9 bought by CORE on wave NO_TAPE. Test: Aate9960TapeFromRingTest.

## R621. The hive book and the coin grades stop asking SQLite for keys they do not hold (5.0.9961)
HiveSqlRows8681 answers a key its book does not hold with null and no query (a key-hash set outside the heap, NativeKeySet9961); HiveEdge8000 drops only the written keys from its read cache and counts the book at most once a minute; CoinGrades9286 skips the settled-lot query for a coin with none. A "maybe" always reads the table. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955 CPU frames HiveSqlRows8681.row 2.5 %, CoinGrades9286.persistAndProcess9320 1.3 %. Test: Aate9961KeySetTest.

## R622. Helius's per-coin log frames are read without a JSON tree (5.0.9962)
HeliusWebSocket reads a standard logsNotification frame without a JSONObject tree (signature, log lines, subscription and slot read in place) and decodes it over one list of lines; a frame with escaped text or an error, and every other reply, goes through the tree. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955, WS_HELIUS_9453 80 MB in 21 min. Test: Aate9962FastLogsTest.

## R936 amended in 5.0.9963. A coin's own buyers carry it at its own pace
Owner, 31 Dec on 5.0.9955: "its interpreting that data wrong". Before: at its high a coin with earlier tape was supported only when its window bought at twice its own earlier pace with no lower buy share; FELON (0.8x, 72 % vs 74 %) waited and ran x22.3, New_year (m53ZCH) waited 50 times at +139.5 % in 60 s and ran +114 % more. After: its buying holds at least half its own earlier pace, and its buyers hold their earlier share or outbuy its sellers two to one by SOL. Still waits: fading buying (5.00 / 0.50 against 25.39 / 8.73 before), sellers ahead (Hovericius), one wallet over half, under three wallets, the thin top (R311).

## R623. The chain launch feed reads its log frames without a JSON tree (5.0.9964)
ChainLaunchFeed8179 reads a standard logsNotification frame without a JSONObject tree; both paths run the same counters, governor and readers (notification8179); subscription replies and unusual frames go through the tree. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955, WS_CHAIN_LAUNCH_9453 42 MB in 21 min. Test: Aate9964ChainLaunchFastTest.

## R624. Every HTTP call keeps its connection (5.0.9965)
No HTTP client opts out of SharedHttpClient's connection pool (no ConnectionPool(0, ...)), and the pool keeps 48 idle connections for 5 minutes. Owner, 31 December 2026: "the fucking memory issues were worked on all night. wtf"; "I fucking told you to flip the processes to newer smarter fsster better code type". Evidence: 5.0.9955 running stacks, SharedHttpClient interceptor 6.4 %, NativeCrypto.X509_verify and android_getaddrinfo; the scanner's client kept no idle connection. Test: Aate9965SharedPoolTest.

## R625. A coin's swap history is served from its held trades; its gap is paid once (5.0.9966)
HeliusSwapCandles7819 buys no Enhanced history page for a coin whose held trades (TradeRing9958) reach back to the 30 minute window's start or to a minute after its birth, or that already had a page bought this run: its bars come from those trades. Coordinator, 31 Dec: serve history from TradeRing9958 first and only pay for a gap once per coin; SolanaWallet: one in-flight read shared by callers and a short cache, balances read fresh right before a trade; keep the values each caller gets identical. Evidence: 5.0.9955, 305 pages and 30.5k credits in 21 min. Test: Aate9966SwapHistoryFromRingTest.

## R626. A wallet read is shared, never a send (5.0.9966)
SolanaWallet.rpc answers a read that is already on the wire with that answer, and one answered under 1.5 s ago again (each caller its own parsed copy); a send and every post-trade balance reset drop every kept reply; sends, statuses, transactions and blockhashes are never shared. Coordinator, 31 Dec: serve history from TradeRing9958 first and only pay for a gap once per coin; SolanaWallet: one in-flight read shared by callers and a short cache, balances read fresh right before a trade; keep the values each caller gets identical. Evidence: 5.0.9955, 756 calls, 521 repeats inside 10 s. Test: Aate9966WalletReadsTest.

## R407 amended in 5.0.9967. A running coin's own trades name its stage
Owner, 31 Dec on 5.0.9955: "its interpreting that data wrong". Before: a coin carried up by its own buyers (60 %+ of SOL bought, net in, near its high) but more than 60 % over its first print in the window matched no tape stage and read UNKNOWN; R267 refused 968 live buys in 21 minutes as unread. After: that shape is CONTROLLED_MARKUP, at any age. Still unnamed: 20 %+ off its high, or buyers under 60 % of SOL (prGVMC at its high with more SOL out than in).

## R627. Every coin's whole tape and launch line are kept past 48 h, for the lab only (5.0.9968)
CoinCorpus9968 writes every quiet coin's whole trade tape (time, side, SOL, tokens, wallet per trade) as one Rust-encoded record and one launch line (creator, birth, first heard, graduated, first-10-minute buyers and sellers, peak, AATE's first decisions) to files/corpus_9968, kept under 512 MB with the oldest non-runners dropped first, and leaves the phone with the data export. No decision reads it. Coordinator, 31 Dec: build AATE's own versions of the two public Hugging Face pump.fun datasets (a trade corpus of ~798k launches; a daily launch file) from what the phone already hears: every coin's full tape and a per-launch record, kept beyond 48 h within a fixed disk budget, oldest non-runners dropped first, exportable; data supply only. Test: Aate9968CoinCorpusTest.

## R954 amended in 5.0.9971. One dust buy is not a buyer
Owner, 1 Jan on 5.0.9969 LIVE: "much improvement"; coordinator: lock what works, fix the losers. Before (5.0.9952): any one buy in the coin's wave released the no-buyers wait. Cq9yT3 (0.01 SOL) lost 7.4 % on 9969; 2H3oWM (0.01 SOL) and CLuLCw (0.00 SOL) lost on 9793. After: the wave's buys must total 0.10 SOL or more. Still bought: CM8HcX (0.98 SOL), 613w3A (0.42 SOL), JDwf31, Ho6Q8Q, GSdYrk. No tape is unchanged (8LfGm2).

## R222 amended in 5.0.9972. A plain fast-lane wake is not started on an answered gate's facts
Owner, 1 Jan on 5.0.9969 LIVE ("much improvement"); the memory work continues. Before: the sweep (9730) and the second look (9728) skipped a coin whose inputs had not moved since its last pass stopped at a named gate, but a plain fast-lane wake still ran the whole pass: 950 such passes on 9969, 949 at the same gate. After: that wake is not started. Every event's own pass, a held coin, a coin that reached the lanes, any new fact and the 30 s clock still run it.

## R510. The read that showed the fall answers the stop (5.0.9973, amends R163)

Owner 31 Dec 2026 05:55 (Brisbane): "build anything thats common sense as you come across it mate"; Nov 29: buy and sell decisions must process rapidly so execution matches the decision.

Before: a stop with no venue read since its first ask waited for a newer read, even when the newest read already priced the bag past its line. After: that read confirms it at once; a read from before the breach still cannot refute it. Coin: Forever (6ycv3s) held 11.4 s on a -14.9 % read, closed -19.84 %.

## R511. One empty wallet snapshot does not close a holding (5.0.9973)

Before: one complete-looking snapshot without the coin closed the open position, even mid-sale. After: two distinct complete snapshots without it, both after the buy. Coin: Ho6Q8Q, whose trail sale failed at +13.8 s and sold 26 s later.

## R512. A curve coin in the lifecycle hold sells at its own trail line (5.0.9974)

Owner 31 Dec 2026 05:57 (Brisbane): "the trading process is meant to be fluid from end to end. locks, exits holds flips strategy all moving with the coin as it changes. you don't treat a 2k market cap fresh launch like you treat a coin at 2 million"; 05:55: "build anything thats common sense as you come across it mate".

Before: a lifecycle-held coin on its pump.fun curve held every trail down to half its peak gain (3d2rAL: +69 % on a +138.6 % peak). After: it sells at its own trail line, peak less its own R (about +96 % on 3d2rAL). Off the curve the hold is unchanged. Downside: a curve coin that dips past its own R and then runs again is sold before the second run.

## R628. A log row the table would drop is not written; a host is asked every 10 minutes (5.0.9975)
ErrorLogger writes WARN, ERROR, CRASH and LlmTuner rows at once and the other INFO rows at most every 10 s, only the newest 500 of them (the table keeps 500); every row reaches logcat at once. CachedDns9157 asks a host again after 10 minutes, serving the held answer meanwhile. Coordinator, 31 Dec on 5.0.9973 (868 s): take the next biggest allocation sources into Rust or fix them outright (DNS cache that really caches, grade writes batched off the heap, logger volume); don't touch entry/sizing/hold/stops/exits. Evidence: 5.0.9973, 164,717 rows into a 500-row table; getaddrinfo 5.8 % of running stacks. Test: Aate9975HeapChurnTest.

## R266 amended in 5.0.9976. 3d2rAL and JDwf31 are protected winners
Owner 1 Jan on 5.0.9973 LIVE: "happy!!!" (3d2rAL +105.7 %); on 5.0.9969: "much improvement" (JDwf31 +85.5 %). Before: 7 winners in the protected replay. After: 9; a build whose verdict on either buy read changes fails.

## R513. The advisor reads each coin and moves no setting by itself (5.0.9977)

Owner 1 Jan 2027 03:30 (Brisbane): "fix it", to the coordinator's read of the Self-Healing Advisor's proposal (stopLossPct +0.5, exitScoreThreshold +5.0 from CORE lane totals); 23 Dec 2026: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule".

Before: an LLM read lane and label totals and global settings (stop %, exit score, cooldowns) were changed by itself every 90 s to 5 min, and on Apply. After: the advisor names faults coin by coin (buy landing, entry, exit timing, give-back) with the part that owns each; no setting moves except through the tuner's rule (never a locked-rule key; others only with named coins and a registered replay, none registered yet). Coins: the 1 Jan proposal came from CORE's totals while JDwf31Ye, Ho6Q8Q and GSdYrkMk were its three trades. Downside: no setting is tuned automatically until a per-coin replay exists for it.

## R951 amended in 5.0.9978. A structural refusal names its structure
Before: a coin refused on structure read only STRUCTURAL_RISK_8136 (Dirtgod x8.57, 6SYZk4FF on 5.0.9973). After: its row and trace name the test that fired (one-wallet pump, sell-dominant tape, five-minute cascade, 3x chase from create, or the rug-prone stage's valuation air / thin-pool run-up). The refusal itself is unchanged.

## R629. The report never competes with the bot (5.0.9979)
The full report is built at background priority (the caller's priority given back), in one buffer sized from the last report, and the next report names the previous build's slowest sections. The Copy worker runs at background priority. Coordinator, 1 Jan: report generation off the bot first; text and every field unchanged; take anything else the press triggers off it. Test: Aate9979ReportBuildTest.

## R630. A closed lot is joined and rendered once per change (5.0.9980)
GrowthAccounting9528.read returns its kept join for the same rows and the same event snapshot, and each lot's line is rendered once for its exact contents. Coordinator, 1 Jan: move the five biggest sections (wallet lot rows first) now; text unchanged. Test: Aate9528GrowthAccountingTest.

## R514. A live coin's stop and trail in the sell optimizer are its own lines (5.0.9981)

Owner 1 Jan 2027 (Brisbane) 3:33 AM screens of 5.0.9973 live, sent with the 9973 report; 29 Dec 2026 02:23: "they need to move fluidly with each coin" (stops, trails); 23 Dec: no aggregate data.

Before: SellOptimizationAI sold a live coin at one learned stop width (-6 % to -10 %) and a trail at a learned share of its peak, whenever the per-coin exit had no fresh mark to hold it. After: on a live coin it stops at the coin's own line (minus its own R) and trails at its own trail line; with no own state it sends neither. Coins: FUSE (MOONSHOT, 9973 live) stopped at -7 %, closed -10.1 %. Paper unchanged.

## R631. A report section never writes text inside a lock the lanes wait on (5.0.9982)
SurvivorFollow9582.section and RunnerPreReady9555.section copy their rows under the lock and write after releasing it. Coordinator, 1 Jan: report generation off the bot; text and every field unchanged, proved with a byte diff on a fixed fixture. Test: Aate9982ReportOutsideLocksTest.

## R956 (5.0.9983). A curve buy does not chase the buyer ahead of it
Owner rule: "id rather it miss a little than keep buying losers"; coordinator relaying the exits worker 1 Jan: Gowohm's -4.4 % was the buy, filled 3.37 % over its decision. Before: a pump.fun curve buy could fill up to 2 % worse than its own quote. After: 1 %. Coins: Gowohm +2.03 % / -4.4 %, Ricky +1.06 % / -21.6 %, DCuxZQ +1.39 % / -5.0 % would not have filled; JDwf31, Ho6Q8Q, GSdYrk (within +0.09 %) and 3d2rAL (-1.35 %) still fill.

## R513 amended (5.0.9985)

Owner 1 Jan 2027 04:45 (Brisbane): "build are failing"; 28 Dec: "ensure we dont carry forward errors add the fix to the next build if not done already".

The governed set (keys no advisor or chat reply can move) adds entryCooldownSec, minHoldMins, maxHoldMinsHard, sentimentEntryBoost, sentimentExitBoost and sentimentBlockThreshold. Fixes 5.0.9977's seven red tests.

## R515. A live coin's exit bar, stop and take are its own (5.0.9986)

Owner 1 Jan 2027 04:39 (Brisbane), asked whether the exit score setting should stay 55 or go back to 58: "its all meant to be per coin and fluid as the hold developes".

Before: on a live coin the strategy's exit verdict used the exit score setting (55-58) plus the brain's global delta and fixed side bars 25-40; the setting was also read as a take-profit % that sold a live coin whole; the ordinary stop at the scheduler and risk doors was the lane's or the global stop; a lifecycle-held coin's own lines froze at the hold. After: the verdict bar is read from the coin's own exit scores in the hold; the ordinary stop is the coin's own line (minus its own R); the whole-position sweep and stamped take do not sell a live coin and the rapid take uses its own take level; a held coin keeps being read so its own trail is current. Coins: 3d2rAL (R512 read a pre-hold line); protected winners unchanged (none sold by these paths).

## R409 (5.0.9987). The bot remembers every winner and loser, coin by coin
Owner, 31 Dec 2026: "yeah dude wtf" (to: it learns very little from a win), "bro every winner the bot ever made needs to go in the l8st", "build it in rust obviously", "turn it on but the tokens still go to probation or the watchlist like normal to ensure we actually buy into winners".
Before: the case book (R257) compared a buy to three earlier coins of its setup for research only, and LiveTruth8064 refused a setup on its 6-hour average. After: every closed position is kept with its fingerprint, hold and exit, with no window, seeded from the saved reports, the case book and the phone's journal; at the final gate, after probation and the watchlist, two losing look-alikes (twice as near as any winner) refuse a LIVE buy by name, two winning look-alikes size it up 1.5x inside the depth caps. Coins: 3yEaii and E9TE8T refused; every protected winner and every seed winner still bought.

## R632. The readable Copy is made in Rust and is the Kotlin's text (5.0.9988)
ReportBudget8176.forCopy8176 asks ReportCopy9988 (native report_copy.rs) first; forCopyKotlin8176 stays the reference, runs when Rust cannot, and is compared on the first Copy of each native build. Coordinator, 1 Jan: report generation in Rust; report text and every field unchanged, proved with a byte diff. Test: Aate9988ReportCopyTest.

## R410 (5.0.9989). A coin is ordered, refused and sized by its own look-alikes, never by a 6-hour average
Owner, 31 Dec 2026: "yeah dude wtf" (to: it only learned from losses, on a 6-hour average, by setup name); "turn it on but the tokens still go to probation or the watchlist like normal to ensure we actually buy into winners"; HARD RULE 23 Dec: never grade or build on aggregate data.
Before: a lane + setup whose last 6 hours of live closes averaged below zero (n >= 5, mean + SE < 0) refused every coin of that setup, and a losing lane sized every coin at 0.6x. After: neither exists; the watchlist puts a coin with winning look-alikes first (+30 / +60) and one with two losing look-alikes later (-30), order only; the final gate refuses or sizes by look-alike coins (R409).

## R633. The bot stays a foreground service while it runs (5.0.9990)
FgsGuard9990 reads the process's importance every 10 s; a bot meant to run and looping without a foreground service gets BotService's heartbeat start (startForeground) at most every 30 s, and every foreground change is kept in files/fgs_9990.log for the next report. Coordinator, 1 Jan: a proper foreground service the whole time the bot runs; proved on the emulator with a Copy then another app in front. Tests: Aate9990FgsGuardTest, emulator background_after_copy.

## R411 (5.0.9991). Every trade the wallet ever made is read from the chain into the winner memory
Owner, 31 Dec 2026: "bro every winner the bot ever made needs to go in the l8st"; "we have the sol rpc connection we can check the historical trades surely".
Before: the memory held what the reports and the phone's week of journal held (216 closes from 15 Dec). After: once per install the wallet's own chain history gives every closed position, with each pump.fun buy's fingerprint read from its curve's trades in the minutes before it, at low priority on the free nodes only.

## R412 (5.0.9992). The old bots' trades and the whole journal go into the winner memory, with each old buy's high and market cap
Owner, 31 Dec 2026: "some of those trades are from old bots but we should be able to f8nd the trades from the value tokens etc"; "bro every winner the bot ever made needs to go in the l8st".
Before: the memory read the current wallet's chain history; old buys had no share of their own high or market cap. After: also every closed position of the phone's whole journal, and the history of each old wallet that signed a journal live buy; each old pump.fun buy carries its share of its own high (read back to its birth) and its market cap (recorded, or price x supply x SOL's dollar price from the journal); the owner's named winners are tagged.

## R634. The per-coin reads of the trade tape share one read connection (5.0.9994)
CoinLifeTape9603, TradeRing9958, TapeCandles9291, CoinTrades9914 and LaunchHour8628's per-coin reads (witnessed9573, tail8861, prints9248, history9257) read the tape through LaunchHourReader9994's one read-only connection, with the same queries; none opens the database itself. Coordinator, 31 Dec: flip the next biggest CPU and memory jobs, same outputs, one build each. Test: Aate9994TapeReaderTest.

## R513 history (5.0.9996)

Owner 1 Jan 2027 04:45 (Brisbane): "build are failing"; 28 Dec: "ensure we dont carry forward errors add the fix to the next build if not done already".

Test pins only: Aate9977AdvisorPerCoinTest names an ungoverned key; Aate9986CoinOwnExitBarsTest expects 75 for scores 40/50 alternating (usual 45 plus 3 of its own moves of 10).

## R513 history (5.0.9997)

Owner 1 Jan 2027 04:45 (Brisbane): "build are failing"; 28 Dec: "ensure we dont carry forward errors add the fix to the next build if not done already".

Test pins only: Aate9977AdvisorPerCoinTest names an ungoverned key; Aate9986CoinOwnExitBarsTest expects 75 for scores 40/50 alternating (usual 45 plus 3 of its own moves of 10).

## R516. A held coin gives back to its own line on its own bars (5.0.9998)

Owner 1 Jan 2027 04:39 (Brisbane): "its all meant to be per coin and fluid as the hold developes"; 31 Dec 05:57: "locks, exits holds flips strategy all moving with the coin as it changes. you don't treat a 2k market cap fresh launch like you treat a coin at 2 million".

Before: off its curve a held coin was sold at half its peak gain (unbanked, from +100 %) or at 45 % of its peak multiple (from +300 %), for every coin; the live quick take read the lane's take first. After: it is sold at its own line, its peak less its own R on the hold's own 15 m bars, once it has three of them; the shares only guard a coin without its own line; the live quick take reads the coin's own take level first. Coins: 3d2rAL (R512's line, now kept current since 5.0.9986); no protected winner was sold by the share rules.

## R635. The launch replay reads each finished launch once and drops spikes without a list per print (5.0.9999)
LaunchReplay8744.spikes8748 drops exactly the prints it dropped before, read in place; LaunchHour8628.forEachLaunch8756 reads into primitive buffers and takes a launch whose first-hour rows are unchanged (row count, newest row id) from ReplayLaunches9999 outside the heap; the launches the replay grades are the same, and grading still runs at the run's own SOL price, cost and delay. Coordinator, 1 Jan: find what pushed GC blocking from 5 % to 24 % on the 06:14 report and fix it first; the launch replay incremental, same results proven by diff. Test: Aate9999ReplayLaunchesTest.

## R413 (5.0.10000). A five-digit build number installs over a four-digit one, and a five-digit tag is one tag
Coordinator, 31 Dec 2026: main is at 5.0.9999; check everything that assumes a four-digit build before 5.0.10000.
Before: 35 test checks required a four-digit AATE_VERSION; refusal names read only four-digit tags. After: versionCode keeps rising (10499 to 10500); every version check takes any number of digits; a tag _1dddd is one tag.

## R517. The floor reads the bot's newest pool read; a live quick take sets no second tier (5.0.10001)

Owner 1 Jan 2027 04:39 (Brisbane): "its all meant to be per coin and fluid as the hold developes"; 31 Dec 05:55: "build anything thats common sense"; Nov 29: decisions must process rapidly so execution matches the decision.

Before: the profit floor sold only on its held exit quote, read every 15 s, so Axon sold at -3.4 % on the first red quote; 5.0.9986-9999 set the live quick take's 25 % tier at the coin's own lock level, a second slice beside that lock. After: a newer read of the coin's own pool or curve under the floor, net of its round trip, sells at once; the live quick take sets no tier; the report lists every live sale of the last 6 h with its clock. Coins: Axon (floor late), JDwf31 (would have lost 25 % at +53.9 % under 9986-9999). R515 and R516 amended.

## R414 (5.0.10002). A live buy reads its own trades first
Owner, 31 Dec 2026: "id rather it miss a little than keep buying losers"; 1 Jan: repeat the winning trades across the meme trader.
Before (R954/R930): a coin whose own trades were unread was never held; its trades were asked for and it was bought on the polled price. After: it waits up to 20 s while its trades are fetched, then R954 decides on them (unchanged); still unread after 20 s, it is bought as before.
Coins (1 Jan, read from the chain): held once read: Axon SHITCOIN -3.4 %, CQs48C -3.9 %. Bought once read: zCATS +18.3 %, FGynw1 +15.8 %, Axon CORE +6.1 %, FPmKgo +1.8 %.

## R636. A Cortex checkpoint retires the staged receipts it carried; a shadow checkpoint keeps five minutes from the last whole-graph encode (5.0.10004)
Every Cortex snapshot writes the staged shadow, training, forward and observation receipts it captured, and every committed checkpoint retires exactly those; a shadow checkpoint runs only WRITE_GAP_MIN_MS_9407 after the last whole-graph encode, unless SHADOW_GAP_BYPASS_10004 receipts are staged. Coordinator, 1 Jan: the Cortex save writes only what changed and no coin decision waits on it. Test: Aate10004CheckpointRetiresStagedTest.

## R518. A profit lock arms only with room for the coin's own move (5.0.10006)

Owner 1 Jan 2027 13:58 (Brisbane), with the 1:57 PM report: "its slipped backwards"; 31 Dec 05:53: "id rather it miss a little than keep buying losers"; Dec 28: "smaller losses bigger wins is the obvious target".

Before: under +20 % a live coin's floor sat at net break even plus 0.5 (R229) and armed on any green peak, so a sale's own seconds on chain carried it under entry: TaPQ4u -7.4 %, 9BjfPi flat, AE2i9N -13.4 %. After: the floor sits one of the coin's own 10 s moves above that and arms only with one more move of room; without room the coin's own stop and trail sell it. Coins: GSdYrk (protected) still sells where it did; floors from +20 % unchanged. R229 amended.

## R415 (5.0.10008). CORE waits on a young coin at its top until real buying comes, on a bar it learns
Owner, 1 Jan 2027: "build bith" (the 8 SOL check and a bar set from each coin's own history), after "its slipped backwards".
Before: CORE bought a coin minutes old at its own top on any buying; R311 could not judge a coin with no pace of its own. After: it waits until the coin's flow minute holds the learned bar of SOL bought (8 SOL to start).
Coins: wait EcWZCR -7.0 %, 6QQwDT -21.6 %; buy JDwf31 +85.5 %, Ho6Q8Q +14.3 %.

## R637. The launch replay grades its exits without an object per exit (5.0.10009)
LaunchReplay8744 grades every rule through exitNetRaw10009 and stats10009 on unboxed arrays, answer for answer and in order the same as exitNet8754 and stats8748 before it. Owner, 31 Dec 2026: "what other memory and CPU heavy processes should be flipped?" Test: Aate10009UnboxedExitsTest.

## R638. The edge model's seen seed reads only the rows appended since its checkpoint (5.0.10010)
While the labelled dataset is within DATASET_MAX_LINES, EdgeModel8537.seedSeen9204 restores the seen records and observation book of its last complete line from a checkpoint bound to the file's prefix digest, the build and the epochs, and reads only the rows after it, in order; anything else reads the whole file as before. Owner, 31 Dec 2026: "what other memory and CPU heavy processes should be flipped?" Test: Aate10010SeenSeedCheckpointTest.

## R416 (5.0.10012). SHITCOIN waits for a new coin to live, on a wait it learns
Owner, 1 Jan 2027: "the wait is what is making us money!!!!" (answering whether SHITCOIN waits until a coin is 90 seconds old).
Before: SHITCOIN bought a coin in its first seconds. After: it waits until the coin has lived the learned wait (90 s to start).
Coins: wait AdAE71 -27.3 %, Cq9yT3 -7.4 %, FnyVCx -16.6 %, AUuaD5 -24.8 %, 83Vvvw -24.9 %, BcqP39 -10.1 %; buy 5697cV +41.1 %.

## R417 (5.0.10013). A lane keeps its cold-start floors until its own head has learned
Owner, 1 Jan 2027: "changes we make are meant to be additive and tested to prove they dont send it backwards" (0 live buys on 10011 and 10012).
Before: the phone's 30th stored trade moved every lane off its cold-start score and liquidity floors at once. After: each lane leaves them only when its own entry head has learned (ADVISORY or better); under 30 stored trades every lane is cold, as before.
Coins: the 9973 run (JDwf31, Ho6Q8Q, GSdYrk, 3d2rAL) bought on the cold floors; from the 1:57 PM report they were gone with every lane head still BOOTSTRAP.

## R418 (5.0.10014). The live buy reads holders and liquidity from the coin's one record; a blank never scores
Owner, 1 Jan 2027: "the data issues were just meant to be fixed", "no patches dude. rewrite the code and siblings".
Before: the entry advisors asked outside providers for holders and liquidity and stamped "cascade blind" when they were dry; the rug check counted that label as 2 of its 3 blocking points. After: one holder record and one liquidity record on the phone; an unread one is asked for a fresh read and scores nothing; read facts score as before.
Coins: EYeqDo +511 %, FAXTtQ +303 % (held by the rug check on 5.0.10013).

## R419 (5.0.10015). A coin at its own top needs 5 SOL of buying
Owner, 1 Jan 2027 18:52: "5 sol. it really should apply where ever it makes sense".
Before: only young CORE coins at their top needed a SOL minimum (R415). After: SHITCOIN and EXPRESS at any age, and CORE from 10 minutes, also wait at 0.95+ of their own high until the read flow window holds 5 SOL bought. MOONSHOT is not held.
Coins: UXK6kw -2.1 % waits; cost CM8HcX +0.5 % waits. Not stopped by it: 9X9pqJ -3.5 % (5.18 SOL), GWsQFU -10.3 % (7.89 SOL).
Unproven downside: zCATS +18.3 % (1.52 SOL), FGynw1 +15.8 % (0.34), Axon CORE +6.1 % (0.15), FPmKgo +1.8 % (0.24) were bought on under 5 SOL; their heights and lanes are not all recorded, so any that was at its top in a held lane would wait.

## R419 amended (5.0.10016). The minimum buying at a coin's top is per coin
Owner, 1 Jan 2027 19:00: "shouldn't it be fluid per coin".
Before: a flat 5 SOL. After: 5 SOL at most; a coin whose size (market cap, half to twice) has live winners bought on less is held to the least of those. No winner of its size, or no cap read: 5 SOL.

**10017 amendment (R198).** Owner, 1 January 2027: "Use Helius when late", then "helius is the core".
Before: while the free node delivered, Helius's program stream stood down; while the free node ran late (9757), Helius's stream was switched off too and only held coins kept their own streams. After: Helius's program stream carries the trade tape whenever its own budgets allow (byte governor, credit share, 4 GB a day); the free node runs beside it as backup and carries the tape only while Helius has no transport.
Coins: 2Qdssq priced on 436 of 620 paired trades at 4:36 PM and 0 of 13 at 6:17 PM, when the tape had 709 trades in 5.6 min.

## R420 (5.0.10018). A paired trade priced a few seconds late is a live trade
Owner, 1 Jan 2027: "still doesn't trade the paired tokens on pump either".
Before: a paired pump.fun trade whose quote coin had no rate the second it arrived was kept and, once priced, taped as history only, so its buyer never counted as live.
After: priced within 60 s of its own chain second (the quote rate's own freshness), it is taped by the live path at its true lateness; older stays history.
Coins: 6gFGsR (quote D7UmaK) ran x12.2 while refused as "nobody bought"; none of 187 paired coins in the reports was bought.
