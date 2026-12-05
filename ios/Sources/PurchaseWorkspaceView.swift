import SwiftUI

@MainActor
final class PurchaseWorkspaceModel: ObservableObject {
    @Published private(set) var drafts: [PurchaseWorkspaceDraft] = []
    @Published private(set) var attempts: [String: PurchaseCommitAttempt] = [:]
    @Published private(set) var storageReady = false
    @Published var message: String?
    private let store: PurchaseWorkspaceStore?

    init() {
        do {
            store = try PurchaseWorkspaceStore()
            storageReady = true
        }
        catch {
            store = nil
            storageReady = false
            message = error.localizedDescription
        }
    }

    func reload(account: String?, bookID: String?) {
        drafts = []
        attempts = [:]
        guard let account, let bookID, let store else { return }
        do {
            let existing = try store.load(account: account, bookID: bookID)
            var locked: [String: PurchaseCommitAttempt] = [:]
            for draft in existing {
                if let result = try store.attempt(
                    id: draft.id, account: account, bookID: bookID) {
                    locked[draft.id] = result
                }
            }
            drafts = existing
            attempts = locked
            storageReady = true
        } catch {
            storageReady = false
            message = "采购提交保护记录读取失败，已禁止进一步操作：" +
                error.localizedDescription
        }
    }

    func save(_ item: PurchaseWorkspaceDraft,
              account: String, bookID: String) -> Bool {
        guard let store else { message = "本机采购数据库不可用"; return false }
        do {
            try store.assertEditable(
                id: item.id, account: account, bookID: bookID)
            var queued = item
            queued.autoSyncRequested = true
            try store.save(queued, account: account, bookID: bookID)
            // The save is durable before returning. Avoid re-reading all old
            // drafts and their attempt files on the foreground save path.
            drafts.removeAll { $0.id == queued.id }
            drafts.insert(queued, at: 0)
            attempts.removeValue(forKey: queued.id)
            message = nil
            return true
        } catch {
            message = error.localizedDescription
            return false
        }
    }

    func reserve(_ proposal: PurchaseCommitProposal,
                 account: String, bookID: String) throws
        -> PurchaseCommitAttempt {
        guard storageReady, let store else {
            throw PurchaseAtomicError.persistentStore
        }
        let attempt = try store.reserve(
            proposal, account: account, bookID: bookID)
        reload(account: account, bookID: bookID)
        return attempt
    }

    func transition(_ attempt: PurchaseCommitAttempt,
                    to phase: PurchaseCommitAttempt.Phase,
                    receipt: PurchaseCommitReceipt? = nil,
                    account: String, bookID: String) throws {
        guard storageReady, let store else {
            throw PurchaseAtomicError.persistentStore
        }
        var changed = attempt
        changed.phase = phase
        changed.updatedAt = Date()
        if let receipt { changed.receipt = receipt }
        try store.updateAttempt(
            changed, account: account, bookID: bookID)
        reload(account: account, bookID: bookID)
    }

    func attempt(for draft: PurchaseWorkspaceDraft) -> PurchaseCommitAttempt? {
        attempts[draft.id]
    }

    func delete(_ item: PurchaseWorkspaceDraft,
                account: String, bookID: String) {
        guard let store else { return }
        do {
            try store.assertEditable(
                id: item.id, account: account, bookID: bookID)
            try store.delete(item.id, account: account, bookID: bookID)
            reload(account: account, bookID: bookID)
            message = "已删除本机草稿，没有删除云端采购"
        } catch { message = error.localizedDescription }
    }
}

private struct PurchaseWorkspaceEditorRequest: Identifiable {
    let id = UUID().uuidString
    let original: PurchaseWorkspaceDraft?
    let initialBuyerSyncID: String?
    let initialLines: [PurchaseDraftLine]?

    init(original: PurchaseWorkspaceDraft?,
         buyerSyncID: String? = nil,
         lines: [PurchaseDraftLine]? = nil) {
        self.original = original
        self.initialBuyerSyncID = buyerSyncID
        self.initialLines = lines
    }
}

