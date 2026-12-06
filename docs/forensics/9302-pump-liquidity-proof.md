# 9302: Pump pair custody evidence

## Proven implementation defects

`PoolLock8895.pumpSwapPool8937` previously required the requested mint's other pool asset to be WSOL, USDC or USDT. The LP burn fraction is a ratio of LP token supplies and does not require a quote-asset price. This prevented the existing reader from decoding valid PumpSwap pools paired with another Pump coin. The decoder now accepts either exact pool mint, with distinct nonzero base/quote identities. The reader still requires the PumpSwap owner and Pool discriminator, and now verifies the LP mint's documented PDA, token-program owner, initialized mint layout and supply bounds.

The old reader fetched the pool and LP mint separately. A withdrawal between those reads could reduce the mint supply while leaving the older denominator in memory, falsely resembling a direct burn. The revised reader obtains both accounts in one `getMultipleAccounts` response, checks its slot, revalidates both identities and calculates `(pool.lp_supply - lp_mint.supply) / pool.lp_supply`. A zero initialized LP mint supply is valid; an absent/uninitialized mint, malformed token account, zero denominator or supply greater than the pool's total is not proof. A new deposit can dilute the burned share. The existing 70% threshold and live freshness requirements remain in force.

`PumpFunCoin9032.programKnows9032` also failed to consume `PumpMints9105`'s existing program attestation. The registry let a suffixless mint pass the namespace check, but LP proof still waited for a curve key, reserve reading, graduation flag or another RPC. A verified CreateEvent, an unpriced verified TradeEvent, or a restored registry entry can precede those secondary records. The LP-origin check now consumes the same full-mint registry evidence. This does not infer origin from an ordinary PumpSwap pool or a vanity suffix. The existing Mayhem supply exclusion remains.

All registry writers were inspected: creation/trade registrations require the Pump program's event-emitter stack; migrated-pool registration requires index 0 and the Pump-derived pool authority; local route/executor registrations require verified curve/canonical-pool account ownership and decoding. `PumpMints9105` has retained this registry since commit `d2c96df6f`; it stores full mint keys, not prefixes. Its generic internal registration API remains responsible for accepting only attested callers.

## What the recovered data does and does not prove

The runtime 9301 report at 22:26 Brisbane records 29 PumpSwap `LOCKED` reads and seven `UNLOCKED` reads. The reader already existed; it was not missing for every PumpSwap pool. `NOT_DLMM_pAMMBay6` is the auxiliary DLMM holder-spread reader's venue classification. It is not a claim that the PumpSwap burn reader is unsupported.

These three source examples were observed **before** the 9301 session, which started about 22:12 Brisbane on 6 December 2026:

| Full mint | Pool named in research record | Observation |
| --- | --- | --- |
| `GcGpQVdsy34M2Uryir41XTzqAmFPUTaYncQTgWmPn1zB` | `ECsbRcHWeqQqjCe2QTU7kriJec3ryVAV9YwCHYJEx19K` | Research line 220257, decision `1796557810275`, `LP_BLOCKED:LT30/NOT_DLMM_pAMMBay6` |
| `4dvVkWTvnbXLv4m6KXxR8WZXW6dCFKGs5z1wrBB1QkKU` | `GqrGneKD7sG2Gi83Q4qv1zD6v5bVLtpDAY1FYE7NZ835` | Line 219404, decision `1796557347334`, LP pending; line 219995 later records `LT30/NOT_DLMM_pAMMBay6` |
| `2LDtr4LtjmcbwPqha61j61r6HSSzbfgTGRzaf9KtAaCh` | `GCBmQyorBQcFWziZwgHyoWkTZrrk6mEpPsCtn21HEECq` | Line 219878, decision `1796557317599`, LP pending |

Source: `aate_edge_research_8877_1796559988869.jsonl.gz`, one-based decompressed line numbers. These exports do not contain the pools' quote mints, LP mint accounts, same-slot supplies or registry-attestation state. Their exact LP refusal cause therefore remains **unproven**. Later positive price peaks do not prove executable profitability or custody. The code repair is supported by the decoder and protocol definition, not by assuming these three pools were safe.

The adverse-provider path was checked: `TokenSafetyChecker.chainLocks8937` already requests pools reported below 70%, unless a positive chain proof is held. `PoolLock8895.askable` contains no provider-LT30 exclusion. A positive provider proof remains available when the new chain reader cannot establish its own proof.

## Sources and validation

- [PumpSwap Pool layout and LP supply semantics](https://github.com/pump-fun/pump-public-docs/blob/main/docs/PUMP_SWAP_README.md)
- [Current Pump AMM IDL](https://github.com/pump-fun/pump-public-docs/blob/main/idl/pump_amm.json), retrieved blob SHA `d907b16a91f035aeb3c3182bfa0972a91bf23a86`
- [Pump coin quote pairs](https://github.com/pump-fun/pump-public-docs/blob/main/docs/instructions/CREATE_WITH_PUMP_COIN_QUOTE.md)
- [Canonical migrated pool authority](https://github.com/pump-fun/pump-public-docs/blob/main/docs/PUMP_SWAP_CREATOR_FEE_README.md)
- [Solana multiple-account RPC](https://solana.com/developers/docs/rpc/http/getmultipleaccounts)
- [SPL Mint layout](https://github.com/solana-program/token/blob/main/interface/src/state.rs) and [Token-2022 account types](https://github.com/solana-program/token-2022/blob/main/interface/src/extension/mod.rs)

`Aate9302PairedPoolLockTest` tests custom quotes, the published LP PDA, wrong owner/mint/PDA rejection, initialized zero supply, Token-2022 account types, malformed supplies, the unchanged 70% boundary and a coherent withdrawal snapshot. `Aate9105SuffixlessPumpTest` adds attestation-to-LP propagation, foreign emitter rejection, exact-mint separation and reset coverage. These are proof and propagation tests; they do not establish that any historical blocked order would have filled profitably.
