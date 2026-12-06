#!/usr/bin/env python3
"""V0.4.3: atomic purchase endpoint is explicitly gated; raw sync push remains test-only."""
from pathlib import Path

root = Path(__file__).resolve().parents[1] / "Sources"
swift = {p.name: p.read_text(encoding="utf-8") for p in root.glob("*.swift")}
regular = swift["CloudAPI.swift"]
stage = swift["StagingPurchaseAPI.swift"]
policy = swift["StagingPurchaseModels.swift"]
coordinator = swift["StagingPurchaseCoordinator.swift"]
outbox = swift["TestDraftStore.swift"]
ui = swift["StagingPurchaseUploadView.swift"]
keychain = swift["TestSyncCredentialStore.swift"]

for name, code in swift.items():
    if name != "StagingPurchaseAPI.swift":
        assert '"/api/v1/sync/push"' not in code, f"Business push outside test transport: {name}"
    for forbidden in ("/customer-analytics/push", "/api/v1/books/restore",
                      "/api/v1/books/purge", "/api/v1/admin/"):
        assert '"' + forbidden + '"' not in code, f"Forbidden path: {name}"

assert '"/api/v1/sync/push"' not in regular
assert '"/api/v1/sync/pull"' in regular
assert '"POST", "/api/v1/sync/push"' in stage
assert 'productionURL = "https://sync.830888.xyz"' in policy
assert 'parts.host?.lowercased() == productionHost' in policy
assert 'parts.scheme?.lowercased() == "https"' in policy
assert 'role == "USER"' in policy
assert 'books.count == 1' in policy
assert 'book.name.hasPrefix(TestWritePolicy.prefix)' in policy
assert 'book.id == sourceBook.id' in policy
assert 'book.role == "OWNER" || book.role == "EDITOR"' in policy
assert "requireBookScope" in stage
assert "validateSession" in stage
assert "func resume(" in stage
assert '"/api/v1/auth/me"' in stage and '"/api/v1/books"' in stage
assert "SecureStore.write" in keychain
assert "session.token" in keychain
assert "let password:" not in keychain
assert '"password":' not in keychain
assert "TestSyncCredentialStore.load" in coordinator
assert "TestSyncCredentialStore.save" in coordinator
assert "forgetTestLogin" in coordinator
assert "prepareAndUpload" in coordinator
assert "StagingPayloadBuilder.itemEvents" in coordinator
assert "job.startedItemIDs = started" in coordinator
assert "to: .sendingOrder" in coordinator and "to: .sendingItem" in coordinator
assert "api.readback(" in coordinator
assert "needsReview" in coordinator
assert "itemRequestStarted" in coordinator
assert "childParentID = canonical" in coordinator
assert "previous.startedItemIDs" in outbox
assert "previous.extraItems" in outbox
assert "previous.childParentID" in outbox
assert "androidReview" in outbox
assert "lockedForUpload" in outbox
assert "MultiPurchaseEditorView.swift" in swift
assert "StagingPurchaseExtraItem" in policy
assert "prepareMulti(" in policy
assert "static func itemEvents(" in policy
assert "verifiedItemSyncIDs" in swift["PurchaseReadbackAudit.swift"]
assert "pendingItemSyncIDs" in swift["PurchaseReadbackAudit.swift"]
assert "item.link_count" in swift["PurchaseReadbackAudit.swift"]
assert "StagingSyncMaterializer.latest(all)" in stage
assert "TestWriteLabView.swift" in swift
assert "typedBookID" not in swift["TestWriteLabView.swift"]
assert "typedBookID" not in ui
assert "stagePassword" not in ui
assert 'Label("上传测试账本"' in ui
assert "confirmAndroidReview" not in ui
assert "return false" in swift["TestWriteModels.swift"]  # raw drafts cannot push directly
business = swift["BusinessUploadCoordinator.swift"]
policy_business = swift["TestBusinessUploadModels.swift"]
view_business = swift["BusinessUploadView.swift"]
assert "api.pushSingle(job.event" in business
assert "api.validateSession(auth)" in business
assert "BusinessUploadPolicy.conflict" in business
assert "job.state = .sending" in business
assert "try storage.saveBusinessJob(job)" in business
assert "BusinessUploadPolicy.verified" in business
assert "book.name.hasPrefix(TestWritePolicy.prefix)" in business
assert "androidSyncID" in policy_business
assert "store_daily_record|" in policy_business
assert "receipt_splits_json" in policy_business
assert "production-scoped-testbook:" in policy_business
assert "coordinator.inspect" in view_business
assert "isolated_business_jobs" in outbox
assert "businessJob(id: draft.id" in outbox
assert (root.parent / "Tests" / "BusinessUploadTests.swift").exists()
editor = swift["TestBusinessEditCoordinator.swift"]
edit_policy = swift["TestBusinessEditPolicy.swift"]
edit_ui = swift["TestBusinessEditView.swift"]
assert "api.pushSingle(sending.proposed" in editor
assert "api.validateSession(auth)" in editor
assert "TestBusinessEditPolicy.unchanged" in editor
assert "TestBusinessEditPolicy.confirmed" in editor
assert "try store.saveBusinessEditJob(sending)" in editor
assert "sending.state = .sending" in editor
assert "TestSyncCredentialStore.load" in editor
assert "book.name.hasPrefix(TestWritePolicy.prefix)" in editor
assert "rowVersion + 1" in edit_policy
assert "receipt_splits_json" in edit_policy
assert "BusinessUploadPolicy.androidSyncID" in edit_policy
assert "isolated_business_edit_jobs" in outbox
assert "coordinator.submit" in edit_ui
assert "coordinator.inspect" in edit_ui
assert (root.parent / "Tests" / "TestBusinessEditTests.swift").exists()
remark = swift["PurchaseRemarkEditPolicy.swift"]
remark_upload = swift["PurchaseRemarkEditCoordinator.swift"]
remark_ui = swift["PurchaseRemarkEditView.swift"]
purchase_details = swift["PurchaseCloudDetailView.swift"]
business_review = swift["BusinessEditCloudReview.swift"]
assert "PurchaseRemarkEditPolicy.prepare" in remark_upload
assert "PurchaseRemarkEditPolicy.unchanged" in remark_upload
assert "PurchaseRemarkEditPolicy.confirmed" in remark_upload
assert "api.pushSingle(sending.proposed" in remark_upload
assert "try store.savePurchaseRemarkJob(sending)" in remark_upload
assert "api.validateSession(auth)" in remark_upload
assert "TestSyncCredentialStore.load" in remark_upload
assert "book.name.hasPrefix(TestWritePolicy.prefix)" in remark_upload
assert "receipt_splits_json" not in remark
assert "purchase_order" in remark and "purchase_item" in remark
assert "attachedChildren" in remark and "childrenEqual" in remark
assert "original.rowVersion + 1" in remark
assert "isolated_purchase_remark_jobs" in outbox
assert "cancelUnsentRemark" in outbox
assert "coordinator.submit" in remark_ui
assert "coordinator.inspect" in remark_ui
assert "PurchaseRemarkEditView" in purchase_details
assert "BusinessEditCloudReview" in swift["TestBusinessEditView.swift"]
assert "not Android" in business_review or "not proof" in business_review
assert (root.parent / "Tests" / "PurchaseRemarkEditTests.swift").exists()
assert (root.parent / "Tests" / "BusinessEditCloudReviewTests.swift").exists()
audit_policy = swift["TestSyncAuditPolicy.swift"]
audit_coordinator = swift["TestSyncAuditCoordinator.swift"]
audit_view = swift["TestSyncAuditView.swift"]
assert "TestSyncAuditPolicy.audit" in audit_coordinator
assert "transport.pullAll(session)" in audit_coordinator
assert "transport.validateSession(session)" in audit_coordinator
assert "TestSyncCredentialStore.load" in audit_coordinator
assert "book.name.hasPrefix(TestWritePolicy.prefix)" in audit_coordinator
assert "businessJobs" in audit_coordinator
assert "businessEditJobs" in audit_coordinator
assert "stagingJobs" in audit_coordinator
assert "purchaseRemarkJobs" in audit_coordinator
assert "BusinessUploadPolicy.verified" in audit_policy
assert "TestBusinessEditPolicy.confirmed" in audit_policy
assert "PurchaseReadbackPolicy.audit" in audit_policy
assert "PurchaseRemarkEditPolicy.confirmed" in audit_policy
assert "StagingSyncMaterializer.latest" in audit_policy
assert "TestSyncAuditView()" not in swift["Views.swift"]
assert "struct TestSyncAuditView" in swift["TestSyncAuditView.swift"]
assert "coordinator.refresh()" in audit_view
assert "api.pushSingle" not in audit_coordinator
assert "pushSingle" not in audit_policy
assert "saveBusinessJob" not in audit_coordinator
assert "saveBusinessEditJob" not in audit_coordinator
assert "savePurchaseRemarkJob" not in audit_coordinator
assert "saveStagingJob" not in audit_coordinator
assert (root.parent / "Tests" / "TestSyncAuditTests.swift").exists()
assert "TestBusinessSplitInput" in edit_policy
assert "hasDerivedSettlement" in edit_policy
assert "profit_distribution" in edit_policy
assert "daily_cash_settlement" in edit_policy
assert "settlement_transfer" in edit_policy
assert "profit_settlement_batch" in edit_policy
assert "values.splits" in edit_policy
assert "splitsChanged" in edit_policy
assert "sourceWechat == oldAmounts" in edit_policy
assert "rowVersion + 1" in edit_policy
assert "multiCollector" in edit_ui
assert "splitRows" in edit_ui
assert "previouslySettled" in edit_ui
assert "pendingUploads" in editor
assert "api.pushSingle(sending.proposed" in editor
assert "api.validateSession(auth)" in editor
business_drafts = swift["BusinessCollectorDraftPolicy.swift"]
business_form = swift["TestWriteLabView.swift"]
business_payload = swift["TestBusinessUploadModels.swift"]
write_models = swift["TestWriteModels.swift"]
assert "struct BusinessCollectorDraftLine" in business_drafts
assert "BusinessCollectorDraftPolicy.validateTimes" in write_models
assert "BusinessCollectorDraftPolicy.validate(" in write_models
assert "businessCollectors" in write_models
assert "draft.businessCollectors" in business_payload
assert "StagingPayloadBuilder.reference" in business_payload
assert "actual_start_time" in business_payload
assert "actual_end_time" in business_payload
assert "usePerPersonCollectors" in business_form
assert "BusinessCollectorDraftPolicy.totals" in business_form
assert "TestBusinessUploadModels.swift" in str(root / "TestBusinessUploadModels.swift")
assert (root.parent / "Tests" / "BusinessCollectorDraftTests.swift").exists()
assert "api.pushSingle" not in business_form
assert "pushSingle" not in business_drafts
workspace = swift["PurchaseWorkspaceView.swift"]
editor = swift["PurchaseWorkspaceEditorView.swift"]
workspace_models = swift["PurchaseWorkspaceModels.swift"]
workspace_store = swift["PurchaseWorkspaceStore.swift"]
views = swift["Views.swift"]
assert "PurchaseWorkspaceView()" in views
assert "PurchasesHistoryView" in views
assert "purchase_plan_item" in workspace_models
assert "purchase_collaboration" in workspace_models
assert "purchase_plan" in workspace_models
assert "purchase_order" in workspace_models
assert "Set(planning.completed.map" not in workspace_models or "completedFruits" in workspace_models
assert "PurchaseWorkspaceDraft" in workspace_models
assert "PurchaseWorkspaceDraftPolicy.authorized" in editor
assert "selectedBookID == bookID" in editor
assert "model.account?.username.lowercased()" in editor
assert "purchase_workspace_draft" in workspace_store
assert "account=? AND book_id=?" in workspace_store
assert "SET book_id=excluded" not in workspace_store
assert "AND book_id=excluded.book_id" in workspace_store
assert "SELECT payload FROM purchase_workspace_draft" in workspace_store
assert "INSERT INTO purchase_workspace_draft" in workspace_store
assert "purchase_plan_item" not in workspace_store
assert "api.pushSingle" not in workspace_store
assert "pushSingle" not in workspace
assert "/sync/push" not in workspace
assert "pushSingle" not in editor
assert "StagingPurchaseAPI" not in workspace
assert "purchase_workspace_draft" not in regular
assert (root.parent / "Tests" / "PurchaseWorkspaceTests.swift").exists()
reconcile = swift["PurchaseCloudReconcile.swift"]
last_price = swift["PurchaseLastPricePolicy.swift"]
assert "PurchaseCloudReconcilePolicy.inspect" in swift["LedgerViewModel.swift"]
assert "model.refresh(forceFull: true)" in workspace
assert "model.isUsingCachedAuthorization" in workspace
assert "PurchaseLastPricePolicy.latest" in editor
assert "price > 0" in last_price
assert "purchase_order" in last_price and "purchase_item" in last_price
assert "fruitSyncID" in last_price
assert "SHA256.hash" in reconcile
assert "matchingCloudOrder" in reconcile
assert "potentialDuplicate" in reconcile
assert "absentFromLatestCloud" in reconcile
assert "unsafeToCompare" in reconcile
assert "/sync/push" not in reconcile
assert "pushSingle" not in reconcile
assert "URLSession" not in reconcile
assert "api.push" not in last_price
assert (root.parent / "Tests" / "PurchaseCloudReconcileTests.swift").exists()
assert (root.parent / "PURCHASE_COMMIT_CONTRACT.md").exists()
import_policy = swift["PurchaseImportPolicy.swift"]
import_picker = swift["PurchaseImportPickerView.swift"]
commit_planning = swift["PurchaseCommitPlanningPolicy.swift"]
draft_line = swift["PurchaseDraftModels.swift"]
assert "PurchaseImportPolicy.inventory" in import_picker
assert "PurchaseImportPickerView(" in editor
assert "PurchaseImportPolicy.append" in editor
assert "sourcePlanItemSyncID" in draft_line
assert "sourcePlanItemSyncID" in reconcile
assert "purchase_plan_item" in import_policy
assert "inventory_snapshot" in import_policy
assert "purchase_collaboration" in import_policy
assert "remaining_quantity" in import_policy
assert "suggestedQuantity: \"1\"" in import_policy
assert 'unitPrice: "0"' in import_policy
assert "PurchaseCommitPlanningPolicy" in commit_planning
assert "expectedVersions" in commit_planning
assert "rowVersion" in commit_planning
assert "payloadHash" in commit_planning
assert "SHA256.hash" in commit_planning
assert "/sync/push" not in import_policy
assert "URLSession" not in import_policy
assert "URLSession" not in commit_planning
assert "pushSingle" not in commit_planning
atomic = swift["PurchaseAtomicModels.swift"]
atomic_store = swift["PurchaseWorkspaceStore.swift"]
main_ui = swift["PurchaseWorkspaceView.swift"]
vm = swift["LedgerViewModel.swift"]
assert '"/api/v1/purchases/commit"' in regular
assert '"/api/v1/purchases/capabilities"' in regular
assert '"/api/v1/purchases/operations/"' in regular
assert "func purchaseCommit(" in regular
assert "func purchaseOperation(" in regular
assert "PurchaseCommitCapabilities" in regular
assert "api.purchaseCapabilities" in vm
assert "capabilities.allows(book: book, proposal: proposal)" in vm
assert "api.purchaseCommit(" in vm
assert "receipt = try await commitPurchase(proposal)" in swift["LedgerViewModel.swift"]
assert "try store.reserve(proposal, account: user.username, bookID: book.id)" in swift["LedgerViewModel.swift"]
assert "workspace.transition(" in main_ui
assert "model.findPurchaseCommit(" in main_ui
assert "PurchaseAtomicReadbackPolicy.confirmed" in main_ui
assert "purchase_workspace_attempt" in atomic_store
assert "PRIMARY KEY(draft_id,account,book_id)" in atomic_store
assert "assertEditable(" in atomic_store
assert "status == \"committed\" || status == \"already_committed\"" in atomic
assert "PurchaseCommitCapabilities" in atomic
assert "PurchaseAtomicReadbackPolicy" in atomic
assert "purchaseOrder" not in atomic or "purchase_order" in atomic
assert '"POST", "/api/v1/sync/push"' not in regular
assert (root.parent / "Tests" / "PurchaseAtomicWriteTests.swift").exists()
assert (root.parent / "Tests" / "PurchaseImportAndCommitTests.swift").exists()
print("V0.4.3 PASS: guarded atomic purchase commits, persistent operation lock and verified readback; legacy raw push remains test-only.")