struct PurchaseWorkspaceView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @StateObject private var workspace = PurchaseWorkspaceModel()
    private var date: Date { get { model.workDate } nonmutating set { model.workDate = newValue } }
    @State private var request: PurchaseWorkspaceEditorRequest?
    @State private var inlineEntry = false
    @State private var initialImportSource: Int?
    @State private var showDrafts = true
    @State private var showConfirmedDrafts = false
    @State private var showPlanDetails = false
    @State private var showInventoryEstimate = false
    @State private var reconcilingID: String?
    @State private var reviewedID: String?
    @State private var review: PurchaseCloudReconcileReport?
    @State private var pendingCommitID: String?
    @State private var showConfirm = false
    @State private var submittingID: String?
    @State private var savedPurchaseToConfirmID: String?
    @State private var selectedPendingPlan: PurchasePlanningRow?
    @State private var showPlanBuyerChooser = false
    @State private var showBatchBuyerChooser = false
    @State private var pendingEdit: TXPendingPlanEditSourceV63?
    @State private var localDelete: PurchaseWorkspaceDraft?

    private var day: String { BusinessDates.key(date) }
    private var planning: PurchasePlanningDay {
        PurchaseWorkspaceReadPolicy.materialize(
            Array(model.snapshot.records.values), date: day)
    }
    private var dailyOrders: [PurchaseOrderRow] {
        model.snapshot.purchases.filter { $0.date == day }
    }
    private var operationalLocalDrafts: [PurchaseWorkspaceDraft] {
        localDrafts.filter { TXLocalPurchaseDisplayPolicy.includes($0,
            attempt: workspace.attempt(for: $0), knownVersions: model.snapshot.versions) }
    }
    private var operationalPurchaseAmount: String {
        let local = operationalLocalDrafts.compactMap(\.total).reduce(Decimal(0), +)
        guard model.lastSyncAt != nil || !operationalLocalDrafts.isEmpty else { return "未同步" }
        let cloud = dailyOrders.reduce(0) { $0 + $1.totalCost }
        return money(cloud + NSDecimalNumber(decimal: local).doubleValue)
    }
    private var localDrafts: [PurchaseWorkspaceDraft] {
        workspace.drafts.filter { $0.date == day && $0.localPlanOnly != true }
    }
    private var visibleDrafts: [PurchaseWorkspaceDraft] {
        let routineIDs = Set(operationalLocalDrafts.map(\.id))
        return localDrafts.filter { draft in
            if routineIDs.contains(draft.id), model.localWriteSyncIssue == nil, canCommitCloud { return false }
            guard let attempt = workspace.attempt(for: draft) else { return true }
            return showConfirmedDrafts || attempt.phase != .confirmed || confirmedPurchaseChanged(attempt) || model.lastSyncAt == nil || model.isUsingCachedAuthorization
        }
    }
    private var canEdit: Bool {
        guard workspace.storageReady,
              let book = model.selectedBook else { return false }
        return PurchaseWorkspaceDraftPolicy.authorized(
            book: book, account: model.account)
    }

    private func confirmedPurchaseChanged(_ attempt: PurchaseCommitAttempt) -> Bool {
        guard attempt.phase == .confirmed,
              let receipt = attempt.receipt,
              model.lastSyncAt != nil,
              !model.isUsingCachedAuthorization else { return false }
        return !PurchaseAtomicReadbackPolicy.confirmed(
            attempt.proposal, receipt: receipt,
            records: Array(model.snapshot.records.values))
    }

    private var canCommitCloud: Bool {
        guard canEdit, !model.isUsingCachedAuthorization,
              let book = model.selectedBook,
              let caps = model.purchaseCommitCapabilities else { return false }
        return caps.eligible(book: book)
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 7) {
                dateHeader.disabled(inlineEntry)
                if model.errorMessage != nil || model.isUsingCachedAuthorization || model.lastSyncAt == nil { TXCloudSyncStatusBar(showRefresh: false) }
                metrics
                if submittingID != nil {
                    Label("正在核对原采购操作…", systemImage: "arrow.triangle.2.circlepath")
                        .font(.caption).foregroundColor(TXTheme.primary)
                }
                if inlineEntry {
                    inlineEditor
                } else {
                    purchaseActions
                    routineLocalOrders
                    if model.v33HasPending && (model.localWriteSyncIssue != nil || model.localPendingCount == 0) {
                        Button("核对未完成的计划或管理操作") {
                            Task { workspace.message = await model.v33Recover() }
                        }.disabled(model.isBusy || model.isLedgerV33Busy)
                    }
                    if let message = workspace.message {
                        Text(message).font(.caption2).foregroundColor(.secondary)
                    }
                    // Pending operations remain visible ahead of normal history.
                    if !visibleDrafts.isEmpty || (canEdit && !canCommitCloud) {
                        localDraftSection
                    }
                    localPlanSection
                    if !planning.pending.isEmpty { pendingSection }
                    if !planning.completed.isEmpty {
                    DisclosureGroup(isExpanded: $showPlanDetails) {
                        completedSection.padding(.top, 4)
                    } label: {
                        HStack(spacing: 4) {
                            Text("已完成采购").font(.subheadline.bold())
                            Spacer()
                            Text(String(planning.completed.count) + " 种 · " +
                                 money(planning.completedAmount))
                                .font(.caption).foregroundColor(.green)
                        }
                    }
                    .padding(7)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 8))
                    }
                    Divider()
                    TXRecentPurchaseDaysView(selectedDate: day)
                    DisclosureGroup("采购与库存利润预估", isExpanded: $showInventoryEstimate) {
                        TXInventory096Overview(date: day, compact: true)
                    }.font(.caption)
                    if !canCommitCloud {
                        Text("采购云端写入未授权，本机录入不计入结算。")
                            .font(.caption2).foregroundColor(.orange)
                    }
                }
            }
            .txCorePagePadding()
        }
        .txCoreKeyboardDismiss()
        .navigationBarBackButtonHidden(inlineEntry)
        .sheet(item: $request, onDismiss: {
            // Explicit save already persisted the upload intent. Closing the
            // editor does not wait for the cloud transaction.
            if let id = savedPurchaseToConfirmID,
               let draft = workspace.drafts.first(where: { $0.id == id }),
               canCommitCloud {
                date = BusinessDates.parse(draft.date) ?? date
            }
            savedPurchaseToConfirmID = nil
            model.requestLocalWriteSync()
        }) { edit in
            if let bookID = model.selectedBookID,
               let account = model.account?.username {
                PurchaseWorkspaceEditorView(
                    original: edit.original, date: date,
                    account: account, bookID: bookID,
                    initialBuyerSyncID: edit.initialBuyerSyncID,
                    initialLines: edit.initialLines) { item in
                        guard model.selectedBookID == bookID,
                              model.account?.username.lowercased()
                                  == account.lowercased(), canEdit else {
                            workspace.message = "账号或账本已切换，草稿未保存"
                            return false
                        }
                        let persisted = workspace.save(
                            item, account: account, bookID: bookID)
                        if persisted { savedPurchaseToConfirmID = item.id }
                        return persisted
                    }
                    .environmentObject(model)
            } else {
                Text("请先登录并选择账本")
            }
        }
        .sheet(item: $pendingEdit) { source in
            TXPendingPlanEditorV63(source: source).environmentObject(model)
        }
        .confirmationDialog("选择本次采购人",
                            isPresented: $showPlanBuyerChooser,
                            titleVisibility: .visible) {
            if let item = selectedPendingPlan {
                ForEach(PurchasePlanCompletionPolicy.availableBuyers(
                    for: item, partners: model.snapshot.testPartners)) { buyer in
                    Button(buyer.name) {
                        openPlanEntry(item, buyer: buyer)
                    }
                }
            }
        } message: {
            Text("只带入所选采购人的待采购计划；实际数量和单价需要确认。")
        }
        .confirmationDialog("选择本批实际采购人", isPresented: $showBatchBuyerChooser, titleVisibility: .visible) {
            ForEach(model.snapshot.testPartners) { buyer in
                Button(buyer.name) { openBatchEntry(buyer) }
            }
        } message: {
            Text("一次处理同一采购人的待采购项目。请逐项确认实际数量和单价；其他采购人的计划保持待采购。")
        }
        .alert("确认提交采购计划／订单？", isPresented: $showConfirm) {
            Button("取消", role: .cancel) { pendingCommitID = nil }
            Button("确认提交") {
                guard let id = pendingCommitID,
                      let draft = workspace.drafts.first(where: { $0.id == id })
                else { return }
                Task { await submitPurchase(draft) }
            }
        } message: {
            Text("提交成功后服务器一次性保存采购订单和商品明细，关联的待采购计划同步变为已完成。网络异常仅查询原操作，不重复新增。")
        }
        .alert("删除这笔本机采购？", isPresented: Binding(
            get: { localDelete != nil }, set: { if !$0 { localDelete = nil } })) {
            Button("取消", role: .cancel) { localDelete = nil }
            Button("删除", role: .destructive) {
                guard let draft = localDelete, let account = model.account?.username,
                      let book = model.selectedBookID, canEdit,
                      draft.account.lowercased() == account.lowercased(), draft.bookID == book else { return }
                workspace.delete(draft, account: account, bookID: book)
                localDelete = nil
                model.refreshLocalWriteStatus()
            }
        } message: { Text("仅可删除尚未提交的本机采购；已保留原请求的采购不会被删除。") }
        .onAppear {
            reload()
        }
        .onChange(of: model.localWriteSyncRevision) { _ in reload() }
        .onChange(of: model.selectedBookID) { _ in
            initialImportSource = nil
            inlineEntry = false
            model.inlinePurchaseEditing = false
            request = nil
            pendingEdit = nil
            savedPurchaseToConfirmID = nil
            clearReview()
            reload()
        }
        .onChange(of: model.account?.username) { _ in
            initialImportSource = nil
            inlineEntry = false
            model.inlinePurchaseEditing = false
            request = nil
            pendingEdit = nil
            savedPurchaseToConfirmID = nil
            clearReview()
            reload()
        }
    }

    private func openInlineEditor() {
        guard canEdit, request == nil, !inlineEntry, !model.inlineLedgerEditing,
              submittingID == nil, !showConfirm else { return }
        savedPurchaseToConfirmID = nil
        initialImportSource = nil
        model.inlinePurchaseEditing = true
        inlineEntry = true
    }

    private func openInlineImport(_ source: Int) {
        guard canEdit, request == nil, !inlineEntry, !model.inlineLedgerEditing,
              submittingID == nil, !showConfirm else { return }
        openInlineEditor()
        initialImportSource = source
    }

    private func closeInlineEditor() {
        initialImportSource = nil
        inlineEntry = false
        model.inlinePurchaseEditing = false
        // The completion tap is explicit consent for an ordinary new order.
        // Only the persisted draft enters the existing guarded atomic submit.
        let savedID = savedPurchaseToConfirmID
        savedPurchaseToConfirmID = nil
        if let id = savedID,
           let draft = workspace.drafts.first(where: { $0.id == id }) {
            date = BusinessDates.parse(draft.date) ?? date
            model.requestLocalWriteSync()
        }
    }

    @ViewBuilder private var inlineEditor: some View {
        if let bookID = model.selectedBookID, let account = model.account?.username {
            PurchaseWorkspaceEditorView(original: nil, date: date, account: account,
                bookID: bookID, initialImportSource: initialImportSource,
                onClose: closeInlineEditor, allowPlanSave: true) { item in
                    guard inlineEntry, model.selectedBookID == bookID,
                          model.account?.username.lowercased() == account.lowercased(),
                          canEdit else {
                        workspace.message = "账号或账本已切换，草稿未保存"
                        return false
                    }
                    let persisted = workspace.save(item, account: account, bookID: bookID)
                    if persisted { date = BusinessDates.parse(item.date) ?? date }
                    if persisted { savedPurchaseToConfirmID = item.id }
                    return persisted
                }
                .environmentObject(model)
        } else {
            Button("取消录入", action: closeInlineEditor)
        }
    }

    private var dateHeader: some View {
        TXCoreOperatingHeader(title: "采购", date: $model.workDate, allowFuture: true)
    }

    private var localPlanDrafts: [PurchaseWorkspaceDraft] {
        workspace.drafts.filter { $0.date == day && $0.localPlanOnly == true && $0.localPlanConfirmed != true }
    }

    @ViewBuilder private var localPlanSection: some View {
        if !localPlanDrafts.isEmpty {
            VStack(alignment: .leading, spacing: 5) {
                Text("本机待同步采购计划").font(.subheadline.bold())
                ForEach(localPlanDrafts) { draft in
                    HStack {
                        Text(draft.buyerName.isEmpty ? "未分配采购人" : draft.buyerName)
                        Text("\(draft.lines.count) 种 · " + (draft.total.map { PurchaseDraftPolicy.display($0) } ?? "待核对"))
                        Spacer()
                        Text(draft.localPlanStarted == true ? "待核对" : "待同步")
                            .foregroundColor(.orange)
                    }.font(.caption)
                    Text(draft.lines.map(\.fruitName).joined(separator: "、")).font(.caption2)
                }
                Button("重试同步") { model.requestLocalWriteSync() }
                    .font(.caption).disabled(model.localWriteSyncBusy)
            }.padding(7).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
        }
    }

    @ViewBuilder private var routineLocalOrders: some View {
        if model.localWriteSyncIssue == nil && canCommitCloud && !operationalLocalDrafts.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("当天采购记录").font(.headline)
                ForEach(operationalLocalDrafts) { draft in
                    Button {
                        clearReview()
                        request = PurchaseWorkspaceEditorRequest(original: draft)
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text(draft.buyerName).font(.subheadline.bold())
                                Spacer()
                                Text(draft.total.map { PurchaseDraftPolicy.display($0) } ?? "待核对")
                                    .font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                            }
                            Text(draft.lines.map(\.fruitName).joined(separator: "、"))
                                .font(.caption).foregroundColor(.secondary).lineLimit(2)
                        }.padding(7).frame(maxWidth: .infinity, alignment: .leading)
                            .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
                    }.buttonStyle(.plain)
                        .disabled(!canEdit || workspace.attempt(for: draft) != nil)
                        .contextMenu {
                            Button("删除", role: .destructive) { localDelete = draft }
                                .disabled(!canEdit || workspace.attempt(for: draft) != nil)
                        }
                }
            }
        }
    }

    private var metrics: some View {
        VStack(alignment: .leading, spacing: 4) {
        HStack(spacing: 6) {
            Text("计划金额：" + money(planning.plannedAmount))
                .foregroundColor(.secondary)
            Spacer(minLength: 3)
            Text("已采购金额：" + operationalPurchaseAmount)
                .foregroundColor(TXTheme.primary)
        }
        .font(.subheadline).lineLimit(1).minimumScaleFactor(0.7)
        .accessibilityElement(children: .contain)
        if !operationalLocalDrafts.isEmpty && model.localWriteSyncIssue != nil {
            Text("采购金额包含本机已保存记录；正式结算仍以核对后的数据为准。")
                .font(.caption2).foregroundColor(.orange)
        }
        let plans = localPlanDrafts.filter { $0.localPlanStarted != true }
        if !plans.isEmpty {
            Text("本机新增计划（待同步）：" + PurchaseDraftPolicy.display(plans.compactMap(\.total).reduce(Decimal(0), +)))
                .font(.caption2).foregroundColor(.secondary)
        }
        }
    }

    private var purchaseActions: some View {
        VStack(spacing: 5) {
            HStack(spacing: 5) {
                Button { openInlineImport(0) } label: {
                    Label("导入库存", systemImage: "square.and.arrow.down")
                        .font(.caption).lineLimit(1).minimumScaleFactor(0.75)
                        .frame(maxWidth: .infinity, minHeight: 26)
                }
                Button { openInlineImport(1) } label: {
                    Label("导入计划", systemImage: "list.bullet.clipboard")
                        .font(.caption).lineLimit(1).minimumScaleFactor(0.75)
                        .frame(maxWidth: .infinity, minHeight: 26)
                }
            }
            .buttonStyle(.bordered)
            Button(action: openInlineEditor) {
                Label("新增采购", systemImage: "plus.circle.fill")
                    .font(.subheadline.bold())
                    .frame(maxWidth: .infinity, minHeight: 28)
            }
            .buttonStyle(.bordered)
        }
        .disabled(!canEdit || submittingID != nil || showConfirm || model.inlineLedgerEditing)
    }

    private var pendingSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("待采购").font(.headline)
                Spacer()
                Text(String(planning.pending.count) + " 种")
                    .font(.caption.bold()).foregroundColor(.green)
                if !planning.pending.isEmpty && canCommitCloud && model.purchaseCommitCapabilities?.supportsCompletePlan == true {
                    Button("一键完成采购") { showBatchBuyerChooser = true }
                        .font(.caption.bold()).disabled(submittingID != nil || model.isBusy || model.v33HasPending)
                }
            }
            if !planning.hasPlan {
                notice("这一天还没有同步到采购计划。")
            } else if planning.pending.isEmpty {
                notice(planning.completed.isEmpty ?
                    "这一天暂无待采购商品。" : "✓ 当天采购已全部完成")
            } else {
                let names = Array(Set(planning.pending.map {
                    $0.buyerName.isEmpty ? "未分配采购人" : $0.buyerName
                })).sorted()
                ForEach(names, id: \.self) { name in
                    VStack(alignment: .leading, spacing: 7) {
                        Text(name).font(.subheadline.bold())
                        ForEach(planning.pending.filter {
                            ($0.buyerName.isEmpty ? "未分配采购人" : $0.buyerName) == name
                        }) { row in
                            HStack(alignment: .center, spacing: 4) {
                                PurchaseWorkspacePlanRow(item: row)
                                if model.cachedV33Allows("purchase_pending_v63") {
                                    Button {
                                        beginPendingEdit(row)
                                    } label: { Image(systemName: "pencil").frame(minWidth: 28, minHeight: 30) }
                                    .buttonStyle(.plain).disabled(model.isBusy || model.isLedgerV33Busy || model.v33HasPending)
                                    .accessibilityLabel("修改待采购 " + row.name)
                                }
                                if canEdit {
                                    Button {
                                        beginPlanEntry(row)
                                    } label: {
                                        Text(PurchasePlanCompletionPolicy.existingDraft(
                                            for: row.id, drafts: workspace.drafts) == nil
                                            ? "采购" : "继续")
                                            .font(.caption.bold())
                                            .frame(minWidth: 36, minHeight: 28)
                                    }
                                    .buttonStyle(.bordered)
                                    .accessibilityLabel("填写实际采购 " + row.name)
                                }
                            }
                        }
                    }
                    .padding(6)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 8))
                }
                Text("按实际数量、单价录入后确认完成。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            if !planning.warnings.isEmpty {
                ForEach(planning.warnings, id: \.self) { warning in
                    Label(warning, systemImage: "exclamationmark.triangle")
                        .font(.caption).foregroundColor(.orange)
                }
            }
        }
    }

    private var completedSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            if planning.completed.isEmpty {
                notice("该日期没有已完成采购计划。")
            } else {
                let names = Array(Set(planning.completed.map {
                    $0.buyerName.isEmpty ? "未指定采购人" : $0.buyerName
                })).sorted()
                ForEach(names, id: \.self) { name in
                    VStack(alignment: .leading, spacing: 8) {
                        Text(name).font(.subheadline.bold())
                        ForEach(planning.completed.filter {
                            ($0.buyerName.isEmpty ? "未指定采购人" : $0.buyerName) == name
                        }) { item in
                            PurchaseWorkspacePlanRow(item: item)
                            if item.hasVerifiedOrder,
                               let order = dailyOrders.first(where: {
                                   $0.id == item.linkedOrderID
                               }) {
                                NavigationLink(destination: PurchaseCloudDetailView(
                                    order: order, bookID: model.selectedBookID ?? "",
                                    showRecordActions: model.cachedV33Allows("purchase_plan_delete"))) {
                                    Label(model.cachedV33Allows("purchase_plan_delete")
                                          ? "采购单操作 · 整单恢复待采购" : "查看关联采购单",
                                          systemImage: "doc.text.magnifyingglass")
                                        .font(.caption)
                                }
                            } else {
                                Text("采购计划已标记完成，订单关联待核对")
                                    .font(.caption2).foregroundColor(.orange)
                            }
                        }
                    }
                    .padding(10)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 12))
                }
            }
        }
    }

    private var localDraftSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                showDrafts.toggle()
            } label: {
                HStack {
                    Text("本机采购 · " + String(visibleDrafts.count))
                        .font(.headline)
                    Spacer()
                    Image(systemName: showDrafts ? "chevron.up" : "chevron.down")
                }
            }
            .buttonStyle(.plain)
            if canEdit && !canCommitCloud {
                HStack {
                    Text("当前账本尚未获得云端采购写入授权")
                        .font(.caption).foregroundColor(.secondary)
                    Spacer()
                    Button("同步") {
                        Task { await model.refresh(); await model.refreshAllTestWriteCapabilities(); model.requestLocalWriteSync() }
                    }
                    .font(.caption)
                }
            }
            if showDrafts {
                if localDrafts.count > visibleDrafts.count || showConfirmedDrafts {
                    Toggle("显示已同步录入", isOn: $showConfirmedDrafts).font(.caption)
                }
                if !visibleDrafts.isEmpty {
                ForEach(visibleDrafts) { draft in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(draft.buyerName + " · " +
                                 (draft.purchaseType == "PLANNED" ?
                                  "计划采购" : "临时采购"))
                                .font(.subheadline.bold())
                            Spacer()
                            if let attempt = workspace.attempt(for: draft) {
                                Text(confirmedPurchaseChanged(attempt) ?
                                    "云端记录已变化" :
                                    (attempt.phase == .confirmed
                                     ? "云端已确认" : "提交待核对"))
                                    .font(.caption.bold())
                                    .foregroundColor(
                                        attempt.phase == .confirmed &&
                                        !confirmedPurchaseChanged(attempt)
                                        ? .green : .orange)
                            } else {
                                Text("待同步")
                                    .font(.caption.bold()).foregroundColor(.orange)
                            }
                        }
                        Text(String(draft.lines.count) + " 种商品 · " +
                             (draft.total.map {
                                PurchaseDraftPolicy.display($0)
                             } ?? "待核对金额"))
                            .font(.caption)
                        HStack {
                            Button("修改") {
                                clearReview()
                                request = PurchaseWorkspaceEditorRequest(
                                    original: draft)
                            }
                            .disabled(!canEdit || workspace.attempt(for: draft) != nil)
                            Spacer()
                            Button("核对云端") {
                                Task { await reconcile(draft) }
                            }
                            .disabled(!canEdit || model.isBusy ||
                                      reconcilingID != nil)
                            Spacer()
                            Button("删除本机录入", role: .destructive) {
                                if let bookID = model.selectedBookID,
                                   let account = model.account?.username,
                                   canEdit {
                                    clearReview()
                                    workspace.delete(draft,
                                        account: account, bookID: bookID)
                                }
                            }
                            .disabled(!canEdit || workspace.attempt(for: draft) != nil)
                        }
                        .font(.caption)

                        if let attempt = workspace.attempt(for: draft) {
                            if confirmedPurchaseChanged(attempt) {
                                Label("本机曾确认，但当前云端订单、商品或计划已变化；请核对安卓原始记录，不要重复提交。",
                                      systemImage: "exclamationmark.triangle")
                                    .font(.caption).foregroundColor(.orange)
                            } else {
                                Text(attempt.label)
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                            if attempt.phase != .confirmed {
                                Button(attempt.phase == .accepted ?
                                       "核对订单同步" : "查询原提交结果") {
                                    Task { await recoverPurchase(attempt) }
                                }
                                .disabled(model.isPurchaseCommitBusy || submittingID != nil ||
                                          model.isBusy)
                                .font(.caption)
                            }
                        } else if canCommitCloud, let caps = model.purchaseCommitCapabilities,
                                  caps.enabled && caps.atomic && caps.idempotency {
                            if draft.lines.contains(where: { $0.sourcePlanItemSyncID != nil }) &&
                               !caps.supportsCompletePlan {
                                Label("当前账本没有采购计划完成权限；请检查服务端计划编辑授权",
                                      systemImage: "lock.shield")
                                    .font(.caption).foregroundColor(.orange)
                            } else {
                            Button {
                                pendingCommitID = draft.id
                                showConfirm = true
                            } label: {
                                Label("同步采购到云端", systemImage: "arrow.up.doc.fill")
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(model.isPurchaseCommitBusy ||
                                      model.isBusy || submittingID != nil)
                            }
                        } else {
                            Text("此账本尚未授权采购云端提交，草稿保留本机，不影响结算")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                        if submittingID == draft.id {
                            ProgressView("正在安全提交采购")
                                .font(.caption)
                        }
                        if reconcilingID == draft.id {
                            HStack(spacing: 8) {
                                ProgressView()
                                Text("正在刷新云端并核对订单")
                                    .font(.caption)
                            }
                        } else if reviewedID == draft.id, let review {
                            Label(review.message, systemImage:
                                review.isConfirmedCloudOrder ?
                                "checkmark.shield.fill" :
                                "exclamationmark.triangle")
                                .font(.caption)
                                .foregroundColor(
                                    review.isConfirmedCloudOrder ? .green : .orange)
                        }
                    }
                    .padding(10)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 11))
                }
                } else {
                    notice("没有待同步采购")
                }
            }
        }
    }

    private func notice(_ text: String) -> some View {
        Text(text)
            .font(.caption)
            .foregroundColor(.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(11)
            .background(Color(UIColor.secondarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 11))
    }

    private func money(_ value: Double?) -> String {
        guard let value else { return "未核对" }
        return value.formatted(.number.precision(.fractionLength(2)))
    }

    private func beginPendingEdit(_ row: PurchasePlanningRow) {
        guard model.cachedV33Allows("purchase_pending_v63"), !model.v33HasPending,
              PurchasePlanCompletionPolicy.existingDraft(for: row.id, drafts: workspace.drafts) == nil else {
            workspace.message = "此计划存在待核对的本机操作，请先处理"; return
        }
        guard let source = TXPendingPlanEditSourceV63.make(row, model: model, date: day) else {
            workspace.message = "待采购来源不完整，请同步后核对"; return
        }
        pendingEdit = source
    }

    private func openBatchEntry(_ buyer: TestLookup) {
        guard canCommitCloud, model.purchaseCommitCapabilities?.supportsCompletePlan == true,
              request == nil, !inlineEntry, !model.inlineLedgerEditing, submittingID == nil,
              !model.v33HasPending else { return }
        let eligible = planning.pending.filter { row in
            PurchasePlanCompletionPolicy.availableBuyers(for: row, partners: [buyer]).count == 1
        }
        guard !eligible.isEmpty, eligible.count <= PurchaseDraftPolicy.maxLines else {
            workspace.message = "该采购人无待采购商品，或超过单次30项上限，请逐项处理"; return
        }
        guard eligible.allSatisfy({ PurchasePlanCompletionPolicy.existingDraft(for: $0.id, drafts: workspace.drafts) == nil }) else {
            workspace.message = "本批有未处理的本机录入，请先核对原操作，不能重复完成"; return
        }
        let events = Array(model.snapshot.records.values)
        var lines = eligible.compactMap { row in
            PurchasePlanCompletionPolicy.preparedItem(row.id, buyerSyncID: buyer.id, date: day, events: events)
        }
        guard lines.count == eligible.count else {
            workspace.message = "计划来源或采购人不一致，请先同步核对"; return
        }
        // Never use the estimate or zero as an unconfirmed actual price.
        for i in lines.indices { lines[i].unitPrice = "" }
        request = PurchaseWorkspaceEditorRequest(original: nil, buyerSyncID: buyer.id, lines: lines)
    }

    private func beginPlanEntry(_ item: PurchasePlanningRow) {
        guard canEdit else {
            workspace.message = "当前账号没有录入采购权限"
            return
        }
        if let existing = PurchasePlanCompletionPolicy.existingDraft(
            for: item.id, drafts: workspace.drafts) {
            if workspace.attempt(for: existing) != nil {
                workspace.message = "此计划已有锁定的采购提交操作，请在本机采购录入中查询原操作结果，禁止生成第二笔"
                return
            }
            clearReview()
            request = PurchaseWorkspaceEditorRequest(original: existing)
            return
        }
        let buyers = PurchasePlanCompletionPolicy.availableBuyers(
            for: item, partners: model.snapshot.testPartners)
        if buyers.count == 1, let buyer = buyers.first {
            openPlanEntry(item, buyer: buyer)
        } else if buyers.isEmpty {
            workspace.message = "该计划的采购人已变更或删除，无法安全带入，请先在安卓核对"
        } else {
            selectedPendingPlan = item
            showPlanBuyerChooser = true
        }
    }

    private func openPlanEntry(_ item: PurchasePlanningRow, buyer: TestLookup) {
        guard canEdit, model.account != nil, model.selectedBookID != nil else {
            workspace.message = "账号或账本已切换，请重新进入采购页面"
            return
        }
        let events = Array(model.snapshot.records.values)
        guard let line = PurchasePlanCompletionPolicy.preparedItem(
            item.id, buyerSyncID: buyer.id, date: day, events: events)
        else {
            workspace.message = "计划来源未能安全关联（可能已完成、缺少协作记录或采购人不匹配），请同步最新安卓计划"
            return
        }
        clearReview()
        request = PurchaseWorkspaceEditorRequest(
            original: nil, buyerSyncID: buyer.id, lines: [line])
    }

    private func shiftDate(_ by: Int) {
        date = BusinessDates.calendar.date(
            byAdding: .day, value: by, to: date) ?? date
    }

    /// All cloud writes are explicit, preflight-checked and preceded by a
    /// durable reservation. Never retry a timed-out request automatically.
    private func submitPurchase(_ draft: PurchaseWorkspaceDraft) async {
        guard let account = model.account?.username, let book = model.selectedBookID,
              draft.account.lowercased() == account.lowercased(), draft.bookID == book,
              workspace.attempt(for: draft) == nil, canEdit else { return }
        // Existing manually requested drafts enter the same durable queue.
        if workspace.save(draft, account: account, bookID: book) {
            model.requestLocalWriteSync()
        }
    }

    private func recoverPurchase(_ attempt: PurchaseCommitAttempt) async {
        guard submittingID == nil, !model.localWriteSyncBusy,
              model.account?.username.lowercased() == attempt.account.lowercased(),
              model.selectedBookID == attempt.bookID else { return }
        submittingID = attempt.id
        defer { submittingID = nil }
        do {
            if let receipt = attempt.receipt {
                await verifyCommitted(attempt.proposal, receipt: receipt,
                                      account: attempt.account, bookID: attempt.bookID)
                return
            }
            guard let receipt = try await model.findPurchaseCommit(
                attempt.proposal) else {
                workspace.message = "服务器暂未确认这笔采购，请勿重复提交；原本机记录已保留"
                return
            }
            try workspace.transition(attempt, to: .accepted,
                receipt: receipt, account: attempt.account, bookID: attempt.bookID)
            await verifyCommitted(attempt.proposal, receipt: receipt,
                                  account: attempt.account, bookID: attempt.bookID)
        } catch {
            workspace.message = error.localizedDescription
        }
    }

    private func verifyCommitted(_ proposal: PurchaseCommitProposal,
                                 receipt: PurchaseCommitReceipt,
                                 account: String, bookID: String) async {
        await model.refresh(forceFull: true)
        guard model.errorMessage == nil,
              model.account?.username.lowercased() == account.lowercased(),
              model.selectedBookID == bookID,
              PurchaseAtomicReadbackPolicy.confirmed(
                proposal, receipt: receipt,
                records: Array(model.snapshot.records.values)),
              let last = workspace.attempts[proposal.draftID] else {
            workspace.message = "服务器提交回执已保存，但尚未核对到全部订单明细；请点击“核对订单同步”"
            return
        }
        do {
            try workspace.transition(last, to: .confirmed,
                receipt: receipt, account: account, bookID: bookID)
            workspace.message = proposal.operation == "complete_plan"
                ? "采购单、商品明细及待采购计划完成状态已全部核对；安卓刷新后可查看"
                : "采购已完整同步至云端，安卓刷新后可查看"
        } catch {
            workspace.message = error.localizedDescription
        }
    }

    private func clearReview() {
        reviewedID = nil
        review = nil
    }

    private func reconcile(_ draft: PurchaseWorkspaceDraft) async {
        guard reconcilingID == nil, !model.isBusy,
              model.account?.username.lowercased() == draft.account.lowercased(),
              model.selectedBookID == draft.bookID,
              !model.isUsingCachedAuthorization else {
            workspace.message = "离线或正在同步时不能核对云端订单"
            return
        }
        let oldSynced = model.lastSyncAt
        reconcilingID = draft.id
        clearReview()
        defer { reconcilingID = nil }
        await model.refresh(forceFull: true)
        guard model.account?.username.lowercased() == draft.account.lowercased(),
              model.selectedBookID == draft.bookID,
              !model.isUsingCachedAuthorization,
              model.errorMessage == nil,
              let current = model.lastSyncAt,
              oldSynced == nil || current > oldSynced! else {
            workspace.message = "此次未成功完整同步，不能据旧缓存判断是否已上传"
            return
        }
        // A full refresh can make a referenced fruit/partner invalid. Never
        // reuse earlier cached lookup status or claim successful cloud write.
        if let attempt = workspace.attempt(for: draft),
           attempt.phase == .confirmed {
            guard let receipt = attempt.receipt else {
                workspace.message = "原始采购回执缺失；请勿重新提交，请在安卓核对原订单"
                return
            }
            let matched = PurchaseAtomicReadbackPolicy.confirmed(
                attempt.proposal, receipt: receipt,
                records: Array(model.snapshot.records.values))
            workspace.message = matched
                ? "原采购订单、商品明细及计划完成状态已与云端核对一致"
                : "原采购订单、商品明细或计划状态与云端不一致；请核对安卓修改记录，禁止重复上传"
            clearReview()
            return
        }
        let report = PurchaseCloudReconcilePolicy.inspect(
            draft, events: Array(model.snapshot.records.values))
        review = report
        reviewedID = draft.id
    }

    private func reload() {
        workspace.reload(account: model.account?.username,
                         bookID: model.selectedBookID)
    }
}

