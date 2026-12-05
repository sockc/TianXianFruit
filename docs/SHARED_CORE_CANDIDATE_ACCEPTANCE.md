# Shared Core candidate acceptance — Phase 10

## Candidate under verification

App source commit: 811e8cafaa882e2a056373f81e8a5d51d90e76d0.
iOS candidate workflow: https://github.com/sockc/TianXianFruit/actions/runs/47572099960
Shared core workflow: https://github.com/sockc/TianXianFruit/actions/runs/47572126456 (JVM and native jobs passed).
At review, the iOS static safety check passed and the device build was still running. Previous candidate runs were cancelled by successive source changes; do not count them as passed. Freeze app source until this run completes. This documentation-only commit does not modify iOS, Android, server or build configuration.

The candidate is based on iOS 1.0.7 Build 146 and retains the existing bundle identity and release metadata. It is not a new official release. A test IPA can replace the installed application; before installing, confirm no unsynced formal entries or unresolved operations, and protect existing app data. Use a dedicated iOS_TEST_ ledger with both devices, not the formal ledger. No production financial test writes or gate expansion. Existing test-book permissions must permit the scenarios; otherwise mark blocked, not passed.

## One concentrated device acceptance (after CI success)

1. Local purchase: with cached verified master records, disconnect network, save two ordinary purchases with distinguishable lines; editor closes immediately, pending records remain after relaunch. Reconnect, verify exact orders and line totals on Android, one cloud order per operation. Do not delete/reinstall to simulate a restart.
2. Business: save a new date/location with two collectors, normal deduction settings, no manual following-morning replacement. Verify local save while disconnected, then reconnect; check revenue, exact date/location/collectors and overnight attribution on Android. Verify no duplicate record on repeat synchronization. If source is unavailable or conflicts, retain local input rather than inventing zero.
3. Ordinary history: choose a test date with no settlement/transfer, edit one purchase and one business field, verify Android result. Test permitted deletion of a disposable record with no financial links. If denied, record the exact UI error once; do not keep resubmitting.
4. Saved history: select a test date with a previously saved daily settlement and known original allocations/transfer registration. Compare saved figures with Android, including any partial registration. Missing independent profit rows must not force recalculation. Do not regenerate settlement or modify original transfers just to test display.
5. Protected history: choose test-only date with actual registered transfer; attempt to open correction and verify the guard/preview. Do not confirm destructive action. Original settlement, allocation and transfer records remain unchanged. If only read-only view is authorized, mark as protected and record the reason.

For each case, record PASS / FAIL / BLOCKED plus the failing action and exact error only if needed. Do not send passwords, bearer tokens, or full ledger exports.

## Historical HTTP 409 audit

Observed client code, not a diagnosis of a particular server response:
- CloudAPI.request currently only extracts a string detail, truncating at 180 characters. Structured error detail may be lost.
- LedgerViewModel.v33Run stores local history sending state before the POST. On selected HTTP rejections, it queries the original operation. If no receipt is found, 400/403/409/422 marks the local intent rejected; uncertainty remains locked for other failures. Existing behavior must not be widened into automatic resubmission.
- syncLocalHistory then reports a generic 409 for rejected intents. Original server reason is not persisted in TXLedgerV33Proposal. The generic message does not identify which financial check failed.
- History targets bind ledger cursor, row revisions and in some cases the customer stream and V64 finance proof. An unrelated cursor change, source change, unavailable permission, linked plan/bill, or saved finance may require different remediation. No actual failing response or current server settings were inspected.
- For a future diagnostic fix, retain only sanitized, bounded rejection status and reason with the original local intent; keep it out of the immutable request/hash and preserve legacy decoding. Never auto-rebase a financial correction or treat a missing receipt alone as permission to repeat a POST.

## Release gate

No merge/release until full candidate build and XCTest complete, concentrated test-book acceptance passes, and remaining history failures are explained. Existing Android and server stay unchanged. The KMP framework is still isolated: current app uses the ported Swift transaction safeguards, not a common linked runtime. Do not claim full shared-core migration, effective cross-day settlement parity or historical write compatibility until independently verified.