# V0.6.0: the unified test-book workbench must not bypass server-side gates.
shell = swift["AndroidStyleShell.swift"]
assert "book.name.hasPrefix(\"iOS_TEST_\")" in shell
assert "account != nil, !offline" in shell
assert ".productionReadOnly" in shell and ".reserved" in shell
assert "refreshAllTestWriteCapabilities" in swift["LedgerViewModel.swift"]
assert '"/api/v1/purchases/commit"' in regular
assert '"/api/v1/business/commit"' in regular
assert (root.parent / "Tests" / "UnifiedIOSAccessTests.swift").exists()

# V0.6.1: compact UI is display-only; original write safety contracts remain.
assert "TXBusinessReceiptSummaryView(lines: lines)" in swift["BusinessLocalEntryView.swift"]
assert "TXBusinessReceiptPolicy.individual(line)" in swift["BusinessLocalEntryView.swift"]
assert "TXDayBar(date: $date" in swift["PurchaseWorkspaceEditorView.swift"]
assert "PurchaseRemarkEditView(" in swift["AndroidEntryComponents.swift"]
assert "TXTestBookAccess.isCandidate" in swift["AndroidEntryComponents.swift"]
assert (root.parent / "Tests" / "AndroidEntryParityTests.swift").exists()

# V0.6.2: fast input must not introduce new mutation APIs.
assert "TXFastNumericField(text: value, label: title)" in swift["BusinessLocalEntryView.swift"]
assert "TXFastNumericField(text: value, label: name" in swift["PurchaseWorkspaceEditorView.swift"]
assert "TXFastNumericField(text: $value" in swift["AndroidEntryComponents.swift"]
assert "PurchaseDraftPolicy.subtotal(line)" in swift["PurchaseWorkspaceEditorView.swift"]
assert "BusinessFormalSubmit.send" in swift["BusinessLocalEntryView.swift"]
assert "PurchaseWorkspaceDraftPolicy.validate" in swift["PurchaseWorkspaceEditorView.swift"]
assert (root.parent / "Tests" / "FastEntryFieldTests.swift").exists()

# V0.6.3 settlement visual presentation: zero new financial write routes.
settlement_ui = swift["SettlementTableView.swift"]
assert 'TXPageDateHeader(title: "当日结算", date: $model.workDate)' in settlement_ui
assert "snapshotState" in settlement_ui
assert "day.uniqueSnapshot" in settlement_ui
assert "day.savedDaily.count > 1" in settlement_ui
assert "SettlementDateDetail(day: day)" in settlement_ui
assert "TXCloudSyncStatusBar(showRefresh: false)" in settlement_ui and "TXCoreSyncControl()" in settlement_ui
assert (root.parent / "Tests" / "SettlementCompactPresentationTests.swift").exists()


# V0.6.4: registered transfer progress is read-only; never execute settlement.
stage1 = swift["SettlementStatusPolicy.swift"]
settlement_ui = swift["SettlementTableView.swift"]
finance = swift["FinanceReadOnlyModels.swift"]
assert "TXRecordedSettlementState" in stage1
assert "TXTransferRegistration" in stage1
assert "isPotentialCutoff" in stage1
assert "settlement_kind" in finance
assert "CUTOFF_LEGACY_INVALID" in finance
assert "confirmedAt" in finance
assert "coveringCutoffs" in settlement_ui
assert "SettlementTransferDetailRow" in settlement_ui
assert "云端已登记结算" in settlement_ui
assert '"POST"' not in stage1 and '"PATCH"' not in stage1
assert (root.parent / "Tests" / "SettlementRecordedStatusTests.swift").exists()


# V0.6.5: fund history uses only cloud evidence, not a guessed current balance.
fund_history = swift["FundHistoryReadOnly.swift"]
assert "cumulativeBalanceIsAuthoritative = false" in fund_history
assert "settlement_partner.balance" in fund_history
assert "TXFundHistoryPolicy.days" in fund_history
assert "TXFundHistoryPolicy.batches" in fund_history
assert "已撤销（原登记清零）" in fund_history
assert '"POST"' not in fund_history and '"PATCH"' not in fund_history
assert '"PUT"' not in fund_history and '"DELETE"' not in fund_history
assert "batchKey" in swift["FinanceReadOnlyModels.swift"]
assert "NavigationLink(destination: TXFundHistoryView())" in swift["SettlementTableView.swift"]
assert (root.parent / "Tests" / "FundHistoryReadOnlyTests.swift").exists()


# V0.6.6: settlement actions are immutable local-only preparations.
settlement_preview = swift["SettlementTestPreparation.swift"]
assert "TXSettlementAtomicSubmitView(proposal: prepared)" in settlement_preview
assert "TXSettlementPreparationPolicy.prepare" in settlement_preview
assert "dailyRowVersion" in settlement_preview
assert "transferRowVersion" in settlement_preview
assert "TXTestBookAccess.isCandidate" in settlement_preview
assert "UIPasteboard.general.string" in settlement_preview
assert '"/api/v1/sync/push"' not in settlement_preview
assert '"/api/v1/settlements/commit"' in swift["CloudAPI.swift"]
assert '"/api/v1/settlements/capabilities"' in swift["CloudAPI.swift"]
assert '"/api/v1/settlements/operations/"' in swift["CloudAPI.swift"]
assert "TXSettlementTestWorkbenchView()" in swift["AndroidStyleShell.swift"]
assert (root.parent / "Tests" / "SettlementTestPreparationTests.swift").exists()


# Build44 adds only dedicated TEST settlement endpoint and durable idempotency.
atomic_settlement = swift["SettlementAtomicClient.swift"]
atomic_submit = swift["SettlementAtomicSubmitView.swift"]
assert "operationLookup" in atomic_settlement
assert "scope == \"iOS_TEST_\"" in atomic_settlement
assert "TXSettlementCommitReadback.assessment" in atomic_submit and "syncLocalSettlement" in swift["LedgerViewModel.swift"]
assert "try store.save(locked)" in atomic_submit
assert "findSettlementOperation" in swift["LedgerViewModel.swift"]
assert "refreshSettlementCapabilities" in swift["LedgerViewModel.swift"]
assert '"/api/v1/sync/push"' not in atomic_settlement
assert '"/api/v1/sync/push"' not in atomic_submit
assert (root.parent / "Tests" / "SettlementAtomicClientTests.swift").exists()

# Build45: restart-safe operation recovery, old-ID replay guard, cross-device states.
settlement_client = swift["SettlementAtomicClient.swift"]
settlement_workbench = swift["SettlementTestPreparation.swift"]
settlement_confirmation = swift["SettlementAtomicSubmitView.swift"]
assert "TXSettlementSubmissionPolicy.canBegin" in settlement_confirmation
assert "TXSettlementCommitReadback.assessment" in settlement_confirmation
assert "restoreOperation()" in settlement_workbench
assert "恢复原操作 / 查询同步结果" in settlement_workbench
assert "operationLocked" in settlement_workbench
assert "case verified, waitingForSync, superseded, inconsistent" in settlement_client
assert '"POST", "/api/v1/sync/push"' not in settlement_confirmation
assert (root.parent / "Tests" / "SettlementAtomicClientTests.swift").exists()

# Build46: the source audit checks original Android Long associations only.
audit = swift["FundReconciliationView.swift"]
assert "TXFundAuditPolicy.audit" in audit
assert "AndroidNumericIdentity.exact" in audit
assert "CUTOFF_LEGACY_INVALID" in audit
assert "累计资金余额：待服务端权威接口" in audit
assert "TXFundReconciliationView()" not in swift["SettlementTableView.swift"]  # diagnostic no longer in routine UI
assert '"POST"' not in audit and '"PATCH"' not in audit
assert '"/api/v1/sync/push"' not in audit
assert (root.parent / "Tests" / "FundReconciliationTests.swift").exists()

# Build47: Android-parity primary navigation, streamlined business screens.
main = swift["Views.swift"]
nav = swift["TXMainNavigation.swift"]
shortcuts = swift["AndroidStyleShell.swift"]
assert "TXMainNavigationBar(selected: $selectedTab)" in main
assert "case .settlement: SettlementTableView()" in main
assert "case home, inventory, purchase, business, settlement, more" in nav
assert "frame(maxWidth: .infinity, minHeight: 52)" in nav
assert "Array(repeating: GridItem(.flexible(), spacing: 7), count: 4)" in shortcuts
assert "TXTestWorkbenchView()" not in main
assert "TXTestWorkbenchView()" not in shortcuts.split("struct TXQuickOperations: View {")[1].split("struct TXInventoryShortcutView: View {")[0]
assert "功能预留" not in main
assert "兼容旧版测试工具" not in main
assert "仅测试账本可提交" not in swift["SettlementTableView.swift"]
assert "办理已保存转账" in swift["SettlementTableView.swift"]
assert "ForEach(TXSettlementTestAction.allCases.filter { $0.canPreviewSavedTransfer })" in swift["SettlementTestPreparation.swift"]
assert (root.parent / "Tests" / "AndroidMainNavigationTests.swift").exists()

# Build48: Android-parity per-business traffic shortcut with safe store scope.
customer_ui = swift["ReadOnlyInsightsViews.swift"]
business_ui = swift["Views.swift"]
routing = swift["BusinessCustomerRouting.swift"]
customer = swift["CustomerReadOnlyModels.swift"]
assert "TXBusinessCustomerShortcut(recordSyncID: row.id)" in business_ui
assert "TXBusinessCustomerRouting.route" in routing
assert "AndroidNumericIdentity.exact" in routing
assert "CustomerInsightsView(" in routing
assert "TXDayBar(date: $selectedDate" in customer_ui
assert "hourlyWeekdayDetails" in customer_ui
assert "hourlySameWeekday" in customer
assert '"POST"' not in routing and '"/api/v1/sync/push"' not in routing
assert (root.parent / "Tests" / "BusinessCustomerRoutingTests.swift").exists()

# Build49: day-to-day actions are visible; cloud write gates and local lock stay intact.
assert "HomePage(selectedTab: $selectedTab)" in main
assert 'case .business: BusinessPage()' in main and 'case .purchase: PurchaseWorkspaceView()' in main
assert 'case .settlement: SettlementTableView()' in main
assert "saveThenSync()" in swift["BusinessLocalEntryView.swift"]
assert "cloudWriteAvailable" in swift["BusinessLocalEntryView.swift"]
assert "BusinessFormalSubmit.send(model, draft: draft)" in swift["BusinessLocalEntryView.swift"]
assert "try store.reserve(proposal, account: user.username, bookID: book.id)" in swift["LedgerViewModel.swift"]
assert "showPlanDetails" in swift["PurchaseWorkspaceView.swift"]
assert 'Label("新增采购"' in swift["PurchaseWorkspaceView.swift"]
assert 'private var range = "单日"' in swift["SettlementTableView.swift"]
assert "showFilters" in swift["SettlementTableView.swift"]
assert '@State private var action: TXSettlementTestAction = .full' in settlement_workbench
assert "TXSettlementPreparationPolicy.prepare(" in settlement_workbench
print("V0.8.0 PASS: primary iOS entry flow and safe cloud write restrictions.")
assert "savedPurchaseToConfirmID" in swift["PurchaseWorkspaceView.swift"]
assert "workspace.drafts.first(where: { $0.id == id })" in swift["PurchaseWorkspaceView.swift"]
assert "onDismiss:" in swift["PurchaseWorkspaceView.swift"]

# Build50: cloud completeness, storage safety, unsaved-field switching and day scope.
business_v081 = swift["BusinessLocalEntryView.swift"]
assert "BusinessLocalDraftStore.loadChecked" in business_v081
assert "BusinessDraftWorkflowPolicy.readyForCloud(" in business_v081
assert "cloudReady" in business_v081
assert "showSwitchConfirmation" in business_v081
assert "loadChecked(account: String, bookID: String) throws" in business_v081
assert "TXSettlementTestWorkbenchView(initialDate: selectedDate)" in swift["SettlementTableView.swift"]
assert "init(initialDate: Date = Date())" in swift["SettlementTestPreparation.swift"]
assert (root.parent / "Tests" / "BusinessLocalDraftStorageTests.swift").exists()
print("V0.8.1 PASS: protect partial business drafts and selected settlement day")

# V0.8.2: server must explicitly authorize production via scope=formal.
assert 'scope == "formal"' in swift["BusinessAtomicCommit.swift"]
assert 'scope == "formal"' in swift["PurchaseAtomicModels.swift"]
assert "caps.allows(book: book)" in swift["LedgerViewModel.swift"]
assert "capabilities.allows(book: book, proposal: proposal)" in swift["LedgerViewModel.swift"]
assert "model.businessCloudBookAllowed" in swift["BusinessLocalEntryView.swift"]
assert "canCommitCloud" in swift["PurchaseWorkspaceView.swift"]
assert (root.parent / "Tests" / "FormalWriteScopeTests.swift").exists()
print("V0.8.2 PASS: formal business/purchase capability scopes; new settlement scope is independently checked")