private struct PurchaseWorkspaceMetric: View {
    let title: String
    let value: String

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(.caption2).foregroundColor(.secondary)
                .lineLimit(1).minimumScaleFactor(0.8)
            Text(value).font(.headline.bold()).monospacedDigit()
                .minimumScaleFactor(0.65).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(7)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 8))
    }
}

private struct PurchaseWorkspacePlanRow: View {
    let item: PurchasePlanningRow

    var body: some View {
        HStack(alignment: .top, spacing: 5) {
            Image(systemName: item.isCompleted ?
                  "checkmark.circle.fill" : "circle")
                .foregroundColor(item.isCompleted ? .green : .secondary)
                .font(.subheadline)
            VStack(alignment: .leading, spacing: 3) {
                Text(item.name).font(.subheadline.bold())
                HStack(spacing: 4) {
                    Text(item.isCompleted ? "实际" : "计划")
                    Text(item.displayQuantity.formatted() + item.unit)
                    Text("·")
                    if let amount = item.displayAmount {
                        Text(amount.formatted(.number.precision(.fractionLength(2))))
                    } else {
                        Text("金额未核对")
                    }
                    if !item.buyerName.isEmpty {
                        Text("· " + item.buyerName)
                    }
                }
                .font(.caption).foregroundColor(.secondary)
                if !item.remark.isEmpty {
                    Text(item.remark)
                        .font(.caption2).foregroundColor(.secondary)
                }
                if let warning = item.warning {
                    Text(warning).font(.caption2).foregroundColor(.orange)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(5)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 7))
    }
}


/// Capture the exact pending item, parent, collaboration and session cursor
/// before opening the plan editor. No completed order can enter this editor.
struct TXPendingPlanEditSourceV63: Identifiable {
    let id: String
    let name: String
    let scope: String
    let date: String
    let cursor: Int64
    let planID: String
    let planVersion: Int64
    let line: TXPendingPlanLineV63

