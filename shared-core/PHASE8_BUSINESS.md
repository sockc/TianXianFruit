# Phase 8 — Ordinary V2 business local save and dispatch

Existing iOS application path, independent development branch. No Android/server/financial-calculation changes.

## Findings
The existing ordinary save button already calls saveLocalAndClose without awaiting a server request. The separate save-and-enter-customer-count path, explicit legacy V1 authorization fallback, manual following-morning replacement and bill workflows still have online dependencies. Do not claim they are now fully offline.

## Implementation
- Clarify ordinary local save availability while cloud capability/overnight data is being checked.
- New queued intents carry an optional automaticReferenceRebind flag; missing field on older intents retains prior behavior. Only non-V69 ordinary input with all default deductions and no manual following-morning replacement opts in. Bind only nonnegative, nondecreasing source revisions; explicit zero, manually adjusted deduction, replacement and legacy intents retain their existing conflict handling. Rebuild exact request against fresh ledger/customer streams before sending. Never infer missing coverage as zero.
- Validate UUID and exact business date on enqueue.
- Existing TXBusinessV2Outbox remains the sole dispatch owner. SQLite BEGIN IMMEDIATE protects enqueue, cancel, and first queued reservation. The claim must match original intent scope and operation ID; cancelled intent cannot reserve, competing reservation fails. Legacy explicit reserve refuses active queue. V1 entry checks queued V2 as well. The durable queued payload contains the full local draft; existing draft backup remains. Once reserved, only lookup the original operation and exact readback.
- After dated-context preparation, queued dispatch rechecks scope, both cursors, ledger content revision, errors, coverage and the unchanged original intent.
- Added regression cases for default source binding, manual edits, old optional fields, two connections, cancelled queue and duplicate reservation. No change to settlement or historical correction path.

## Validation / limitations
Phase 7 candidate build was superseded/cancelled by new source commits. Latest iOS CI must pass before test IPA use; no server calls or actual device measurements. Native KMP remains isolated and not linked into existing app. Manual following-morning entry with unavailable source still requires source verification; no bypass. No release or server upgrade. Next: validate full candidate, connect saved historical settlement display without regeneration, then test actual ordinary purchase/business on dedicated test ledger.