# V0.8.3: server authorization cannot be bypassed by formal purchase builder.
assert 'capabilities?.eligible(book: book) == true' in swift["PurchaseCommitPlanningPolicy.swift"]
assert 'capabilities: caps' in swift["LedgerViewModel.swift"]
assert 'caps.allows(book: book, proposal: proposal)' in swift["LedgerViewModel.swift"]
assert 'before == nil || after > before!' in swift["LedgerViewModel.swift"]
assert 'model.businessCloudBookAllowed else { return }' in swift["BusinessLocalEntryView.swift"]
assert 'missingCloudFields' in swift["BusinessDraftWorkflowPolicy.swift"]
assert 'showDiscardConfirmation' in swift["PurchaseWorkspaceEditorView.swift"]
assert 'dailyTransferReadout' in swift["SettlementTableView.swift"]
assert 'TXTestBookAccess.isCandidate' in swift["SettlementTableView.swift"]
assert 'scope == "formal"' in swift["BusinessAtomicCommit.swift"]
print("V0.8.3 PASS: formal purchase, business recovery and settlement readout")

# V0.8.4: visible pull status and integrity checks never grant write access.
assert "confirmedRemoteMissing" in swift["BusinessDraftWorkflowPolicy.swift"]
assert "confirmedRemoteChanged" in swift["BusinessDraftWorkflowPolicy.swift"]
assert "BusinessCommitPolicy.readback" in swift["BusinessDraftWorkflowPolicy.swift"]
assert "confirmedPurchaseChanged" in swift["PurchaseWorkspaceView.swift"]
assert "PurchaseAtomicReadbackPolicy.confirmed" in swift["PurchaseWorkspaceView.swift"]
assert 'onOrBefore: purchaseDate' in swift["PurchaseWorkspaceEditorView.swift"]
assert 'line.unitPrice = "0"' in swift["PurchaseWorkspaceEditorView.swift"]
assert "TXCloudSyncStatusBar" in swift["Views.swift"]
assert '"近90天"' in swift["TXPurchaseHistoryPolicy.swift"]
assert "TXPurchaseHistoryPolicy.filter" in swift["Views.swift"]
assert "day.shares.prefix(2)" in swift["SettlementTableView.swift"]
assert "day.funds.prefix(2)" in swift["SettlementTableView.swift"]
assert "TXTestBookAccess.isCandidate" in swift["SettlementTableView.swift"]
assert (root.parent / "Tests" / "DailyPurchaseHistoryAndPriceTests.swift").exists()
print("V0.8.4 PASS: Android cloud drift, cost-safe prices, history dates and saved settlement values")

# V0.8.5: dashboard safe-area is adaptive, AppIcon is actually wired to CI.
assert '.navigationBarHidden(true)' in swift["Views.swift"]
assert 'Color(UIColor.systemGroupedBackground).ignoresSafeArea()' in swift["Views.swift"]
# Build 105: keep the dashboard toolbar adaptive rather than fixed-height.
dashboard_ui = swift["Views.swift"].split("private struct DashboardView: View", 1)[1].split("private struct HomePage: View", 1)[0]
assert 'TXMainNavigationBar(selected: $selectedTab)' in dashboard_ui
assert 'minHeight: 112' in swift["Views.swift"]
assert 'static let header = Color(UIColor.secondarySystemGroupedBackground)' in swift["AndroidStyleShell.swift"]
assert 'TXBusinessReceiptSummaryView(lines: lines)' in swift["BusinessLocalEntryView.swift"]
assert 'Section(header: Text("营业日期、位置与时间"))' in swift["BusinessLocalEntryView.swift"]
assert 'Text("完成已有计划")' in swift["PurchaseWorkspaceEditorView.swift"]
assert 'initialLines?.contains { $0.sourcePlanItemSyncID != nil }' in swift["PurchaseWorkspaceEditorView.swift"]
assert 'Picker("类型", selection: $purchaseType)' not in swift["PurchaseWorkspaceEditorView.swift"]
assert (root.parent / "scripts" / "generate_app_icon.swift").exists()
assert (root.parent / "Assets.xcassets" / "AppIcon.appiconset" / "Contents.json").exists()
import json
icon_manifest = json.loads((root.parent / "Assets.xcassets" / "AppIcon.appiconset" / "Contents.json").read_text())
assert any(x.get("size") == "1024x1024" for x in icon_manifest["images"])
project = (root.parent / "project.yml").read_text()
assert "ASSETCATALOG_COMPILER_APPICON_NAME: AppIcon" in project
print("V0.8.5 PASS: adaptive dashboard and complete CI-generated AppIcon asset registration")

# V0.8.6: Android-style seven *actual* history days, not calendar days.
recent = swift["TXRecentLedgerHistory.swift"]
assert "previousDays(" in recent
assert "before: selectedDate" in recent
assert 'Text("营业历史")' in recent
assert 'Text("采购历史")' in recent
assert 'Text("最近7个营业日")' in recent
assert '"当天 + 前7个采购日"' in recent
assert '"最近7个采购日"' in recent
assert 'hasSelectedDayOrders' in recent
assert "TXRecentBusinessDaysView(selectedDate: selectedKey, onSelectRecord: openExistingRecord, onRequestDelete: requestDeleteRecord)" in swift["Views.swift"]
assert 'if period == "单日"' in swift["Views.swift"]
assert "TXRecentPurchaseDaysView(selectedDate: day)" in swift["PurchaseWorkspaceView.swift"]
assert "TXDirectPurchaseHistoryEditor" in recent and "BusinessCloudDetailView" in recent
assert "PurchaseCloudDetailView" not in recent
assert (root.parent / "Tests" / "TXRecentLedgerHistoryTests.swift").exists()
print("V0.8.6 PASS: 7 actual previous business/purchase days, detail links, same-day exclusion")


# V0.9.9: never trust a formal response for a test book or a test response
# for a formal book; formal cash operations require device identity.
assert 'TXFormalLedgerAccess.scopeMatches(scope, book: book)' in swift['TXLedgerV33.swift']
assert 'capabilities.allows(book: book)' in swift['LedgerViewModel.swift']
assert 'try await TXFormalLedgerAccess.confirmFinance()' in swift['LedgerViewModel.swift']
assert 'try await TXFormalLedgerAccess.confirmFinance()' in swift['SettlementAtomicSubmitView.swift']
assert '.deviceOwnerAuthentication' in swift['TXFormalLedgerAccess.swift']
assert 'NSFaceIDUsageDescription' in (root.parent / 'Config' / 'AppInfo.plist').read_text()
assert (root.parent / 'Tests' / 'TXFormalLedgerAccessTests.swift').exists()
print("V0.9.9 PASS: formal book capability checks and device authentication path")


# V1.0.0 RC1: normal pages preserve drafts and distinguish failed sync.
assert 'TXAppPresentation.versionLabel' in swift['Views.swift']
assert 'case .inventory: TXInventory094Page()' in swift['Views.swift']
assert '"同步异常"' in swift['AndroidStyleShell.swift']
assert 'showConfirmedDrafts || attempt.phase != .confirmed || confirmedPurchaseChanged(attempt)' in swift['PurchaseWorkspaceView.swift']
assert 'DisclosureGroup(isExpanded: $showAudit)' in swift['TXFundOverviewPanel.swift']
assert '服务端库存写入未授权' in swift['TXInventory094Page.swift']
# Read centralized version metadata; old UI guards must not pin each new build.
import re
marketing_versions = re.findall(r'^\s*MARKETING_VERSION:\s*"(\d+\.\d+\.\d+)"\s*$', project, re.M)
build_versions = re.findall(r'^\s*CURRENT_PROJECT_VERSION:\s*"(\d+)"\s*$', project, re.M)
assert len(marketing_versions) == 1, marketing_versions
assert len(build_versions) == 1, build_versions
assert tuple(map(int, marketing_versions[0].split("."))) >= (1, 0, 5)
assert int(build_versions[0]) >= 105
print("V1.0.0 RC1 PASS: routine UI, retained history, honest sync states")

# RC2: directory is read-only except existing book selection.
assert 'TXBookDirectoryView()' in swift['Views.swift']
assert 'TXBasicDirectoryView(kind: .fruit)' in swift['Views.swift']
assert 'model.selectBook(book.id)' in swift['TXBasicDirectoryView.swift']
assert 'snapshot.records.values' in swift['TXBasicDirectoryView.swift']
assert '"/api/v1/sync/push"' not in swift['TXBasicDirectoryView.swift']
assert (root.parent / 'Tests' / 'TXBasicDirectoryTests.swift').exists()
print("V1.0.0 RC2 PASS: scoped read-only directory and existing book selection")

# RC3: existing master-data edits only, never generic push.
assert 'basic/commit' in swift['CloudAPI.swift']
assert 'v36SubmitBasic' in swift['LedgerViewModel.swift']
assert 'edit.expected_row_version' in swift['TXLedgerV33.swift']
assert 'kind != .partner && !savingBasic && model.canQueueMasterCreation("basic_create")' in swift['TXBasicDirectoryView.swift']
assert 'cachedV33Allows(feature)' in swift['LedgerViewModel.swift'].split('func canQueueMasterCreation(')[1].split('private func enqueueMasterCreation(')[0]
assert '"/api/v1/sync/push"' not in swift['TXBasicRecordEditor.swift']
assert (root.parent / 'Tests' / 'TXBasicEditTests.swift').exists()
print("V1.0.0 RC3 PASS: existing master-data editing only")

assert 'private var directoryList: some View' in swift['TXBasicDirectoryView.swift']
assert 'func bookMembers(token:' in swift['CloudAPI.swift']
assert '"/members"' in swift['CloudAPI.swift']
assert 'readBookMembers(expectedScope:' in swift['LedgerViewModel.swift']
assert '"/api/v1/sync/push"' not in swift['TXBookMemberDirectoryView.swift']
assert (root.parent / 'Tests' / 'TXMemberReadTests.swift').exists()
print("V1.0.0 RC4 PASS: split directory view and read-only book membership")

assert 'basic/create-test' in swift['CloudAPI.swift']
assert 'scope == "iOS_TEST_" && book?.name.hasPrefix("iOS_TEST_") == true' in swift['TXLedgerV33.swift']
assert 'snapshot.versions[key] == nil' in swift['LedgerViewModel.swift']
assert 'Button(action: createRecord)' in swift["TXBasicDirectoryView.swift"]
assert 'guard canCreateMaster || canCreatePartner else' in swift["TXBasicDirectoryView.swift"]
assert (root.parent / 'Tests' / 'TXBasicCreateTests.swift').exists()
print("V1.0.0 RC5 PASS: dedicated test-only master creation")

assert 'basic/partner-test' in swift['CloudAPI.swift']
assert 'basic_partner == true && scope == "iOS_TEST_"' in swift['TXLedgerV33.swift']
assert 'partnerReadbackOnly' in swift['LedgerViewModel.swift']
assert 'TXProfitRuleDirectoryView()' in swift['TXBasicDirectoryView.swift']
assert '"/api/v1/sync/push"' not in swift['TXProfitRuleDirectoryView.swift']
assert (root.parent / 'Tests' / 'TXProfitRuleDirectoryTests.swift').exists()
print("V1.0.0 RC7 PASS: test-only partner rename and read-only rule directory")

assert '@Published var workDate = Date()' in swift["LedgerViewModel.swift"]
assert 'TXWorkDayPolicy.swipeDays' in swift["AndroidStyleShell.swift"]
assert 'TXCoreOperatingHeader(title: "营业", date: $model.workDate' in swift["Views.swift"]
assert 'TXCoreOperatingHeader(title: "采购", date: $model.workDate' in swift["PurchaseWorkspaceView.swift"]
assert 'TXDayBar(date: $model.workDate, label: "库存日期", allowFuture: false)' in swift["TXInventory094Page.swift"]
assert 'Text("库存").font(.headline.bold())' in swift["TXInventory094Page.swift"]
assert 'static func legacyLoss(' in swift["TXInventory094Policy.swift"]
assert 'TXFundDataAdapter.settlementCenterMarker' in swift["TXProfitRuleDirectoryView.swift"]
assert 'TXDayBar(date: $model.workDate, label: "经营日期"' in swift["Views.swift"]
assert tuple(map(int, marketing_versions[0].split("."))) >= (1, 0, 1)
print("V1.0.1 UI parity shared operating date guard PASS")

assert "Button(action: openInlineEditor)" in swift["PurchaseWorkspaceView.swift"]
assert "onClose: closeInlineEditor" in swift["PurchaseWorkspaceView.swift"]
assert "guard !inlineLedgerEditing else { return }" in swift["LedgerViewModel.swift"]
assert ".disabled(model.inlineLedgerEditing)" in swift["Views.swift"]
assert "showDiscardConfirmation" in swift["PurchaseWorkspaceEditorView.swift"]
assert "private var quantityRow: some View" in swift["TXInventory094Page.swift"]
print("V1.0.1 inline purchase and inventory type-check split guard PASS")

assert "openBusinessEditor(storeID: filteredDayAlreadyRecorded ? nil : confirmedStoreID)" in swift["Views.swift"]
assert "model.snapshot.testStores.contains(where: { $0.id == id }) ? id : nil" in swift["Views.swift"]
assert "onClose: closeBusinessEditor" in swift["Views.swift"]
assert ".sheet(isPresented: $showLocalEntry)" not in swift["Views.swift"]
assert "expectedBookID == bookID" in swift["BusinessLocalEntryView.swift"]
assert "guard scopeMatches, !submitting" in swift["BusinessLocalEntryView.swift"]
assert "inlinePurchaseEditing || inlineBusinessEditing" in swift["LedgerViewModel.swift"]
assert "showCloseConfirmation" in swift["BusinessLocalEntryView.swift"]
print("V1.0.1 inline business entry and account/book isolation guard PASS")

assert "unitPriceForExactLineTotal" in swift["PurchaseDraftModels.swift"]
assert "guard try subtotal(candidate) == desired" in swift["PurchaseDraftModels.swift"]
assert "unitPriceForExactLineTotal(raw, line: line)" in swift["PurchaseWorkspaceEditorView.swift"]
assert "TXPurchaseLineTotalEditor" not in swift["PurchaseWorkspaceEditorView.swift"]
assert "receiptList" in swift["ReadOnlyInsightsViews.swift"]
assert "hourlyAmounts" in swift["ReadOnlyInsightsViews.swift"]
print("V1.0.1 exact line-total reverse and compact customer analysis guard PASS")

assert "resultKey == previewKey" in swift["TXDailySettlement092.swift"]
assert "model.errorMessage == nil" in swift["TXDailySettlement092.swift"]
assert swift["SettlementTableView.swift"].index('Text("实际利润分配 · 原始记录")') < swift["SettlementTableView.swift"].index('Text("合伙人资金轧差 · 原始记录")')
assert 'menuSection("账本与数据")' in swift["Views.swift"]
print("V1.0.1 settlement presentation and grouped settings guard PASS")