    @MainActor static func make(_ row: PurchasePlanningRow, model: LedgerViewModel, date: String) -> Self? {
        let snapshot = model.snapshot
        guard !row.isCompleted, let account = model.account?.username, let book = model.selectedBookID,
              let item = snapshot.records["purchase_plan_item|" + row.id],
              TXFundDataAdapter.number(item.payload["status"]) == 0,
              let pid = AndroidNumericIdentity.exact(item.payload["plan_id"]),
              let fid = AndroidNumericIdentity.exact(item.payload["fruit_id"]) else { return nil }
        let plans = snapshot.records.values.filter {
            $0.tableName == "purchase_plan" && AndroidNumericIdentity.exact($0.payload["id"]) == pid
        }
        let collabs = snapshot.records.values.filter {
            $0.tableName == "purchase_collaboration" && $0.payload["plan_item_sync_id"]?.text == row.id
        }
        let fruits = snapshot.records.values.filter {
            $0.tableName == "fruit" && AndroidNumericIdentity.exact($0.payload["id"]) == fid
        }
        guard plans.count == 1, let plan = plans.first, plan.payload["plan_date"]?.text == date,
              collabs.count == 1, let collab = collabs.first,
              collab.payload["purchase_order_sync_id"]?.text == "",
              fruits.count == 1, let fruit = fruits.first,
              let quantity = TXFundDataAdapter.number(item.payload["quantity"]),
              let weight = TXFundDataAdapter.number(item.payload["unit_weight_jin"]),
              let estimate = TXFundDataAdapter.number(collab.payload["estimated_amount"]),
              let unit = item.payload["unit"]?.text, !unit.isEmpty else { return nil }
        var buyer: SyncEvent?
        if TXFundDataAdapter.number(collab.payload["buyer_id"]) != 0 {
            guard let bid = AndroidNumericIdentity.exact(collab.payload["buyer_id"]) else { return nil }
            let people = snapshot.records.values.filter { $0.tableName == "partner" && AndroidNumericIdentity.exact($0.payload["id"]) == bid }
            guard people.count == 1, people.first?.payload["name"]?.text == collab.payload["buyer_name"]?.text else { return nil }
            buyer = people.first
        }
        let line = TXPendingPlanLineV63(action: "edit", item_sync_id: item.syncId, item_version: item.rowVersion,
            collaboration_sync_id: collab.syncId, collaboration_version: collab.rowVersion,
            fruit_sync_id: fruit.syncId, fruit_version: fruit.rowVersion, buyer_sync_id: buyer?.syncId, buyer_version: buyer?.rowVersion ?? 0,
            quantity: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), quantity), unit: unit,
            unit_weight_jin: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), weight),
            estimated_amount: String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), estimate), remark: row.remark)
        return .init(id: item.syncId, name: row.name, scope: account + "|" + book,
            date: date, cursor: model.currentCursor, planID: plan.syncId, planVersion: plan.rowVersion, line: line)
    }
}

