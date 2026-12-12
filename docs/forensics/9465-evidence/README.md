# 9465 evidence package

This directory retains compact source, test, replay and resource receipts. Paths inside owner receipts identify the original execution harness; the compact package does not imply that every temporary harness is included here. The checked-in Android test classes and CI workflows remain the integration gates.

`original-evidence-texts.zip` preserves the exact original bytes of files requiring publication formatting. `evidence-text-normalization.json` records both hashes and every transformation. CSV line endings are normalized with equality checked for every parsed field; logs retain their content with a single final newline. Source patches are stored as lossless `.patch.gz` or `.diff.gz` so their meaningful context whitespace remains intact. No data values, source behavior, assertions or test results were changed.

`evidence-inventory.json` is the final published-file inventory. Earlier receipts preserve hashes of their original captures; use the normalization map to resolve the corresponding formatted copy or exact archived original.