assert "keyboardWillShowNotification" in swift["Views.swift"]
assert "keyboardWillHideNotification" in swift["Views.swift"]
assert "if !keyboardVisible" in swift["Views.swift"]
assert swift["TXInventory094Page.swift"].count("TXAdaptiveHorizontal {") == 2
adaptive_ui = swift["AndroidStyleShell.swift"].split("struct TXAdaptiveHorizontal<", 1)[1].split("struct TXCompactMetric", 1)[0]
assert "if #available(iOS 16.0, *)" in adaptive_ui
assert "ViewThatFits(in: .horizontal)" in adaptive_ui
assert "else {\n            stacked" in adaptive_ui
assert 'IPHONEOS_DEPLOYMENT_TARGET: "15.0"' in project
assert "if persisted { date = BusinessDates.parse(item.date) ?? date }" in swift["PurchaseWorkspaceView.swift"]
print("V1.0.1 compact layout and keyboard guard PASS")

reference_ui = swift["BusinessOvernightReference.swift"]
assert '$0.kind == "OVERNIGHT"' in reference_ui
assert "TXBusinessOvernightReferenceView(date: dateKey, partner: line.partnerSyncID)" in swift["BusinessLocalEntryView.swift"]
assert "未自动扣减或计入营业额" in reference_ui
assert "commitBusiness(" not in reference_ui and "sync/push" not in reference_ui
assert (root.parent / "Tests" / "BusinessOvernightReferenceTests.swift").exists()
print("V1.0.2 read-only collector/date overnight reference guard PASS")

assert '("overnight_rollover", "include_overnight")' in swift["CloudAPI.swift"]
assert "(supportsOvernight && !customerOvernightCovered)" in swift["LedgerViewModel.swift"]
assert "customer_overnight_coverage" in swift["LocalLedgerCache.swift"]
assert "model.customerOvernightCovered" in swift["BusinessOvernightReference.swift"]
print("V1.0.2 overnight source opt-in and transactional cache coverage guard PASS")

v2prep = swift["BusinessV2Preparation.swift"]
assert "TXBusinessV2Preparation" in v2prep and "body[\"protocol_version\"] = 2" in v2prep
assert "commitBusiness(" not in v2prep and "URLSession" not in v2prep and "/v2/commit" not in v2prep
assert (root.parent / "Tests" / "BusinessV2PreparationTests.swift").exists()
print("V1.0.2 v2 preparation only, v1 transport retained PASS")

v2editor = swift["BusinessV2DraftEditor.swift"]
assert 'book.name.hasPrefix("iOS_TEST_") ? "test" : "formal"' in swift["BusinessV2Transaction.swift"]
assert "ios.test.business.v2.draft." in v2editor
assert "TXBusinessV2Preparation.adjusted" in v2editor
assert "TXBusinessV2Preparation.canonical" in v2editor
assert "previousRevision: pair.0.revision" in v2editor
assert "未发送" in v2editor and "commitBusiness(" not in v2editor and "/v2/commit" not in v2editor
assert 'Menu {' in swift["Views.swift"] and "TXBusinessV2DraftEditor(scope: scope, onClose: closeV2," in swift["Views.swift"]
assert (root.parent / "Tests" / "BusinessV2DraftTests.swift").exists()
print("V1.0.2 isolated V2 input draft and preview guard PASS")

assert "matchesSources(previous: previousRevision, following: followingRevision)" in v2editor
assert "确认采用当前来源版本" not in v2editor
assert "bindCurrentSources" in v2editor
assert '$0.kind == "NATURAL"' in v2editor
print("V1.0.2 explicit overnight source revision acknowledgement guard PASS")

v2tx = swift["BusinessV2Transaction.swift"]
assert "INSERT INTO reserved(scope,payload)" in v2tx and "DELETE FROM reserved" not in v2tx
assert "TXBusinessV2Readback.verified" in swift["LedgerViewModel.swift"]
assert swift["LedgerViewModel.swift"].index("try outbox.reserve(immutable)") < swift["LedgerViewModel.swift"].index("api.businessV2Commit(token:")
assert "capabilities.allows(book: book)" in regular
assert "查询原操作并核对" in v2editor
print("V1.0.2 V2 test capability, immutable reserve and two-stream readback guard PASS")

assert "requireV1Free" in swift["BusinessFormalSubmit.swift"] and "requireV1Free" in swift["BusinessLocalEntryView.swift"]
assert "try TXBusinessV2DraftStore.load(scope) == nil" in v2tx
assert "TXBusinessV2Outbox.requireV1Free(book: book" in swift["LedgerViewModel.swift"]
print("V1.0.2 V2 reservation protects legacy test-book entry PASS")

assert "caps.allows(book: book)" in swift["LedgerViewModel.swift"]
assert "else if v2Ready" in swift["Views.swift"]
assert "营业记录恢复" in swift["Views.swift"] and "showBusinessRecovery" in swift["Views.swift"]
assert "确认保存营业到正式账本" in v2editor
print("Build 80 scope-matched capabilities, inline entry and both-scope draft isolation PASS")

assert "TXBusinessV2DraftPolicy.preview(draft, date: scope.date, events: events)" in v2editor
assert "BusinessDraftWorkflowPolicy.preview(lines: adjusted.lines" in v2editor
assert "!local.contains(store.id)" in swift["Views.swift"]
print("Build 80 live amount preview and draft recovery routing PASS")

assert "TXBillPreviewEntry(scope: scope, draft: draft, onStage: stageBillPlan)" in v2editor
bill = swift["BusinessBillCSV.swift"] + swift["BusinessBillPreviewView.swift"]
assert "TXBillCSV.parse" in bill and "账单收款人" in bill
assert "commitBusiness" not in bill and "URLSession" not in bill and "customer-analytics/push" not in bill
assert (root.parent / "Tests" / "BusinessBillCSVTests.swift").exists()
print("Build 81 local-only bill CSV parsing and preview guard PASS")

assert "TXBillArchive.read" in swift["BusinessBillCSV.swift"]
assert "compression_decode_buffer" in swift["BusinessBillArchive.swift"] and "crc(output)" in swift["BusinessBillArchive.swift"]
assert "TXBillCloudAudit" in swift["BusinessBillPreviewView.swift"]
assert "SOURCE_LINK" in swift["BusinessBillReconciliation.swift"] and "COLLECTOR" in swift["BusinessBillReconciliation.swift"]
print("Build 81 bounded archive and multi-file attribution preview guard PASS")

plan = swift["BusinessBillLocalPlan.swift"]
assert "ios.business.bill.plan.v1." in plan
assert "TXBillPlanStore.requireNoPlan(scope)" in swift["LedgerViewModel.swift"]
assert "TXBusinessV2DraftStore.save(draft, scope: scope)" in v2editor
assert "TXBillPlanStore.save(plan, scope: scope)" in v2editor
assert "TXBusinessV2Preparation.adjusted" in plan and "proposed.collectors[index].cash" not in plan
assert "customer-analytics/push" not in plan and "URLSession" not in plan
print("Build 81 separate bill plan, cash preservation and ordinary upload guard PASS")

assert (root.parent / "Tests" / "BusinessBillLocalPlanTests.swift").exists()
assert "try TXBillPlanStore.requireNoPlan(scope)" in swift["LedgerViewModel.swift"]

wire = swift["BusinessBillV3Wire.swift"]
assert "object[\"protocol_version\"] = 3" in wire and "object[\"bill\"]" in wire
assert "book.name.hasPrefix(\"iOS_TEST_\")" in wire
assert "TXBusinessV2Readback.verified" in wire and "request.bill.eventKeys" in wire
assert "URLSession" not in wire and "/v3/commit" not in wire
assert "wireBill: wire" in plan
print("Build 81 V3 exact request, full single-day evidence and two-stream receipt guard PASS")

v3out = swift["BusinessBillV3Outbox.swift"]
assert "INSERT INTO reserved(scope,payload)" in v3out and "DELETE FROM reserved" not in v3out
assert regular.count('request("POST", "/api/v1/business/v3/commit"') == 1
assert "capabilities.allows(book: book)" in regular
v3vm = swift["LedgerViewModel.swift"].split("func submitBillV3(")[1].split("func submitBusinessV2(")[0]
assert v3vm.index("try outbox.reserve(immutable)") < v3vm.index("api.billV3Commit(token:")
assert "api.billV3Operation" in v3vm and "receipt.verified" in v3vm
assert "TXBillV3Outbox().load(scope) == nil" in v2tx
assert "billV3Scope" in v3vm and "联合保存营业与客户交易" in v2editor
print("Build 81 V3 test-only single POST, durable reservation and query-only recovery PASS")

historybill = swift["BusinessBillHistoryPreview.swift"]
assert "TXHistoryBillPreview" in swift["BusinessCloudDetailView.swift"]
assert "TXBusinessV2Preparation.adjusted" in historybill and "hasDerivedSettlement" in historybill
assert "URLSession" not in historybill
print("Build 82 history bill preview only; no V4 cloud write PASS")

historywire = swift["BusinessBillHistoryV4Wire.swift"]
assert "expected_row_version" in historywire and "expected_natural_revision" in historywire
assert "expectedSplits" in historywire and "originalMorning" in historywire
assert "TXHistoryBillV4Prepared.prepare" in historybill
assert "URLSession" not in historywire
print("Build 82 V4 exact request and strict historical readback, no POST PASS")

v4out = swift["BusinessBillHistoryV4Outbox.swift"]
assert "INSERT INTO reserved(scope,payload)" in v4out and "DELETE FROM reserved" not in v4out
assert regular.count('request("POST", "/api/v1/business/v4/commit"') == 1
v4vm = swift["LedgerViewModel.swift"].split("func submitHistoryBillV4(")[1].split("private func billV3Scope(")[0]
assert v4vm.index("try outbox.reserve(immutable)") < v4vm.index("api.historyBillV4Commit(")
assert "receipt.verified" in v4vm and "api.historyBillV4Operation" in v4vm
assert "checkLegacyHistoryJobs" in v4vm and "TXHistoryBillV4Outbox" in swift["TestBusinessEditCoordinator.swift"]
print("Build 82 V4 test-only immutable historical reservation and query-only recovery PASS")

# Build 83: formal V4 is capability-gated; legacy manual correction stays test-only.
assert 'scope == (test ? "test" : "formal")' in historywire
assert 'test || capabilities?.allows(book:book) == true' in historywire
assert 'admissionScope:test ? nil : "formal"' in historywire
assert 'book?.name.hasPrefix("iOS_TEST_") == true' in swift["BusinessCloudDetailView.swift"]
assert 'BusinessCorrectionEntryPolicy.historyBillEligible' in v4vm
assert 'caps.allows(book:book)' in v4vm and 'capabilities:caps' in v4vm
assert 'cachedHistoryBillAuthorization' in historybill
print("Build 83 formal history scope, preserved legacy gate and fresh capability PASS")

# Build 84: compact purchase presentation; retain existing safe save/confirm and source policy.
purchase_ui = swift["PurchaseWorkspaceView.swift"]
purchase_editor_ui = swift["PurchaseWorkspaceEditorView.swift"]
assert 'openInlineImport(0)' in purchase_ui and 'openInlineImport(1)' in purchase_ui
assert 'if !planning.pending.isEmpty { pendingSection }' in purchase_ui
assert 'if !planning.completed.isEmpty {' in purchase_ui
assert purchase_ui.index('if !planning.pending.isEmpty { pendingSection }') < purchase_ui.index('DisclosureGroup(isExpanded: $showPlanDetails)')
assert 'initialImportSource: initialImportSource' in purchase_ui
assert 'sizeCategory.isAccessibilityCategory' in purchase_editor_ui
assert 'unitPriceForExactLineTotal' in purchase_editor_ui
assert 'initialSource: importSource' in purchase_editor_ui
assert 'PurchaseImportPolicy.append' in purchase_editor_ui
assert 'try store.reserve(proposal, account: user.username, bookID: book.id)' in swift['LedgerViewModel.swift'] and 'PurchaseAtomicReadbackPolicy.confirmed' in purchase_ui
print("Build 84 compact purchase presentation and preserved purchase safety paths PASS")

# Build 85: business presentation only; no new write endpoints or rules.
business_ui85 = swift["Views.swift"].split("private struct BusinessPage: View")[1].split("struct PurchasesHistoryView")[0]
assert "allKnownStoresRecorded" in business_ui85 and "v2NewStores.isEmpty" in business_ui85
assert "businessSummary" in business_ui85 and "showBusinessInventory" in business_ui85
assert "historyContent.disabled(showLocalEntry" not in business_ui85
assert "showSubtotal: draft.collectors.count > 1" in v2editor
assert 'deduction(previous[0], flag: $line.wechat.deduct, channel: "微信")' in v2editor
assert 'flag.wrappedValue.toggle()' in v2editor
assert "line.bindCurrentSources(previous: pair.0.revision, following: pair.1.revision)" in v2editor
assert "guard boundFollowingRevision == following else { return false }" in v2editor
assert "TXBusinessV2Preparation.adjusted" in v2editor
assert "model.submitBusinessV2(request, draft: draft)" in v2editor
assert "model.submitBillV3(request, plan: plan)" in v2editor
assert "var compact: Bool = false" in swift["AndroidEntryComponents.swift"]
print("Build 85 compact business layout, retained multi-store entry and existing deduction/submit paths PASS")

# Build 86: presentation only. Preview is not persisted and is revision-bound.
settlement86 = swift["TXDailySettlement092.swift"]
assert 'result = TXDailySettlement092Policy.evaluate(model.snapshot, date: date)' in settlement86
assert 'resultKey == previewKey' in settlement86
assert 'if result.blocker == nil' in settlement86 and 'TXLedgerV33DailyActions(date: date)' in settlement86
assert '利润分配（已保存份额）' in settlement86 and '最少转账方案' in settlement86
assert 'transferLine(t)' in settlement86
assert 'day.uniqueSnapshot' in settlement_ui and 'initiallyExpanded: false' in settlement_ui
assert 'TXSettlementPreparationPolicy.canEditSavedTransfer' in settlement_ui
assert 'TXSettlementTestWorkbenchView(initialDate: selectedDate)' in settlement_ui
assert 'private var period = "近7天"' in swift["TXFundOverviewPanel.swift"]
print("Build 86 compact settlement presentation and existing preview/operation boundaries PASS")

# Build 87: common core UI presentation, unchanged validation and APIs.
for page in ("PurchaseWorkspaceView.swift", "Views.swift", "SettlementTableView.swift"):
    assert ".txCorePagePadding()" in swift[page]
    assert ".txCoreKeyboardDismiss()" in swift[page]
