# Metadata warm-start ordering index

This continuation targets audit R01, R02, D01 and N60. Runtime sampling identified `TokenMetaCache.warmStart` as a top application frame. The actual warm query prioritizes positive last interaction, then interaction time, then last seen time. Existing indexes did not match that leading expression, so SQLite scanned and sorted the complete archive before returning the existing 4,000-row working set.

Schema version 6 adds an expression index matching that exact ordering. The query, selected columns, default working-set limit, archive retention and metadata fields are unchanged. An upgrade also creates additive columns before dependent indexes: the previous ordering could fail on the oldest archive, where `last_interacted_ms` did not yet exist. The migration remains idempotent and never drops or rewrites archived rows.

## Verification

Four new tests execute the complete actual metadata owner against real SQLite through the Android API boundary: exact warm results and query plan, version-5 migration, oldest-schema migration, and the default 4,000-row working set while retaining all archive rows. Two retained queue-release/retry tests also pass. The frozen original owner fails three of these six tests: both missing-index assertions and the oldest archive migration. Source and test hashes are in the [receipt](9325-metadata-warm-index.json).

On an untouched copy of the supplied metadata database, all 683,852 archive rows remain. Before and after index creation, all 22 columns and order of the selected 4,000 rows are exactly equal. The original plan performs a table scan and temporary sort; the changed plan uses the new index without a temporary sort. Three host SQLite reads take 1.201, 1.186 and 1.181 seconds before the index, and 0.01345, 0.01483 and 0.01330 seconds afterward. The one-time index build takes 0.444 seconds and adds 11,988,992 bytes to that database copy.

The size and one-time build cost are real tradeoffs. These timings are host SQLite measurements, not Android migration or startup promises. Device gates must verify the additive upgrade and new-process startup. This change cannot by itself explain or close every observed minute-long heard-to-decision delay.
