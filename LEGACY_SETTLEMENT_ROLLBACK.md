# V1.4.35 Build 245 — legacy settlement rollback candidate

Source baseline: V1.4.31.1 `1d93d1ce0c1051c695285026f5fe2a0ce57fc770` (pre-V115). Previous release: V1.4.34 `f58485603d9eb1a732833595f040cea693f60974`.

This branch intentionally restores the pre-V115 Android implementation, not the V115 finance UI with cosmetic changes. The baseline also restores the older shared-business client implementation; future shared-business enhancements must be ported selectively without altering the legacy finance contracts. Keep 05:00 operating-day behavior and verify overnight cash attribution.

## Release blockers

- Obtain a consistent production backup, and read-only reconciliation of native and V115 finance records, cutoff actions, payment/undo/delete journals and outstanding balances for admin, lin and ming. Verify no pending/unknown operations; preserve all recorded payments and history. Do not delete or replay production financial data blindly.
- Verify compatible server gate state and old API semantics; do not assume a closed direct gate alone establishes data equivalence. Retain the database schema and all records. No production server modification is authorized by this candidate alone.
- Verify non-destructive upgrade from Build 244 to 245 (same signing key, applicationId, local database and sync state). Run unit/source regressions and signed Android build, then device tests for daily settlement, full/partial payment, undo, cutoff through today, history, three-account balances, repeated entry, interrupted network and 05:00 boundary. Ensure old balance equals independently reconciled ledger data, including direct-era transactions.
- The rollback branch forks from the old commit. A normal three-way merge into the current main would retain newer code. Integrate with a reviewed rollback commit whose tree matches this candidate (never force-reset main), then verify exact tree and CI. Do not publish until the financial and device checks pass.

Future development: shared business in the business screen only; source visibility, permission, edit synchronization, historical authorization, adjacent-day receipts and background refresh. No new settlement path or automatic finance writes.

## RC2 source review (2026-12-16)

Server Library RC1 rollback package documents a previous read-only observation: one admin direct cutover from 2026-12-15, no direct finance operations or cutoff/profit receipts, two captures and one lin history archive. This is historical evidence, not current production clearance. Package SHA256 manifest and 4 gate-policy unit tests passed locally. Fresh production preflight and isolated PostgreSQL rehearsal output are required; no production apply until verified. Old UI uses AppDatabase.settlePartnerThroughDate(partnerId,date) directly. Device repeated-cutoff and interruption tests remain required.

## RC4–RC6 release record (2026-12-16)

Signed candidate `19713e1dd36c3888b9169604263e44f395a81332`: Actions #857 (signed APK, 155 Python tests and Android checks) and #959 passed. User reported APK installed and initial use normal. Fresh production preflight and isolated PostgreSQL rollback rehearsal passed. Production apply completed with same server/PG images, exact 20-gate change, zero cutover markers and enabled direct preferences, one archive and two captures retained; consistent backup created. User explicitly requested official release following server cutover. No independent post-cutover device matrix or crash reproduction has been supplied; continued real-use verification is required. Do not manufacture financial operations to test production. Freeze legacy settlement contracts outside explicitly approved serious bug fixes.