assert "if #available(iOS 16.0, *)" in swift["AndroidStyleShell.swift"]
assert "sizeCategory.isAccessibilityCategory" in swift["AndroidStyleShell.swift"]
assert "TXFastEntryPolicy.placeholder(distinguishEmpty: distinguishEmpty)" in swift["FastEntryFields.swift"]
assert "distinguishEmpty: compact" in swift["AndroidEntryComponents.swift"]
assert "field.text = text" in swift["FastEntryFields.swift"]
assert "TXWorkDayPolicy.shifted" in swift["AndroidStyleShell.swift"]
assert "businessHistoryRow(row)" in swift["Views.swift"]
print("Build 87 core UI layout, keyboard fallback and explicit empty-value presentation PASS")

# Build 88: defaults and first-source binding do not bypass existing conflicts.
assert "model.localEntryStoreHours(scope.storeID)" in v2editor
assert "TXBusinessEntryDefaults.hours" in swift["LedgerViewModel.swift"]
assert "boundPreviousRevision == nil, boundFollowingRevision == nil" in v2editor
assert "TXBusinessV2InputConflict.staleMorning" in v2editor
assert "TXBusinessV2InputConflict.existingNatural" in v2editor
assert 'Button("保存本机草稿", action: save)' not in v2editor
assert "model.submitBusinessV2(request, draft: draft)" in v2editor
print("Build 88 business defaults and first source binding guards PASS")

# Build 88 global display guard; keep imported bank/merchant CSV currency parsing intact.
for filename, source in swift.items():
    if filename == "BusinessBillCSV.swift":
        continue
    assert '.currency(code: "CNY")' not in source, filename
    assert "¥" not in source and "￥" not in source, filename
print("Build 88 numeric-only monetary display guard PASS")

# Build 89: new management requests never use generic push; formal scopes cannot opt in.
assert 'basic/delete-test' in swift['CloudAPI.swift'] and 'basic/profit-rules-test' in swift['CloudAPI.swift']
assert 'basic_delete == true && scope == "iOS_TEST_"' in swift['TXLedgerV33.swift']
assert 'profit_rules == true && scope == "iOS_TEST_"' in swift['TXLedgerV33.swift']
assert 'TXManagementRule.valid' in swift['TXProfitRuleDirectoryView.swift']
assert 'v42SubmitManagement' in swift['LedgerViewModel.swift']

# Build 90 lifecycle requests are independent of existing daily settlement.
assert 'basic/partner-create-test' in swift['CloudAPI.swift']
assert 'basic/profit-rule-set-test' in swift['CloudAPI.swift']
assert 'TXManagementRuleChange.valid' in swift['TXProfitRuleDirectoryView.swift']
assert 'v42SubmitLifecycle' in swift['LedgerViewModel.swift']

# Build 91 independent purchase history candidate.
assert 'purchase/history-test' in swift['CloudAPI.swift']
assert 'v43SubmitPurchaseHistory' in swift['LedgerViewModel.swift']
assert 'purchase_history == true' in swift['TXLedgerV33.swift']
assert 'TXPurchaseHistoryEditor' in swift['PurchaseCloudDetailView.swift']

# Build 92 independent business history candidate.
assert 'business/history-test' in swift['CloudAPI.swift']
assert 'v44SubmitBusinessHistory' in swift['LedgerViewModel.swift']
assert 'business_history == true' in swift['TXLedgerV33.swift']
assert 'TXBusinessHistoryEditor' in swift['BusinessCloudDetailView.swift']

# Build 93: explicit recovery, not normal create, isolated server-authorized tombstones.
assert 'business/restore-test' in swift['CloudAPI.swift']
assert 'business/restore-candidates-test' in swift['CloudAPI.swift']
assert 'v45SubmitRestore' in swift['LedgerViewModel.swift']
assert 'snapshot.versions[key] == target.expected_row_version' in swift['LedgerViewModel.swift']
assert 'TXBusinessRestorePanel(date: selectedKey)' in swift['Views.swift']

# Build 95 planned order rollback, exact preview and independent gate.
assert 'purchase/plan-delete-test' in swift['CloudAPI.swift']
assert 'purchase/plan-delete-preview-test' in swift['CloudAPI.swift']
assert 'purchase_plan_delete == true' in swift['TXLedgerV33.swift']
assert 'target.matches(snapshot)' in swift['LedgerViewModel.swift']
assert 'TXPurchasePlanDeletePanel(order: order, bookID: bookID,' in swift['PurchaseCloudDetailView.swift']

# Build 96 dual-stream linked deletion, not generic push.
assert 'business/linked-delete-test' in swift['CloudAPI.swift']
assert 'business/linked-delete-preview-test' in swift['CloudAPI.swift']
assert 'business_linked_delete == true' in swift['TXLedgerV33.swift']
assert 'receipt.linkedCustomerReadback' in swift['LedgerViewModel.swift']
assert '禁止自动重发' in swift['LedgerViewModel.swift']
assert 'TXBusinessLinkedDeletePanel(' in swift['BusinessCloudDetailView.swift']

# Build 97: prevent repeated deletion of absent sale; recovery remains available.
assert 'private var recordExists: Bool' in swift['TXBusinessLinkedDeletePanel.swift']
assert 'recordExists && eligible && allowedScope == scope' in swift['TXBusinessLinkedDeletePanel.swift']
assert 'if recordExists, let target' in swift['TXBusinessLinkedDeletePanel.swift']

# Build 98 dedicated linked reentry, never normal create.
assert 'business/linked-reentry-test' in swift['CloudAPI.swift']
assert 'business_linked_reentry == true' in swift['TXLedgerV33.swift']
assert 'v50SubmitReentry' in swift['LedgerViewModel.swift']
assert 'TXBusinessLinkedReentryPanel(date: selectedKey)' in swift['Views.swift']

# Build 99: planned order corrections preserve source identities and verify collaboration readback.
assert 'purchase/plan-edit-test' in swift['CloudAPI.swift']
assert 'purchase_plan_edit == true' in swift['TXLedgerV33.swift']
assert 'v51SubmitPlanEdit' in swift['LedgerViewModel.swift']
assert 'TXPurchasePlanEditPanel(order: order, bookID: bookID,' in swift['PurchaseCloudDetailView.swift']

# Build 100 independent purchase item lifecycle.
assert 'purchase/items-test' in swift['CloudAPI.swift']
assert 'purchase_items == true' in swift['TXLedgerV33.swift']
assert 'v52SubmitPurchaseItems' in swift['LedgerViewModel.swift']
assert 'TXPurchaseItemsPanel(order: order, bookID: bookID,' in swift['PurchaseCloudDetailView.swift']

# Build 101 separate stock-preserving purchase gate.
assert 'purchase/inventory-items-test' in swift['CloudAPI.swift']
assert 'purchase_inventory_items == true' in swift['TXLedgerV33.swift']
assert 'preservingStock ? "purchase_inventory_items" : "purchase_items"' in swift['LedgerViewModel.swift']
assert '编辑采购商品（保留盘点）' in swift['TXPurchaseItemsPanel.swift']

# Build 102 guarded metadata amendment, no customer event writes.
assert 'business/metadata-test' in swift['CloudAPI.swift']
assert 'business_metadata == true' in swift['TXLedgerV33.swift']
assert 'v54SubmitMetadata' in swift['LedgerViewModel.swift']
assert 'TXBusinessMetadataPanel(' in swift['BusinessCloudDetailView.swift']

# Build 105 presentation-only customer split and record actions.
assert 'TXHomeWeekLine' in swift['Views.swift']
assert 'receiptList(selectedRows)' in swift['ReadOnlyInsightsViews.swift']
assert 'TXCustomerScrollOffset' in swift['ReadOnlyInsightsViews.swift']
assert 'showRecordActions' in swift['BusinessCloudDetailView.swift']
assert 'showRecordActions' in swift['PurchaseCloudDetailView.swift']

# Build 106: new formal rule capability is independent of V42 test flags.
assert 'formal_profit_rules_v56 == true' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/basic/profit-rules-formal-v56"' in regular
assert 'formalRuleReadbackOnly' in swift["LedgerViewModel.swift"]
assert 'formalRules: p.feature == "profit_rules" && cap.scope == "formal"' in swift["LedgerViewModel.swift"]
print("Build 106 formal rule capability and exact endpoint guard PASS")

# Build 107: business-only UI changes, preserve source acknowledgements and original submit paths.
assert 'struct TXBusinessClockInput: View' in swift["AndroidEntryComponents.swift"]
assert 'DatePicker(label, selection: $picked, displayedComponents: .hourAndMinute)' in swift["AndroidEntryComponents.swift"]
assert 'TXBusinessClockInput(label: "实际开摊时间", value: $startTime' in swift["BusinessLocalEntryView.swift"]
assert 'TXBusinessClockInput(label: "实际开摊时间", value: $draft.start' in v2editor
assert 'if stores.count == 1, let store = stores.first' in business_ui85
assert 'Button { changeFollowing(!line.replaceFollowing) }' in v2editor
assert 'guard sourceMatches else { return }' in v2editor
print("Build 107 business input presentation and preserved source guard PASS")

# Build 108: Android-style current-day cards, original-place guarded correction.
assert 'TXInlineBusinessHistory(recordID: recordID' in business_ui85
assert 'model.inlineBusinessEditing = true' in business_ui85
assert 'BusinessCorrectionEntryPolicy.allowed' in swift["BusinessCloudDetailView.swift"]
assert 'await model.v33Capability("business_history")' in swift["BusinessCloudDetailView.swift"]
assert 'model.v44SubmitBusinessHistory(value, date: date, expectedScope: original)' in swift["BusinessCloudDetailView.swift"]
assert '"/api/v1/ledger-v33/business/history-test"' in regular
assert 'record.rowVersion == target.expected_row_version' in swift["BusinessCloudDetailView.swift"]
assert 'onSelectRecord(record)' in recent
assert 'HStack(alignment: .bottom, spacing: 4)' in v2editor
print("Build 108 original-place business correction remains capability and revision gated")

# Build 109: aligned morning amounts and explicit manual count read-only contract.
assert 'morningCell(next[0], channel: "微信")' in v2editor
assert 'morningCell(next[1], channel: "支付宝")' in v2editor
assert 'morningCell(next[2], channel: "现金")' in v2editor
assert 'if !line.replaceFollowing { changeFollowing(true) }' in v2editor
assert 'record?.payload["new_customer"]' in swift["BusinessCloudDetailView.swift"]
assert 'record?.payload["old_customer"]' in swift["BusinessCloudDetailView.swift"]
assert 'TXBusinessManualCountPolicy.total(fresh, returning)' in swift["BusinessCloudDetailView.swift"]
print("Build 109 aligned overnight entry and saved manual count guards PASS")

# Build 110 formal customer-count correction: isolated endpoint and exact receipt.
assert 'business_counts_v57 == true' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/business/counts-formal-v57"' in regular
assert 'formalCountsReadbackOnly' in swift["LedgerViewModel.swift"]
assert 'TXFormalBusinessCountsPanel(record: record' in swift["BusinessCloudDetailView.swift"]
print("Build 110 isolated formal manual customer count guard PASS")

# Build 111 independent details capability and receipt, no old test gate broadened.
assert 'business_details_v58 == true' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/business/details-formal-v58"' in regular
assert 'formalDetailsReadbackOnly' in swift["LedgerViewModel.swift"]
assert 'TXFormalBusinessDetailsPanel(record: record' in swift["BusinessCloudDetailView.swift"]
print("Build 111 isolated formal business details guard PASS")

# Build 112 independent unified formal sale capability and exact receipt.
assert 'business_unified_v59 == true' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/business/unified-formal-v59"' in regular
assert 'formalUnifiedReadbackOnly' in swift["LedgerViewModel.swift"]
assert 'TXFormalBusinessUnifiedPanel(record: record' in swift["BusinessCloudDetailView.swift"]
print("Build 112 isolated unified business save guard PASS")

# Build 113: record-scoped read-only preflight; amount controls fail closed.
assert 'business_unified_v60_scoped: Bool?' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/business/unified-eligibility-v60"' in regular
assert 'func v60UnifiedEligibility' in swift["LedgerViewModel.swift"]
assert 'result.record_sync_id == recordID, result.row_version == version' in swift["LedgerViewModel.swift"]
assert 'version != record.rowVersion || !receiptEditable' in swift["BusinessCloudDetailView.swift"]
print("Build 113 record-scoped business eligibility guard PASS")

# Build 114 independent linked formal amount correction and dual readback.
assert 'business_linked_edit_v61 == true' in swift["TXLedgerV33.swift"]
assert '"/api/v1/ledger-v33/business/linked-edit-preview-v61"' in regular
assert '"/api/v1/ledger-v33/business/linked-edit-formal-v61"' in regular
assert 'formalLinkedEditReadbackOnly' in swift["LedgerViewModel.swift"]
assert 'TXFormalLinkedBusinessEditPanel(record: record' in swift["BusinessCloudDetailView.swift"]
print("Build 114 isolated linked edit and dual readback guard PASS")

# Build 115 one active formal workspace editor; same V4 immutable operation.
assert 'TXFormalBusinessWorkspace(record: record' in swift["BusinessCloudDetailView.swift"]
assert 'editor(active).id(active)' in swift["BusinessCloudDetailView.swift"]
assert 'TXHistoryBillPreview(recordSyncID: record.syncId, bookID: bookID, inline: true)' in swift["BusinessCloudDetailView.swift"]
assert 'TXFormalBusinessWorkspaceMode.initial(result, billReservation: reserved, preferred: preferredMode,' in swift["BusinessCloudDetailView.swift"]
assert '!model.v33HasPending && !model.isLedgerV33Busy && !model.isBusinessCommitBusy' in historybill
assert 'if inline {' in historybill and 'Form { content }' in historybill
print("Build 115 single-editor workspace and reused V4 bill operation PASS")

# Build 116 display-only Android contribution; guarded V44 deletion from history.
assert 'struct TXBusinessContributionView: View' in swift["AndroidEntryComponents.swift"]
assert '经营贡献*' in swift["AndroidEntryComponents.swift"]
assert 'TXBusinessContributionView(date: scope.date' in v2editor
assert 'excludedPartnerIDs: Set<String>' in v2editor
assert 'deleteRequested ? "delete" : "edit"' in swift["BusinessCloudDetailView.swift"]
assert 'deleteRequested: existingDeleteMode' in business_ui85
# Full eligibility is now checked once on the requested record, not on every rendered row.
delete_entry = swift["Views.swift"].split("private func requestDeleteRecord(", 1)[1].split("private func ", 1)[0]
assert 'BusinessCorrectionEntryPolicy.allowed' in delete_entry
assert 'model.cachedV33Allows("business_linked_delete_v62")' in delete_entry
assert '!model.inlineLedgerEditing' in delete_entry and '!model.isUsingCachedAuthorization' in delete_entry
assert 'onRequestDelete?(record)' in swift["TXRecentLedgerHistory.swift"]
print("Build 116 contribution and guarded history actions PASS")

