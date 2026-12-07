# Android V1.4.7.148 RC6 — existing account collaboration

- **No newly registered test account, no `iOS_TEST_` book-name requirement.** The invitation is sent from an already existing ledger, signed in with its existing OWNER account.
- Android UI displays the invitation controls only when the current ledger is cloud-enabled, the current account has OWNER permission, and the server's authenticated V71-compatible capability explicitly reports enabled. This remains **server authorization**, not a local permission grant.
- Corresponding isolated V77 server candidate uses `tianxian_purchase_collab_v77_existing_enabled=false` plus an explicit `tianxian_purchase_collab_v77_existing_book_ids` allowlist. Both must be configured; default is closed. An account's display name is never a whitelist key.
- The server still validates each request's OWNER, immutable book UUID, invitation identity, recipient account, revision and expiration. Only a user belonging to/owning a different active ledger may be invited. No membership, finance or settlement permission is granted.
- **This branch does not add task claim, completion or formal purchase writes.** Those remain separately gated behind V72/V73, which require an independent real PostgreSQL concurrency acceptance before enabling on any existing real ledger.
- The isolated V77 package is separate from the Android source and has **not** been applied to production. Until that server candidate is deployed to a separately verified environment, current production servers report the capability disabled and the invite UI stays hidden.
