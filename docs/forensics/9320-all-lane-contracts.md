# 9320 lane and trader contract inventory

12 canonical native lanes plus 8 other visible trading/research desks; names are not a runtime enablement assertion.

**M01 remains open for end-to-end trading evidence.** The matrix names current source owners. The companion JSON preserves every one of the 739 retained lane/setup entries; the CSV exposes each setup, prior and stable bin. Runtime enabled state, price/quote availability, protective execution and profitable outcomes require actual receipts. A menu entry can be conditionally retired and must still pass its current mandate.

| Lane / desk | Entry producer | Holding intent | Exit / partial owner |
| --- | --- | --- | --- |
| QUALITY | `v3/scoring/QualityTraderAI.kt` | depth/holder quality | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| BLUECHIP | `v3/scoring/BlueChipTraderAI.kt` | established swing | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| SHITCOIN | `v3/scoring/ShitCoinTraderAI.kt` | launch/meme entry | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| EXPRESS | `v3/scoring/ShitCoinExpress.kt` | short continuation | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| MOONSHOT | `v3/scoring/MoonshotTraderAI.kt` | runner | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| PROJECT_SNIPER | `v3/scoring/ProjectSniperAI.kt` | launch/pre-ignition | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| DIP_HUNTER | `v3/scoring/DipHunterAI.kt` | dip/recovery | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| MANIPULATED | `v3/scoring/ManipulatedTraderAI.kt` | observed pump structure | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| TREASURY | `engine/TreasuryBrain.kt` | cash-flow scalp | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| CASHGEN | `v3/scoring/CashGenerationAI.kt` | cash-flow scalp | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| CYCLIC | `engine/CyclicTradeEngine.kt` | cyclic/compound | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| CORE | `v3/scoring/UnifiedScorer.kt` | core named setup | `engine/Executor.kt; engine/cortex/CortexExit7897.kt` |
| COPYTRADE | `engine/CopyTradeEngine.kt` | copied wallet intent; exact source wallet/position outcome | `engine/CopyTradeEngine.kt` |
| LLM_LAB | `engine/lab/LlmLabTrader.kt` | lab/research proposal; requires canonical authorisation | `engine/lab/LlmLabTrader.kt` |
| CRYPTO_ALT | `perps/CryptoAltTrader.kt` | spot/alt named tactic | `perps/CryptoAltTrader.kt` |
| PERPS | `perps/PerpsTraderAI.kt` | long/short plan | `perps/PerpsTraderAI.kt` |
| FOREX | `perps/ForexTrader.kt` | sealed forex setup/session | `perps/ForexTrader.kt` |
| METALS | `perps/MetalsTrader.kt` | sealed metals plan | `perps/MetalsTrader.kt` |
| COMMODITIES | `perps/CommoditiesTrader.kt` | sealed commodity plan | `perps/CommoditiesTrader.kt` |
| TOKENIZED_STOCK | `perps/TokenizedStockTrader.kt` | stock position plan | `perps/TokenizedStockTrader.kt` |

## Evidence and remaining work

The twelve native source paths share canonical admission, immutable position entry identity and exact-lot execution. The mapping is checked by retained 7616/8213/8535/9309 regressions; these do not imply that every source has passed a full live round trip. COPYTRADE retains the 9311 wallet/position evidence chain. Cross-asset desks are covered individually in the 9320 execution/accounting matrix.

For each actual example, join full asset, mode, candidate revision, named setup, position ID, observed buy band, size, fees, source-clock entry, held plan, partial quantities, final proceeds and the exact learner ACK. Preserve adverse and unavailable-input controls. Only observed runtime configuration determines whether a desk is enabled. The full audit closure requirement is unchanged.

Source hashes and exact owner paths are in [9320-all-lane-contracts.json](9320-all-lane-contracts.json). Every retained native menu row is in [9320-all-lane-setups.csv](9320-all-lane-setups.csv).