# Build 117 production presentation: no network permission check on tab appearance.
vm117 = swift["LedgerViewModel.swift"]
assert 'let cap = ledgerPermission' in vm117
assert 'private func clearSessionPermissions()' in vm117
assert 'permissionEpoch == epoch' in vm117
assert 'recordEligibility[key]' in vm117
assert 'api.v33Capabilities' not in vm117.split('func cachedV33Allows(_ feature:')[1].split('func v60UnifiedEligibility')[0]
assert 'api.v33Capabilities' in vm117.split('private func v33Run(')[1]
assert 'await checkV2()' not in swift["Views.swift"]
assert 'businessV2LocalEntryAllowed' in swift["Views.swift"]
assert 'Task { await model.refreshPurchaseCommitCapabilities() }' not in swift["PurchaseWorkspaceView.swift"]
assert '.task { await refreshSources() }' not in v2editor
assert '#if DEBUG\nstruct TXTestWorkbenchView' in swift["AndroidStyleShell.swift"]
assert '#if DEBUG\nstruct TestWriteLabView' in swift["TestWriteLabView.swift"]
print("Build 117 scoped presentation cache; fresh write guards retained PASS")

# Build 118: opt-in formal purchase and member permissions, no generic write.
assert 'formal_purchase_history_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formal_purchase_delete_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formalOperations' not in swift["CloudAPI.swift"]
assert 'formalPurchaseReadbackOnly' in vm117
assert 'cap.allows("purchase_history_delete", book: selectedBook)' in vm117
assert 'historyDeleteAllowed' in swift["PurchaseCloudDetailView.swift"]
assert 'model.cachedV33Allows("business_linked_edit_v61")' in swift["BusinessCloudDetailView.swift"]
print("Build 118 formal role and independent purchase deletion guards PASS")

# Build 119: explicit V62 RC2 plan edit and rollback permission, previews on deliberate action.
assert 'formal_purchase_plan_edit_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formal_purchase_plan_delete_v62 == true' in swift["TXLedgerV33.swift"]
assert 'model.cachedV33Allows("purchase_plan_edit")' in swift["TXPurchasePlanEditPanel.swift"]
assert 'model.cachedV33Allows("purchase_plan_delete")' in swift["TXPurchasePlanDeletePanel.swift"]
assert '.task(id: key) { await load() }' not in swift["TXPurchasePlanDeletePanel.swift"]
assert '["purchase_history", "purchase_plan_edit", "purchase_plan_delete", "purchase_items_v62"].contains(p.feature)' in vm117
print("Build 119 scoped plan correction, explicit deletion preview and recovery PASS")

# Build 120: existing-ID master data editing, pristine-only owner operations.
assert 'formal_basic_partner_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formal_basic_delete_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formal_profit_rules_v62 == true' in swift["TXLedgerV33.swift"]
assert 'cachedV33Allows(rules != nil ? "profit_rules" : "basic_delete")' in vm117
assert '["profit_rules","basic_delete","basic_partner","rule_set"].contains(p.feature)' in vm117
assert 'formalRuleReadbackOnly' in vm117
print("Build 120 formal existing-identity management and protected recovery PASS")

# Build 121: new identity admission separately confirmed by server.
assert 'formal_basic_create_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formal_partner_create_v62 == true' in swift["TXLedgerV33.swift"]
assert 'formalMasterCreateReadbackOnly' in vm117
assert 'private var canCreateMaster' in swift["TXBasicDirectoryView.swift"]
assert '新增测试商品' not in swift["TXBasicDirectoryView.swift"]
print("Build 121 formal master creation explicit scope and readback PASS")

# Build 123: independent formal item lifecycle gate and receipt recovery.
assert 'formal_purchase_items_v62 == true' in swift['TXLedgerV33.swift']
assert '"purchase_items_v62": "purchase/items-formal-v62"' in swift['CloudAPI.swift']
assert 'formal ? "purchase_items_v62"' in swift['LedgerViewModel.swift']
assert 'formal || preservingStock' in swift['LedgerViewModel.swift']
assert 'model.cachedV33Allows("purchase_items_v62")' in swift['TXPurchaseItemsPanel.swift']
print("Build 123 formal purchase item lifecycle contract PASS")

# Build 124: history-specific proportion capability never grants lifecycle edits.
assert "formal_profit_rules_history_v62 == true" in swift["TXLedgerV33.swift"]
assert 'model.cachedV33Allows("profit_rules_history_v62")' in swift["TXProfitRuleDirectoryView.swift"]
assert ".disabled(historicalRatiosOnly)" in swift["TXProfitRuleDirectoryView.swift"]
print("Build 124 history profit ratio guard PASS")

# Build 125: formal master lifecycle, scoped recovery and exact transport whitelist.
assert 'formal_store_status_v62 == true' in swift['TXLedgerV33.swift']
assert 'formal_basic_delete_unused_v62 == true' in swift['TXLedgerV33.swift']
assert 'delete?.table != "partner"' in vm117
assert 'cap.allows("store_status_v62", book: selectedBook)' in vm117
assert 'storeStatusReadbackOnly' in vm117
assert 'model.localBusinessRecoveryStores(date: selectedKey).filter { recoverable.contains($0.id) }' in swift['Views.swift']
for path in ('business/linked-delete-preview-formal-v62', 'business/linked-reentry-candidates-formal-v62', 'business/linked-delete-formal-v62', 'business/linked-reentry-formal-v62', 'purchase/items-formal-v62', 'purchase/history-test', 'purchase/plan-edit-preview-test', 'purchase/plan-delete-preview-test', 'purchase/plan-edit-test', 'purchase/plan-delete-test'):
    assert 'path == "/api/v1/ledger-v33/' + path + '"' in regular, path
print("Build 125 master lifecycle and exact transport whitelist PASS")

# Build 127: compact business recovery is still reachable without deleting reservations.
views127 = swift["Views.swift"]
assert "@State private var showBusinessRecovery = false" in views127
assert "DisclosureGroup(isExpanded: $showBusinessRecovery)" in views127
assert views127.index("TXBusinessLinkedReentryPanel(date: selectedKey)") < views127.index("            businessRecoverySection\n")
assert "if try outbox.load(scope) != nil" in views127
assert "if try TXBusinessV2DraftStore.load(scope) != nil" in views127
purchase127 = swift["PurchaseWorkspaceView.swift"]
assert "dailyOrderSection" not in purchase127
history128 = swift["TXRecentLedgerHistory.swift"]
assert "selectedAndPreviousDays(" in history128
assert "CloudPurchaseDetail(order: order, snapshot: model.snapshot, index: index)" in history128
assert "ForEach(detail.items)" in history128
assert "detail.status != .matched" in history128
assert 'accessibilityHint(canDelete ? "点击编辑，长按删除" : "点击查看或编辑")' in history128
assert '.txHistoryPress(canDelete: canDelete, edit: openEdit, delete: prepareDelete)' in history128
print("Build 127 inline daily purchases and compact non-destructive business recovery PASS")

assert 'input("重量", value: $line.unitWeightJin)' in purchase_editor_ui
assert 'stockField' in purchase_editor_ui
assert '"完成采购"' in purchase_editor_ui
assert 'TXCompactPurchaseOrderCard(order: order,' in history128 and 'detail: CloudPurchaseDetail(order: order,' in history128
assert '保存营业记录' in v2editor
assert 'Capsule().stroke' in settlement_ui
print("Build 128 Android-style compact input and history presentation PASS")

# Build 129: keep canonical validation and scoped persistence behind fewer taps.
assert 'line.unitPrice = (try? PurchaseDraftPolicy.unitPriceForExactLineTotal(raw, line: line)) ?? ""' in purchase_editor_ui
assert 'UserDefaults.standard.set(buyer.id, forKey: buyerPreferenceKey)' in purchase_editor_ui
assert 'account.lowercased() + "|" + bookID.lowercased()' in purchase_editor_ui
assert 'Task { await submitPurchase(draft) }' in purchase127
assert 'workspace.save(item, account: account, bookID: bookID)' in purchase127
assert 'try store.reserve(proposal, account: user.username, bookID: book.id)' in swift["LedgerViewModel.swift"]
assert 'func nextField()' in swift["FastEntryFields.swift"]
assert 'if permitted { onClose(); return }' in v2editor
assert '.task(id: previewKey)' in settlement86
assert 'savedRatio(row.id)' in settlement86
assert 'AndroidNumericIdentity.exact($0.payload["partner_id"]) == partnerID' in settlement86
print("Build 129 unified history, exact inline totals, scoped buyer preference, verified close and read-only auto preview PASS")

assert 'guard let report = currentResult, report.blocker == nil else { return }' in settlement86
assert 'UIActivityViewController(activityItems: items' in settlement86
assert '不代表转账已登记或资金已结清' in settlement86
print("Build 129 daily preview sharing is guarded and read-only PASS")

# Build 130: presentation does not grant permissions or change automatic save.
directory130 = swift["TXBasicDirectoryView.swift"]
assert ".contextMenu" in directory130 and ".swipeActions" in directory130
assert "if editable { Button(action: onEdit)" in directory130
assert "model.v42SubmitManagement(delete: target" in directory130
assert 'statusFilter == "启用"' in directory130
rule130 = swift["TXProfitRuleDirectoryView.swift"]
assert "private var editedTotal: Decimal?" in rule130 and "inlineRules" in rule130
assert "guard editorScope == scope, canEdit, TXManagementRule.valid(rules)" in rule130
assert "model.v42SubmitManagement(rules: values" in rule130
inventory130 = swift["TXInventory094Page.swift"]
assert "showInventorySummary" in inventory130 and "stockFilter" in inventory130
assert "queueAutosave()" in inventory130 and "TXInventory094DraftStore.save(next, scope: scope)" in inventory130
assert "TXInventoryLocalSyncStore.set(date: date, account: account, book: book, pending: true)" in inventory130
print("Build 130 compact master and inventory UI, guarded inline ratios PASS")

# Build 131: analytics use only observed transactions and saved accounting records.
insights131 = swift["ReadOnlyInsightsViews.swift"]
customer131 = swift["CustomerReadOnlyModels.swift"]
assert 'Text("位置").tag("位置")' in insights131
assert 'if customerTab != "账单"' in insights131
assert 'compareObservedDates(current: endDate' in insights131
assert 'guard !currentRows.isEmpty, !previousRows.isEmpty' in customer131
assert 'current != previous' in customer131
assert "TXStatsCalendarPolicy.days(" in insights131
assert 'location.isEmpty || !sales.isEmpty' in insights131
assert 'if metrics.contains(.profit), location.isEmpty' in insights131
assert 'TXInventory096Analysis.recordedDailyProfit(events: allSales, orders: orders)' in insights131
assert 'actual = recordedDailyProfit(events: events, orders: orders)' in swift["TXInventory096Analysis.swift"]
assert 'homeCustomerSummary' in swift["Views.swift"]
assert 'receipts.isEmpty' in swift["Views.swift"]
assert 'in: Capsule()' in swift["TXMainNavigation.swift"]
assert '"/api/v1/sync/push"' not in insights131
print("Build 131 observed customer comparison, calendar accounting scope and compact navigation PASS")

# Build 131 compile fix: split complex purchase card without weakening its detail check.
assert 'struct TXCompactPurchaseOrderContent: View' in history128
assert 'struct TXCompactPurchaseItemRow: View' in history128
assert 'TXCompactPurchaseItemRow(item: item)' in history128
assert 'detail.status != .matched' in history128
print("Build 131 split purchase card and retained cloud detail guards PASS")

# Build 132: real pending-plan write is distinct from completed purchases.
plan132 = swift["TXLedgerV33.swift"]
purchase132 = swift["PurchaseWorkspaceView.swift"]
assert 'formal_purchase_pending_v63 == true' in plan132
assert 'body.pending_lines == nil else { return false }' in plan132
assert 'changes.count == 1 + 2 * rows.count' in plan132
assert 'collab.payload["purchase_order_sync_id"]?.text == ""' in plan132
assert '"/api/v1/ledger-v33/purchase/pending-formal-v63"' in regular
assert 'func v63SavePurchasePlan(' in vm117 and 'func v63EditPendingPlan(' in vm117
assert 'Button("计划采购")' in purchase_editor_ui
assert 'Button("一键完成采购")' in purchase132
assert 'lines[i].unitPrice = ""' in purchase132
assert 'TXPendingPlanEditorV63' in purchase132
print("Build 132 distinct pending-plan transport and scoped grouped completion PASS")

assert 'TXHistoricalPartnerNames.index(all)' in swift["TXFundDataAdapter.swift"]
assert 'TXHistoricalPartnerNames.index(all)' in swift["TXDailySettlement092.swift"]
assert 'historicalNames[id]?.contains(name) != true' in swift["TXFundDataAdapter.swift"]
assert 'historicalNames[id]?.contains(name) != true' in swift["TXDailySettlement092.swift"]
assert 'isDisjoint(with: historical)' in swift["CloudModels.swift"]
print("V63 historical label validation retains numeric identity checks PASS")

# Build 133: date tap and drag are mutually exclusive. Keep date changes
# behind the same guarded binding; the primary settlement page only opens
# already persisted DAILY transfers via the pre-existing operation path.
daybar133 = swift["AndroidStyleShell.swift"].split("struct TXDayBar: View {", 1)[1].split("struct TXPageDateHeader", 1)[0]
assert ".exclusively(before: TapGesture())" in daybar133
assert "case .first(let value):" in daybar133 and "case .second:" in daybar133
assert "DragGesture(minimumDistance: 10)" in daybar133
assert daybar133.count("showCalendar = true") == 1
assert ".accessibilityAction { openCalendar() }" in daybar133
assert 'guard BusinessDates.key(next) != BusinessDates.key(date)' in daybar133
assert 'SettlementTransferDetailRow(item: item, compact: true)' in settlement_ui
assert '$0.date == endDate && $0.kind.uppercased() == "DAILY"' in settlement_ui
assert "TXSettlementPreparationPolicy.canEditSavedTransfer(" in settlement_ui
assert (root.parent / "Tests" / "TXDateGesture133Tests.swift").exists()
print("Build 133 exclusive date gesture and persisted DAILY transfer entry PASS")
assert daybar133.count("guard isEnabled else { return }") == 2
assert 'if isEnabled && BusinessDates.key(next) != BusinessDates.key(date)' in daybar133

# Build 133 purchase auto-fill only on explicit identity selection; retain the
# original manual hint and exact-total checks. No change to write contracts.
purchase133 = swift["PurchaseWorkspaceEditorView.swift"]
assert 'PurchaseLastPricePolicy.unambiguousSuggestion' in purchase133
assert 'guard line.sourcePlanItemSyncID == nil, fruit.id != line.fruitSyncID' in purchase133
assert 'guard line.sourcePlanItemSyncID == nil, unit != line.unit' in purchase133
assert 'ForEach(["箱", "筐", "件", "袋"]' in purchase133
assert '.onChange(of: line.fruitSyncID)' not in purchase133
assert '.onChange(of: line.unit)' not in purchase133
assert 'amounts.count == 1' in swift["PurchaseLastPricePolicy.swift"]
assert (root.parent / "Tests" / "TXPurchasePrice133Tests.swift").exists()
assert 'initialDate: date, initialTransferID: item.id' in settlement_ui
assert 'TXSettlementPreparationPolicy.canEditSavedTransfer(' in settlement_ui
print("Build 133 explicit purchase price suggestion and direct saved transfer entry PASS")

