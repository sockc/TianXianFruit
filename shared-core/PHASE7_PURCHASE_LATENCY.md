# Phase 7 — ordinary purchase sync latency and silent presentation

## Changes in existing iOS app
- The first successful ordinary purchase in each local-write worker pass uses a full preflight. Subsequent new ordinary purchases in the same verified scope may use an incremental pull from the committed cursor, only with available cache and a positive cursor. Plan completion and dedicated V69 dated-rule workflows retain full preflight.
- Each order still checks master identity, duplicate reconciliation, live capability, draft equality and immutable reservation. Cursor and content revision must remain unchanged during capability preparation. The actual POST retains its separate live authorization check.
- Ordinary purchase readback uses incremental refresh first, then full refresh if needed. Confirmation additionally requires coverage of the receipt cursor for ordinary non-V69 purchases.
- Purchase background refresh suppresses the normal busy banner on the purchase page and skips unrelated weather refresh. Concurrency guards, login/cache status and errors remain. Existing authorization presentation is retained while a fresh purchase capability query runs; denial or failure clears it.
- No second active queue, new endpoint, permission gate, historical finance modification, Android source change or production deployment.

## Verification boundaries
Static regressions verify the scope/cursor and transaction paths; existing iOS XCTest and candidate build are required. The earlier Phase 6 app build was superseded/cancelled by further changes, so cannot be counted as passing. No real network latency measurement or iPhone acceptance has been performed. First order of each pass still incurs full preflight; savings depend on multiple pending ordinary orders in a pass. The iOS app still uses the existing Swift workspace and dispatch path, not a linked KMP framework.

## Next
Verify latest candidate build; add measured test-book checks for rapid consecutive saves, background/foreground recovery and network failure. Then address the existing business editor's network-dependent save/entry path and preserve settlement-linked history guards.