private struct TXPendingPlanEditorV63: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Environment(\.dismiss) private var dismiss
    let source: TXPendingPlanEditSourceV63
    @State private var line: TXPendingPlanLineV63
    @State private var busy = false
    @State private var showDelete = false
    @State private var message = ""
    init(source: TXPendingPlanEditSourceV63) {
        self.source = source
        _line = State(initialValue: source.line)
    }
    private var buyer: Binding<String> {
        Binding(get: { line.buyer_sync_id ?? "" }, set: { value in
            line.buyer_sync_id = value.isEmpty ? nil : value
            line.buyer_version = model.snapshot.records["partner|" + value]?.rowVersion ?? 0
        })
    }
    private var fruit: Binding<String> {
        Binding(get: { line.fruit_sync_id ?? "" }, set: { value in
            line.fruit_sync_id = value
            line.fruit_version = model.snapshot.records["fruit|" + value]?.rowVersion ?? 0
        })
    }
    private var permitted: Bool {
        !busy && !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending &&
        model.cachedV33Allows("purchase_pending_v63") && source.cursor == model.currentCursor &&
        source.scope == (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "")
    }
    private func submit(delete: Bool) {
        guard permitted else { return }
        var value = line
        value.action = delete ? "delete" : "edit"
        guard value.valid else { message = "请核对数量、金额及采购人"; return }
        busy = true
        Task {
            let result = await model.v63EditPendingPlan(source, line: value)
            busy = false
            if result == "服务端提交成功，已同步核对全部变更记录" { dismiss() }
            else { message = result }
        }
    }
    var body: some View {
        NavigationView {
            Form {
                Section("待采购 · " + source.date) {
                    Picker("商品", selection: fruit) {
                        ForEach(model.snapshot.testFruits) { product in Text(product.name).tag(product.id) }
                    }
                    Picker("采购人", selection: buyer) {
                        Text("未分配").tag("")
                        ForEach(model.snapshot.testPartners) { person in Text(person.name).tag(person.id) }
                    }
                    TextField("单位", text: $line.unit)
                    TXFastAmountInput(title: "计划数量", value: $line.quantity, enabled: !busy)
                    TXFastAmountInput(title: "每件重量（斤）", value: $line.unit_weight_jin, enabled: !busy)
                    TXFastAmountInput(title: "预计总金额", value: $line.estimated_amount, enabled: !busy)
                    TextField("备注", text: $line.remark)
                    Text("只修改待采购计划，不计入实际采购或结算。").font(.caption).foregroundColor(.secondary)
                }.disabled(busy)
                Section {
                    Button("保存计划") { submit(delete: false) }.disabled(!permitted || !line.valid)
                    if model.cachedV33Allows("purchase_pending_delete_v63") {
                        Button("删除待采购", role: .destructive) { showDelete = true }.disabled(!permitted)
                    }
                    if busy { ProgressView("正在核对云端计划") }
                    if !message.isEmpty { Text(message).font(.caption).foregroundColor(.orange) }
                }
            }
            .navigationTitle("修改待采购").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() }.disabled(busy) } }
            .alert("删除该待采购商品？", isPresented: $showDelete) {
                Button("取消", role: .cancel) {}
                Button("删除", role: .destructive) { submit(delete: true) }
            } message: { Text("不删除任何已完成采购订单。") }
        }.navigationViewStyle(.stack).interactiveDismissDisabled(busy)
    }
}
