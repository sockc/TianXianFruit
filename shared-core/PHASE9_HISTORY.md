# Phase 9 — Saved historical settlement first

## Actual iOS integration
- SettlementTableView now routes the selected day through TXSavedDailyReadRouter. Existing saved daily parent, or orphan daily child evidence, takes precedence over automatically evaluating TXDailySettlement092Policy. Missing standalone profit_distribution rows do not require regenerating saved settlements.
- Raw persisted amounts and names are displayed without deriving profit or allocating shares. Missing/invalid amounts remain unknown, not zero. The saved status is explicitly labeled original; standalone period cutoff and empty transfer arrays never infer effective settlement.
- Exact numeric parent identity and child dates/relationships are verified; duplicate/ambiguous parent or child records enter review mode. Selected-day transfer action list uses only unambiguously linked DAILY transfers. Original workbench/server authorization and pending recovery remain available.
- Existing preview and its write workflow remain unchanged, reachable on explicit expansion for saved days and normally for days with no daily evidence. No automatic recalculation of a saved day. Scope/date identity resets the expansion. No historical money, transfer, or settlement formula changes.

## Tests and limits
New XCTest covers saved snapshot without independent allocation/current master data, missing vs zero, partial registered transfer, duplicate parent, orphan, cross-date child, adjacent exact Int64, standalone cutoff, tombstones. Static guards protect routing and read-only behavior. Existing effective cutoff/fund calculation is unchanged; this is original status presentation, not a port of Android effective cross-day settlement status. No real ledger data inspected, no server deployment, no release. Actual historical purchase/business 409 diagnostics and protected correction are not yet completed. KMP remains isolated; actual app currently uses Swift ported safeguards.

## Next
Stop incremental feature work until full candidate build and iOS XCTest pass. Use the existing test-book path for concentrated acceptance of purchase, business, historical settlement and protected transfer behavior. Do not install an unverified artifact as the official release.