# Build 133 post-save counts continuation uses the existing V57 writer only
# after the original V2 ledger and customer streams have verified.
assert 'onSavedForCounts(recordID)' in v2editor
assert v2editor.index('try await model.submitBusinessV2(request, draft: draft)') < v2editor.index('onSavedForCounts(recordID)')
assert 'recordID == BusinessUploadPolicy.androidSyncID(date: scope.date, storeSyncID: scope.storeID)' in swift["Views.swift"]
assert 'v2EditorScope == scope, scope.permits(model.account, model.selectedBook)' in swift["Views.swift"]
assert 'preferredFormalMode = .counts' in swift["Views.swift"]
assert 'model.v57SubmitBusinessCounts' not in v2editor
assert 'model.v57SubmitBusinessCounts(target, date: date, expectedScope: original)' in swift["BusinessCloudDetailView.swift"]
assert 'if billReservation { return available.contains(.bill) ? .bill : nil }' in swift["BusinessCloudDetailView.swift"]
assert 'if let preferred, available.contains(preferred)' in swift["BusinessCloudDetailView.swift"]
assert (root.parent / "Tests" / "TXBusinessEntry133Tests.swift").exists()
assert 'showRecordActions: model.cachedV33Allows("purchase_plan_delete")' in purchase132
assert 'TXPurchasePlanDeletePanel(order: order, bookID: bookID,' in swift["PurchaseCloudDetailView.swift"]
print("Build 133 verified post-save counts and existing whole-order restore entry PASS")

# Recent history rows share an exclusive long press/tap recognizer. An
# explicit gesture may open an editor or preview, never submit a deletion.
assert 'hold.minimumPressDuration = 0.5' in recent and 'hold.allowableMovement = 10' in recent
assert 'tap.require(toFail: hold)' in recent and 'other.view is UIScrollView' in recent
assert 'guard recognizer.state == .began, parent.enabled, parent.canDelete else { return }' in recent
assert 'onRequestDelete?(record)' in recent
assert '.txHistoryPress(canDelete: canDelete, edit: { openExistingRecord(row) }' in swift["Views.swift"]
direct146 = swift["TXDirectPurchaseHistoryEditor.swift"]
assert 'TXDirectPurchaseHistoryEditor(order: order, request: request' in recent
assert 'guard canDelete, let account' in recent
card146 = recent.split("struct TXCompactPurchaseOrderCard: View", 1)[1].split("private struct TXCompactPurchaseOrderContent: View", 1)[0]
prepare146 = card146.split("private func prepareDelete()", 1)[1].split("private func confirmDelete(", 1)[0]
assert 'v47PurchasePlanDeletePreview' in prepare146
assert 'v43SubmitPurchaseHistory' not in prepare146 and 'v47SubmitPurchasePlanDelete' not in prepare146
assert card146.count(".sheet(") == 1 and card146.count(".alert(") == 1
assert 'Button("确认删除", role: .destructive) { confirmDelete(value) }' in card146
assert 'target.matches(orderID: order.id, date: order.date, snapshot: model.snapshot)' in card146
assert 'model.cachedV33Allows("purchase_history_delete")' in card146
assert 'model.cachedV33Allows("purchase_plan_delete")' in card146
assert 'target.matches(snapshot)' in direct146
assert 'request.matches(account: model.account?.username, bookID: model.selectedBookID)' in direct146
assert '.sheet(' not in direct146
assert 'v43SubmitPurchaseHistory' in direct146 and 'v52SubmitPurchaseItems' in direct146 and 'v51SubmitPlanEdit' in direct146
assert (root.parent / "Tests" / "TXDirectPurchaseRouteTests.swift").exists()
assert 'account == self.account && bookID == self.bookID' in purchase_details
assert 'current.expected_row_version == original.expected_row_version' in purchase_details
assert 'current.lines.map(\\.expected_row_version) == original.lines.map(\\.expected_row_version)' in purchase_details
assert 'Button("确认删除", role: .destructive) { confirmRequestedDelete() }' in purchase_details
assert 'autoStart: historyRequest?.entry == .delete && plannedOrder' in purchase_details
assert 'await load()' in swift["TXPurchasePlanDeletePanel.swift"]
assert 'TXBusinessLinkedDeletePanel(recordID: recordID, date: date, bookID: bookID, autoStart: true, onVerifiedDelete: onClose)' in swift["BusinessCloudDetailView.swift"]
assert 'if deleteRequested && allowed { confirmDelete = true }' in swift["BusinessCloudDetailView.swift"]
assert 'if autoStart && value.matches(ledger:' in swift["TXBusinessLinkedDeletePanel.swift"]
print("Build 133 direct history editing and confirmed, scoped deletion PASS")

# Build 133 automatic overnight source adoption; edited following morning
# must still conflict with a newer cloud revision. Reserved requests are immutable.
assert 'guard boundFollowingRevision == following else { return false }' in v2editor
assert 'next.collectors[index].bindCurrentSources(previous: pair.0.revision, following: pair.1.revision)' in v2editor
assert 'reserved == nil, queuedIntent == nil, billPlan == nil, billReserved == nil, !working' in v2editor
assert 'try outbox.reserve(immutable)' in swift["LedgerViewModel.swift"]
assert 'guard input.matchesSources(previous: pair.0.revision, following: pair.1.revision)' in v2editor
print("Build 133 automatic overnight source binding, preserved replacement conflict and request lock PASS")

# The row-specific settlement entry cannot fall back to another transfer.
entry133 = swift["SettlementTestPreparation.swift"]
assert 'if let fixedEntry { transferID = fixedEntry.transferID; return }' in entry133
assert '(fixedEntry == nil || $0.id == fixedEntry?.transferID)' in entry133
assert 'fixedScopeMatches &&' in entry133
assert 'account: account, bookID: bookID))' in settlement_ui
assert 'TXDailyTransferReadout(transfers: currentDailyTransfers).label' in settlement_ui
assert (root.parent / "Tests" / "TXSavedTransferEntry133Tests.swift").exists()
assert '.task(id: loaded) { await autoRefreshSourcesIfNeeded() }' in v2editor
auto133 = v2editor.split("private func autoRefreshSourcesIfNeeded() async {", 1)[1].split("private func refreshSources() async {", 1)[0]
assert 'attemptedAutomaticSourceRefresh = true' in auto133
assert 'refreshAllTestWriteCapabilities' not in auto133
assert 'await model.refreshCustomer()' in auto133
print("Build 133 fixed transfer entry and one automatic overnight sync PASS")

# History performance and home-only controls; no change to write authorization.
assert 'TXHistoryTouchSurface: UIViewRepresentable' in recent
assert 'recognizer.delaysTouchesBegan = false' in recent
assert 'recognizer.cancelsTouchesInView = false' in recent
assert 'let index = CloudPurchaseDetail.Index(snapshot: model.snapshot)' in recent
# V64: exact Android numeric identity is still required for ordinary rows.
# Collaborative children have a deterministic, non-numeric parent identity.
history64 = swift["CloudPurchaseDetail.swift"]
assert 'AndroidNumericIdentity.exact(source.payload["id"])' in history64
assert 'parentID.flatMap { index.parents[$0] }' in history64
assert 'parents.count == 1 && parents[0].syncId == order.id' in history64
assert 'numericUnique ? (parentID.flatMap { index.children[$0] } ?? []) : []' in history64
assert 'TXPurchaseParentIdentity.collaborationParent(event)' in history64
assert 'index.explicitChildren[order.id]' in history64
assert 'TXPurchaseParentIdentity.collaborationParent(item)' in swift["TXInventory094Policy.swift"]
assert 'guard !report.hasGlobalIssues' in swift["TXLedgerV33.swift"]
assert 'guard !report.quarantines(draft)' in swift["TXLedgerV33.swift"]
assert 'LazyVStack' in recent
assert 'proxy.scrollTo(target, anchor: .top)' in swift["Views.swift"]
assert 'case .home: HomePage(selectedTab: $selectedTab)' in dashboard_ui
assert 'model.selectBook(book.id)' not in dashboard_ui
assert 'model.selectBook(book.id)' in swift["Views.swift"].split("private struct HomePage: View", 1)[1].split("private struct BusinessDraftDisplayRow", 1)[0]
assert 'accessibilityLabel("同步账本")' not in swift["Views.swift"]
assert 'TXCoreSyncControl()' in swift["AndroidStyleShell.swift"]
assert 'TXLastBookPreference.save(bookID, account: account.username)' in swift["LedgerViewModel.swift"]
assert swift["LedgerViewModel.swift"].count("restorePreferredBook(for: verifiedAccount)") == 2
assert 'restorePreferredBook(for: profile.account)' in swift["LedgerViewModel.swift"]
assert 'let available = books.filter(\\.isAvailable)' in swift["TXLastBookPreference.swift"]
assert (root.parent / "Tests" / "TXHistoryPerformanceTests.swift").exists()
print("History native gestures, indexed purchase rows and scoped book preference PASS")

# Build 133 Android-aligned home; preserve existing recorded profit and
# separate manual customer counts from imported receipt statistics.
home133 = swift["Views.swift"].split("private struct HomePage: View", 1)[1].split("private struct BusinessDraftDisplayRow", 1)[0]
assert home133.index("brandHeader\n") < home133.index("WeatherHomeSummary().padding") < home133.index('TXDayBar(date: $model.workDate, label: "经营日期"')
assert home133.count("TXCoreSyncControl()") == 1
assert 'TXHomeReadout(snapshot: model.snapshot, date: model.workDate)' in home133
assert 'TXInventory096Readout.report(model, date: today)' in home133
assert 'report?.recordedProfit' in home133 and 'r.knownAvailable' in home133
assert 'TXHomeMetric(title: "营业额"' in home133 and 'TXHomeMetric(title: "采购金额"' in home133
assert 'TXHomeMetric(title: "实际利润"' in home133 and 'TXHomeMetric(title: "预估利润 ›"' in home133
assert 'customerCounts(summary)' in home133 and 'homeCustomerSummary' in home133
assert 'guard let point else { connected = false; continue }' in home133
assert 'coreAction(' not in home133
assert 'TXHomePreferences.key(account: account, book: book)' in home133
assert 'guard request.id == preferenceKey else { return }' in home133
homeprefs133 = swift["TXHomePresentation.swift"]
assert '.prefix(8)' in homeprefs133 and 'seen.insert($0).inserted' in homeprefs133
assert 'values.count == rows.count ? values.reduce(0, +) : nil' in homeprefs133
assert 'TXBusinessManualCountPolicy.count' in homeprefs133
assert 'byDay[day]?.reduce' in homeprefs133
assert 'model.chooseWeatherLocation(store.id)' in swift["WeatherAlertsView.swift"]
assert '日级预报 · 非营业时段逐小时天气' in swift["WeatherAlertsView.swift"]
assert (root.parent / "Tests" / "TXHomePresentationTests.swift").exists()
print("Build 133 Android-style home, scoped settings and read-only metrics PASS")

# Build 134: opt-in finance correction uses separate paths and immutable receipts.
finance134 = swift["TXPurchaseFinanceV64.swift"]
assert 'purchase_finance_v64_features?.contains(feature) == true' in swift["TXLedgerV33.swift"]
assert 'purchase_finance_v64 == true' in swift["TXLedgerV33.swift"]
assert 'proof.receiptMatches(self.changes, invalidate: invalidate)' in swift["TXLedgerV33.swift"]
assert 'proof.readback(snapshot, invalidate: invalidate)' in swift["TXLedgerV33.swift"]
assert 'selectedEndpoint = base + "-finance-v64"' in regular
assert 'endpoint + "-finance-preview-v64"' in regular
assert 'result.finance_proof.matches(snapshot, date: date)' in swift["LedgerViewModel.swift"]
assert 'cap.allowsPurchaseFinanceV64(p.feature, book: selectedBook)' in swift["LedgerViewModel.swift"]
assert 'if receipt == nil && (queryOnly || storedPlan != nil || p.body.finance_proof != nil' in swift["LedgerViewModel.swift"]
assert 'v.row_version + 1' in finance134 and 'operation == "DELETE"' in finance134
assert 'Set(live.map(\\.logicalKey))' in finance134
assert (root.parent / "Tests" / "TXPurchaseFinanceV64Tests.swift").exists()
print("Build 134 explicit V64 finance proof, exact readback and GET-only recovery PASS")

# Local-first purchase intent: old unqueued drafts cannot upload automatically.
assert "var autoSyncRequested: Bool? = nil" in swift["PurchaseWorkspaceModels.swift"]
assert "queued.autoSyncRequested = true" in purchase127
assert "$0.autoSyncRequested == true" in swift["LedgerViewModel.swift"]
assert "findPurchaseCommit(existing.proposal)" in swift["LedgerViewModel.swift"]

assert "CREATE TABLE IF NOT EXISTS local_intent" in swift["BusinessV2Transaction.swift"]
assert "try outbox.enqueue(TXBusinessV2QueuedIntent" in swift["LedgerViewModel.swift"]
assert "try await recoverBusinessV2(original)" in swift["LedgerViewModel.swift"]
assert "saveLocalAndClose()" in v2editor

assert "sessionVerificationPending = true" in swift["LedgerViewModel.swift"]
assert "restorePreferredBook(for: profile.account)" in swift["LedgerViewModel.swift"]
assert "if sessionVerificationPending" in swift["LedgerViewModel.swift"]
assert "localWriteWorkerID" in swift["LedgerViewModel.swift"]

# Build 137: scoped worker actor and local plan creation protection.
assert "@MainActor func sameScope()" in swift["LedgerViewModel.swift"]
assert "queued.localPlanOnly = true" in swift["LedgerViewModel.swift"]
assert "guard draft.localPlanOnly != true" in swift["LedgerViewModel.swift"]
assert "intent.localPlanStarted = true" in swift["LedgerViewModel.swift"]
assert "intent.localPlanConfirmed = true" in swift["LedgerViewModel.swift"]
assert "queryOnly || storedPlan != nil || p.body.finance_proof != nil" in swift["LedgerViewModel.swift"]

assert "queryOnly: true" in swift["LedgerViewModel.swift"]
assert "localPendingCount" in swift["Views.swift"]
assert "if count == 0 && !localWriteSyncBusy" in swift["LedgerViewModel.swift"]

