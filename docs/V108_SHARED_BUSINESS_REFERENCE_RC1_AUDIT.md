# V108 RC1 — reuse audit (not enabled)

## Verified source baselines
- Production Android V1.4.25 / Build 234: a28634bc07de87e35675db9d3f847d4c835d7d53.
- Historical reference client: dev/android-v1.5.1-shared-business-lifecycle, b27ac089203159b3c81c7f3faf949b9205cd68d7.
- Production server V1.0.107 RC3: activation succeeded in operator log; backend source and deployed manifest not yet retrieved. No server implementation claimed.

## Actual reuse candidates
| Historical code | V108 treatment |
| --- | --- |
| sync/UnifiedSharingClient.kt:186-214, LOCATION/COLLECTOR mappings and revision CAS | Reuse mapping storage/transaction after verifying V107 grant binding; do not revive old authorization independently. |
| sync/UnifiedSharingClient.kt:222-255, posting preference and preview | Reuse posting machinery, not an additional visible toggle. |
| sync/UnifiedSharingClient.kt:258-301, fence snapshot and background page | Verify old protected aggregate application and current DB schema, then reuse scoped sync. |
| ui/UnifiedSharingUi.kt:103-106, location/collector management | Bring mapping controls into existing V107 management, no card-level import button. |
| ui/SharedBusinessMainPanel.kt and old AppUi.kt:11468,13112 | Reuse own/shared contribution protections; do not replace V107 shared display/editor. |

## Current protocol boundary
- main CloudSyncManager.kt:4726-4743 only permits shared-business-reset routes; legacy unified-sharing requests cannot simply be enabled without server review.
- main SharedBusinessResetUi.kt:791-820 already has management and outbound default sharing. Its default switch applies on a new operating day; AppUi.kt:12578-12585 controls initial visibility of a new own record, and individual existing records have their own visibility switch. Do not treat any single local outbound record flag as authority for receiving unrelated records.
- Use existing shared management and existing sharing control(s), no new user-facing posting switch. Confirm server-authoritative day-level semantics before wiring automatic incoming posting. Source permission, record visibility, and receiving ledger eligibility must all be checked; no local optimistic state authorizes a financial mutation.
- Current tests/test_shared_business_reset_stage1.py and tests/test_shared_business_reset_edit_v2.py protect display-only snapshots from writing ledger data. Retain V107 view-only compatibility and do not delete/loosen those tests just to pass a build. Posting must use an explicit guarded reuse path, not write from cached card payloads.
- Maintain stable original source book + original record UUID and recipient book identity; LOCATION and COLLECTOR mappings persist and are revision guarded. Rename with unchanged identity is not a new mapping. New/invalid mapping blocks the entire affected source record only.
- Preserve source and local contribution amounts separately, prohibit derived/transitive export, keep all existing finance guards, transaction rollback, overnight links and idempotency. No historical bulk posting; existing settled/transferred rows cannot be rewritten.
- No separate accounting totals, no settlement formula/UI changes, no shared purchase, Web or iOS changes.

## Next gate
Retrieve exact V107 RC3 backend source/package; verify deployed new-files.json against source, then inspect old unified-sharing mapping/receipt/merge/refresh/lifecycle/fence functions, new visibility gates and grant revisions. Only then implement minimum adapter in an isolated candidate. Check compatibility of both old and current database migrations, and include PostgreSQL fault injection, source off/revoke, recipient off/on, mapping changes, multi-collector, same-location merge, cycles, retries, rollover and financial protection. No production runtime change before complete isolated acceptance.

This RC1 commit is a source audit, not a functional implementation, build or release.
