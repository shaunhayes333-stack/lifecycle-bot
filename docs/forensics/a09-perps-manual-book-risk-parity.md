# A09 — Perps manual and scanner book-risk parity (partial)

Exact baseline `cebfce6`. Original A09 in [the audit index](aate-audit-closure-index.md).
The earlier isolated LIVE risk book is present. On the exact baseline,
automated `shouldTakeTrade` consulted that book using the 30-daily-open
limit and existing LIVE loss gate (15%), or the 30 active PAPER-position
limit. `manualOpen`, also reused by a network-signal ingress, invoked
`executeSignal` without `shouldTakeTrade`. The shared admission called
by `executeSignal` and the downstream local `openPosition` did not
apply those desk limits. Shared canonical sizing was not sufficient to
establish quota parity.

The shared execution now applies the **existing** mode-specific gates
before price retrieval and checks again before dispatch/open, retiring the
existing intent without opening if the book changed during admission.
Scanner-specific score/confidence behavior stays scanner-only. No limits,
mode balances, sizing, same-market restrictions, exits, or legacy
persistence keys changed. The second read does not make quota admission
an atomic reservation across simultaneous requests.

Six focused offline Kotlin tests passed against actual daily risk/helper
code and source wiring: PAPER 29 vs 30, LIVE 29 vs 30 and same-day -15%
boundary, unrelated PAPER results cannot trip LIVE, and legacy uncertainty
stays a LIVE refusal. The original source fails the shared-boundary test.
142 locked checks passed. No Android runtime, credentials, provider calls,
orders, or publishing.

**Still open:** the existing Perps legacy migration deliberately refuses
same-day unattributed LIVE risk; no saved-device historical data was
available to demonstrate authoritative recovery of that day. EXPRESS
still shares daily/native risk counters across modes after its exact
terminal ownership fixes. Its legacy aggregate cannot be split without
reconciling exact mode-stamped fills, partials and outstanding opens;
zeroing or attributing it to either mode would not preserve protection.
Do not merge its risk/migration into this change.