# Build 137: exact authenticated history intent, no financial-proof deferral.
assert "var localDispatchState: String? = nil" in swift["TXLedgerV33.swift"]
assert "body.finance_proof == nil" in swift["TXLedgerV33.swift"]
assert "queued.localDispatchState = \"ready\"" in swift["LedgerViewModel.swift"]
assert "sending.localDispatchState = \"sending\"" in swift["LedgerViewModel.swift"]
assert "try TXLedgerV33Store.sameRequest(stored, p)" in swift["LedgerViewModel.swift"]
assert "dispatchLocalHistory: true" in swift["LedgerViewModel.swift"]

assert 'localDispatchState: "ready"' in swift["SettlementAtomicSubmitView.swift"]
assert 'attempt.localDispatchState = "sending"' in swift["LedgerViewModel.swift"]
assert "try await findSettlementOperation(p)" in swift["LedgerViewModel.swift"]
assert "TXSettlementCommitReadback.original(p, in: snapshot)" in swift["LedgerViewModel.swift"]

# Build 137 restart: only a matching confirmed CREATE can clear its residual lock.
assert "confirmsPlanOperation(id: pending.body.operation_id" in swift["LedgerViewModel.swift"]
assert "localPlanConfirmed == true" in swift["PurchaseWorkspaceModels.swift"]

# V65 RC6A: local lookups are separate from authoritative cloud rows.
local65 = swift["LedgerViewModel.swift"]
proposal65 = swift["TXLedgerV33.swift"]
assert 'snapshot.versions[table + "|" + identity] == nil' in proposal65
assert 'return TestLookup(id: identity, name: name, localID: "")' in proposal65
assert 'model.localEntryFruits' in swift["PurchaseWorkspaceEditorView.swift"]
assert 'model.localEntryPartners' in swift["BusinessV2DraftEditor.swift"]
assert 'model.localEntryStores' in swift["Views.swift"]
assert 'if history.localMasterEligible, sameScope(),' in local65
assert 'try TXLedgerV33Store.load(user.username, book.id) != nil { break }' in local65
assert 'let proposal = try PurchaseCommitPlanningPolicy.prepare(draft, account: user, book: book, records: events, capabilities: caps)' in local65
print("V65 RC6A draft-only UUID projection and dependency barrier PASS")

# RC6B: only never-sent creation intents may bind a fresh cursor.
queue65 = swift["TXLedgerV33.swift"]
vm65 = swift["LedgerViewModel.swift"]
assert 'enum TXMasterCreationQueue' in queue65
assert 'rows.removeFirst()' in queue65 and 'index == 0, sameCreation(rows[index], active)' in queue65
promote65 = vm65.split('private func promoteMasterCreation(')[1].split('private func syncLocalHistory(')[0]
assert promote65.index('try TXLedgerV33Store.save(active)') < promote65.index('try TXMasterCreationQueue.acknowledgePromotion(active)')
assert 'operationID: intent.body.operation_id' in promote65
assert 'try TXMasterCreationQueue.acknowledgePromotion(proposal)' in vm65
print("V65 RC6B durable FIFO promotion and original operation lock PASS")

# Build 140: a confirmation-only grant never exposes a full rule editor.
assert 'formal_rule_center_confirm_v68: Bool?' in swift["TXLedgerV33.swift"]
assert 'model.v33Capability("rule_set_full")' in swift["TXProfitRuleDirectoryView.swift"]
assert 'TXProfitRuleReadout.confirmationRows(snapshot) == ruleSet' in swift["LedgerViewModel.swift"]
print("Build 140 exact fallback-center confirmation UI guard PASS")

# Build 146 history UX: exact success only; pending finance/receipt paths remain protected.
assert 'TXHistorySaveOutcome.canClose(result)' in swift['TXDirectPurchaseHistoryEditor.swift']
assert '修改采购人／原明细' in swift['TXDirectPurchaseHistoryEditor.swift']
assert 'onVerifiedDelete?()' in swift['TXBusinessLinkedDeletePanel.swift']
assert 'target.sourceMatches(model.customerSnapshot, date: date, cleared: true)' in swift['TXBusinessLinkedDeletePanel.swift']
assert 'onSaved: onClose' in swift['BusinessCloudDetailView.swift']
for first, last in [('func v61LinkedEditPreview(', 'func v61SubmitLinkedEdit('), ('func v48LinkedDeletePreview(', 'func v48SubmitLinkedDelete(')]:
    body146 = swift['LedgerViewModel.swift'].split(first, 1)[1].split(last, 1)[0]
    assert 'await refresh()' in body146 and 'await refreshCustomer()' in body146
    assert 'cursor: customerCursor, date: date)' in body146
assert 'model.localPendingCount > 0' in swift['AndroidStyleShell.swift']
print('Build 146 exact close, purchase editor choice, linked preview and pending status PASS')

# Build 146: one activity/lock projection per history list, exact recheck on action.
assert 'purchaseActivityTypes(orderID:' in swift['CloudPurchaseDetail.swift']
card_perf146 = recent.split('struct TXCompactPurchaseOrderCard: View', 1)[1].split('private struct TXCompactPurchaseOrderContent: View', 1)[0]
render_guard146 = card_perf146.split('private var canDelete: Bool', 1)[1].split('private func openEdit()', 1)[0]
assert 'presentationPending' in render_guard146 and 'presentationKind' in render_guard146
assert 'v33HasPending' not in render_guard146 and 'TXDirectPurchaseRoute.kind' not in render_guard146
assert 'kind == presentationKind' in card_perf146 and 'target.matches(orderID:' in card_perf146
full_history146 = swift['Views.swift'].split('struct PurchasesHistoryView: View', 1)[1].split('private struct InventoryPage: View', 1)[0]
assert 'TXCompactPurchaseOrderCard' in full_history146 and 'LazyVStack' in full_history146
assert 'let presentationPending = model.v33HasPending' in full_history146
print('Build 146 shared activity index and consistent full history entry PASS')

# Build 146: incremental ordinary queue dispatch, fresh capability and exact request retained.
vm146 = swift['LedgerViewModel.swift']
queued146 = vm146.split('private func syncQueuedBusiness(', 1)[1].split('/// Only the original confirmed-by-user', 1)[0]
checked146 = vm146.split('private func submitBusinessV2Checked(', 1)[1].split('func recoverBusinessV2(', 1)[0]
assert 'try await freshBusinessV2(scope, token: token, forceFull: false)' in queued146
assert 'try await submitBusinessV2Checked(request, draft: draft, forceFull: false, queuedIntent: intent)' in queued146
assert 'try await recoverBusinessV2(original)' in queued146
assert 'try await freshBusinessV2(scope, token: token, forceFull: forceFull)' in checked146
assert 'api.businessV2Capabilities' in checked146 and 'guard rebuilt == immutable.prepared' in checked146
assert checked146.index('try outbox.reserve(immutable)') < checked146.index('api.businessV2Commit') < checked146.index('try await verifyBusinessV2')
assert 'submitBusinessV2Checked(immutable, draft: draft, forceFull: true)' in vm146
print('Build 146 ordinary business queue incremental preflight with fresh authorization PASS')

# Build 146: directory routine saves and honest scoped online member management.
assert 'value.requiresExplicitConfirmation(original: selection.event)' in swift['TXBasicRecordEditor.swift']
assert 'else { onSave(value) }' in swift['TXBasicRecordEditor.swift']
assert 'openExisting(event)' in swift['TXBasicDirectoryView.swift']
assert 'let editingAllowed = editable && !savingBasic' in swift['TXBasicDirectoryView.swift']
member146 = swift['TXBookMemberDirectoryView.swift']
assert 'change.matchesBefore(members)' in member146
assert 'try await model.manageBookMemberV65(change, expectedScope: original)' in member146
assert 'readable && change.matchesAfter(members)' in member146
assert 'Task { await submit(change, fromEditor: true) }' in member146
assert '.interactiveDismissDisabled(writing)' in member146
assert 'TXMemberManagementPolicy.setting(key, enabled: value, in: permissions)' in member146
print('Build 146 direct routine directory save and member scope/readback UI PASS')

# Build 146: no-op pull is not a content revision; explicit full replay still invalidates.
inv146 = swift['TXInventory094Page.swift']
assert 'TXInventoryRefreshPolicy.revision(scope: scope' in inv146
assert 'model.ledgerContentRevision' in inv146
assert 'if storedStocks != drafts || storedPrices != prices { reload() }' in inv146
assert 'model.cachedV33Allows("inventory_auto")' in inv146
assert 'original == scope else { return }' in inv146
assert 'if contentChanged { ledgerContentRevision &+= 1 }' in swift['LedgerViewModel.swift']
assert 'if model.v33HasPending { return "待核对" }' in swift['AndroidStyleShell.swift']
print('Build 146 inventory stable revision and honest pending sync indicator PASS')


# Shared-core phase 6: existing workspace is the single real dispatch owner.
store6 = swift["PurchaseWorkspaceStore.swift"]
claim6 = store6.split("func reserveFresh(", 1)[1].split("func saveUnreserved(", 1)[0]
assert claim6.index('try execute("BEGIN IMMEDIATE")') < claim6.index('guard try attempt(') < claim6.index('let result = try reserve(') < claim6.index('try execute("COMMIT")')
assert '== draft' in claim6 and 'try? execute("ROLLBACK")' in claim6
save6 = store6.split("func saveUnreserved(", 1)[1].split("func reserve(", 1)[0]
assert save6.index('try execute("BEGIN IMMEDIATE")') < save6.index('try assertEditable(') < save6.index('try save(draft') < save6.index('try execute("COMMIT")')
assert 'try store.saveUnreserved(queued, account: account, bookID: bookID)' in swift["PurchaseWorkspaceView.swift"]
worker6 = swift["LedgerViewModel.swift"].split("private func syncLocalPurchase(", 1)[1].split("func signIn(", 1)[0]
assert 'if proposal.operation == "create_purchase"' in worker6
assert worker6.index('try store.reserveFresh(') < worker6.index('receipt = try await commitPurchase(proposal)')
assert 'try await findPurchaseCommit(existing.proposal)' in worker6
assert 'PurchaseAtomicReadbackPolicy.confirmed' in worker6
print("Shared core phase 6 ordinary purchase single-dispatch guard PASS")


# Shared core phase 7: ordinary purchase incremental preflight and quiet refresh.
worker7 = swift["LedgerViewModel.swift"].split("private func syncLocalPurchase(", 1)[1].split("func signIn(", 1)[0]
assert 'let ordinary = draft.lines.allSatisfy { $0.sourcePlanItemSyncID == nil } && !v69DedicatedTestBook' in worker7
assert 'ordinary && allowIncrementalPreflight && cacheAvailable && currentCursor > 0 && before != nil' in worker7
assert 'await refresh(forceFull: !incremental, backgroundPurchase: ordinary)' in worker7
assert 'currentCursor == verifiedCursor, ledgerContentRevision == verifiedRevision' in worker7
assert 'await refreshPurchaseCommitCapabilities(preservePresentation: ordinary)' in worker7
assert worker7.index('try store.reserveFresh(') < worker7.index('receipt = try await commitPurchase(proposal)')
assert '(!ordinaryReadback || currentCursor >= receipt.syncCursor)' in worker7
assert 'await refresh(forceFull: true, backgroundPurchase: ordinaryReadback)' in worker7
assert 'var ordinaryPurchaseBaselineVerified = false' in swift["LedgerViewModel.swift"]
assert 'priorPurchaseAttempt == nil' in swift["LedgerViewModel.swift"]
assert 'model.isBusy && !model.purchaseBackgroundRefresh' in swift["PurchaseWorkspaceView.swift"]
assert '|| model.errorMessage != nil || model.isUsingCachedAuthorization || model.lastSyncAt == nil' in swift["PurchaseWorkspaceView.swift"]
print("Shared core phase 7 bounded incremental purchase preflight and silent presentation PASS")

# Shared core phase 8: queued business cannot dispatch after cancellation.
assert 'var automaticReferenceRebind: Bool? = nil' in swift["BusinessV2Transaction.swift"]
assert 'guard usesAutomaticOvernightReference' in v2editor
assert 'previous >= oldPrevious, following >= oldFollowing' in v2editor
assert 'intent.automaticReferenceRebind == true && !v69DedicatedTestBook' in queued146
assert 'try outbox.reserveQueued(immutable, intent: queuedIntent)' in checked146
assert checked146.index('try outbox.reserveQueued(') < checked146.index('api.businessV2Commit')
assert 'currentCursor == verifiedLedgerCursor, customerCursor == verifiedCustomerCursor' in checked146
assert 'try queued(intent.scope) == intent, try load(intent.scope) == nil' in swift["BusinessV2Transaction.swift"]
assert 'try transaction { try insertIntent(intent) }' in swift["BusinessV2Transaction.swift"]
assert 'try transaction { try deleteIntent(intent, verified: verified) }' in swift["BusinessV2Transaction.swift"]
print("Shared core phase 8 durable business queue and automatic source protection PASS")

# Phase 9 historical settlement presentation routing, not write authorization.
saved9 = swift["TXSavedDailyReadRouter.swift"]
assert 'if saved.mode == .preview' in saved9
assert 'if showCalculation' in saved9
assert '未同步独立利润分配明细' in saved9
assert 'AndroidNumericIdentity.exact($0.payload["settlement_id"])' in saved9
assert 'allParents.filter' in saved9 and 'funds.allSatisfy(linked), transfers.allSatisfy(linked)' in saved9
assert 'mode == .saved ? Set(transfers.map' in saved9
assert 'TXSavedDailyReadRouter(date: BusinessDates.key(selectedDate))' in swift["SettlementTableView.swift"]
assert 'linked.contains($0.id)' in swift["SettlementTableView.swift"]
assert 'TXDailySettlement092Policy.evaluate' not in saved9
assert 'v33SubmitDaily' not in saved9
assert (root.parent / "Tests" / "TXSavedDailyReadTests.swift").exists()
print("Shared core phase 9 saved daily routing and original transfer linkage PASS")

# Direct history hotfix: ordinary edits route to the existing guarded APIs.
assert 'receiptEditable == false && available.contains(.linked)' in swift["BusinessCloudDetailView.swift"]
assert 'await model.v60UnifiedEligibility(date: date, recordID: row.syncId, version: row.rowVersion)' in swift["BusinessCloudDetailView.swift"]
assert 'preferHistory: TXDirectPurchaseRoute.preferSimpleHistory' in swift["TXDirectPurchaseHistoryEditor.swift"]
assert 'localRejectionMessage = String(' in swift["LedgerViewModel.swift"]
assert 'proposal.rejectionDescription' in swift["LedgerViewModel.swift"]
assert 'a.localRejectionMessage = nil; b.localRejectionMessage = nil' in swift["TXLedgerV33.swift"]
print("Direct history edit routing and preserved rejection diagnostics PASS")
