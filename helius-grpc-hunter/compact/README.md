# Compact public Pump event relay (prototype, not deployed)

The phone's 5.0.9861 pipeline snapshot reported 160 MB metered in 292 s
(~1.98 GB/h) and 76 MB on its free-tape socket. The existing public feed
already negotiates WebSocket compression. Compression after arrival cannot save radio bytes.

Measured on a read-only 15-second public-RPC capture on 29 December:
10,418 program frames, 1,539 successful program-event frames. Paired
event-authority coverage was exact for 1,198 inner-window signatures but
its JSON payload was slightly larger, so it is not an adopted alternative.
Modeled persistent per-message DEFLATE of the original program feed was
1,936,001 bytes. Compact batches of all successful event-bearing logs,
at 100 ms boundaries, gzip-compressed to 773,374 bytes (60.1% smaller);
Zstd to 693,009 (64.2%). Every retained event's slot, signature and full log
array matched byte-for-byte after JSON reconstruction. These are modeled
codec sizes, not measured device TLS, mobile usage or upstream indexer fees.

This prototype retains full log-stack provenance on each event, sends
ambiguous/truncated notifications as raw escape rows, and keeps all
successful event-bearing transaction notifications. Confirmed failed and
eventless notifications are omitted from the phone transport, not described
as successful trade data. The chain remains the original source of record.
No later peak or future data is added to a decision clock. The optional relay
uses a separate bearer token, TLS, one client, a 100 ms/size-bounded flush,
and terminates rather than silently skipping overflow or lost upstream.
The Kotlin decoder rejects oversized/invalid gzip and exposes sequence gaps.
Production connection, replay/reconnect validation, and phone measurement
remain mandatory before the APK selects it. Existing held/near-decision
streams are not removed.

Tests:
```sh
node --test helius-grpc-hunter/compact/*.test.mjs
# Optional public-source sample (Python websockets and zstandard required):
python helius-grpc-hunter/compact/measure.py
```

Optional server deployment only on a trusted persistent host with a valid
TLS certificate and separate strong token; no API key needed for its
public Solana log subscription. Do not expose a plaintext network endpoint
or use phone wallet credentials. No server has been deployed.
