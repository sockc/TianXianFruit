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
            try store.save(item, account: account, bookID: bookID)
            reload(account: account, bookID: bookID)
            message = "已保存在本机采购录入，不影响云端采购额或结算"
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
    @State private var showPlanDetails = true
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

    private var day: String { BusinessDates.key(date) }
    private var planning: PurchasePlanningDay {
        PurchaseWorkspaceReadPolicy.materialize(
            Array(model.snapshot.records.values), date: day)
    }
    private var dailyOrders: [PurchaseOrderRow] {
        model.snapshot.purchases.filter { $0.date == day }
    }
    // Only synced purchase_order amounts: plan estimates never enter this total.
    private var syncedPurchaseAmount: String {
        guard model.lastSyncAt != nil else { return "未同步" }
        guard !dailyOrders.isEmpty else { return "无订单" }
        return money(dailyOrders.reduce(0) { $0 + $1.totalCost })
    }
    private var localDrafts: [PurchaseWorkspaceDraft] {
        workspace.drafts.filter { $0.date == day }
    }
    private var visibleDrafts: [PurchaseWorkspaceDraft] {
        localDrafts.filter { draft in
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
            VStack(alignment: .leading, spacing: 7) {
                if !inlineEntry { dateHeader }
                if model.isBusy || model.errorMessage != nil || model.isUsingCachedAuthorization || model.lastSyncAt == nil { TXCloudSyncStatusBar() }
                if inlineEntry {
                    inlineEditor
                } else {
                    metrics
                    purchaseActions
                    // Pending operations remain visible ahead of normal history.
                    if !localDrafts.isEmpty || (canEdit && !canCommitCloud) {
                        localDraftSection
                    }
                    pendingSection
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
                    dailyOrderSection
                    DisclosureGroup("采购与库存利润预估", isExpanded: $showInventoryEstimate) {
                        TXInventory096Overview(date: day, compact: true)
                    }.font(.caption)
                    // Seven distinct preceding purchase days, from actual cloud orders.
                    Divider()
                    TXRecentPurchaseDaysView(selectedDate: day)
                    if let message = workspace.message {
                        Label(message, systemImage: "info.circle")
                            .font(.caption).foregroundColor(.secondary)
                    }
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
            // Offer the cloud confirmation only AFTER the editor has closed.
            // Cancel means saved locally only; no HTTP write occurs.
            if let id = savedPurchaseToConfirmID,
               let draft = workspace.drafts.first(where: { $0.id == id }),
               canCommitCloud {
                date = BusinessDates.parse(draft.date) ?? date
                pendingCommitID = id
                showConfirm = true
            }
            savedPurchaseToConfirmID = nil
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
                        if persisted && canCommitCloud,
                           let caps = model.purchaseCommitCapabilities,
                           caps.atomic && caps.idempotency &&
                           (!item.lines.contains(where: {
                               $0.sourcePlanItemSyncID != nil
                           }) || caps.supportsCompletePlan) {
                            savedPurchaseToConfirmID = item.id
                        }
                        return persisted
                    }
                    .environmentObject(model)
            } else {
                Text("请先登录并选择账本")
            }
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
        .onAppear {
            reload()
        }
        .onChange(of: model.selectedBookID) { _ in
            initialImportSource = nil
            inlineEntry = false
            model.inlinePurchaseEditing = false
            request = nil
            savedPurchaseToConfirmID = nil
            clearReview()
            reload()
        }
        .onChange(of: model.account?.username) { _ in
            initialImportSource = nil
            inlineEntry = false
            model.inlinePurchaseEditing = false
            request = nil
            savedPurchaseToConfirmID = nil
            clearReview()
            reload()
        }
    }

    private func openInlineEditor() {
        guard canEdit, request == nil, !inlineEntry, !model.inlineLedgerEditing else { return }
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
        // The exact persisted draft is offered for confirmation only after closing.
        // No HTTP request is made until the existing confirm action is tapped.
        if let id = savedPurchaseToConfirmID,
           let draft = workspace.drafts.first(where: { $0.id == id }),
           canCommitCloud {
            date = BusinessDates.parse(draft.date) ?? date
            pendingCommitID = id
            showConfirm = true
        }
        savedPurchaseToConfirmID = nil
    }

    @ViewBuilder private var inlineEditor: some View {
        if let bookID = model.selectedBookID, let account = model.account?.username {
            PurchaseWorkspaceEditorView(original: nil, date: date, account: account,
                bookID: bookID, initialImportSource: initialImportSource,
                onClose: closeInlineEditor) { item in
                    guard inlineEntry, model.selectedBookID == bookID,
                          model.account?.username.lowercased() == account.lowercased(),
                          canEdit else {
                        workspace.message = "账号或账本已切换，草稿未保存"
                        return false
                    }
                    let persisted = workspace.save(item, account: account, bookID: bookID)
                    if persisted { date = BusinessDates.parse(item.date) ?? date }
                    if persisted && canCommitCloud,
                       let caps = model.purchaseCommitCapabilities,
                       caps.atomic && caps.idempotency &&
                       (!item.lines.contains(where: { $0.sourcePlanItemSyncID != nil }) || caps.supportsCompletePlan) {
                        savedPurchaseToConfirmID = item.id
                    }
                    return persisted
                }
                .environmentObject(model)
        } else {
            Button("取消录入", action: closeInlineEditor)
        }
    }

    private var dateHeader: some View {
        HStack(spacing: 6) {
            TXPageDateHeader(title: "采购", date: $model.workDate, allowFuture: true)
            Button {
                Task { await model.refresh() }
            } label: {
                Image(systemName: "arrow.clockwise")
            }
            .disabled(model.isBusy)
            .accessibilityLabel("同步采购")
        }
    }

    private var metrics: some View {
        HStack(spacing: 6) {
            PurchaseWorkspaceMetric(title: "计划金额", value: money(planning.plannedAmount))
            PurchaseWorkspaceMetric(title: "已采购金额", value: syncedPurchaseAmount)
                .foregroundColor(TXTheme.primary)
        }
        .accessibilityElement(children: .contain)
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
            .buttonStyle(.borderedProminent)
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
                                    order: order, bookID: model.selectedBookID ?? "")) {
                                    Label("查看关联采购单",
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
                        Task { await model.refresh(); await model.refreshAllTestWriteCapabilities() }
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

    private var dailyOrderSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("当日采购订单").font(.headline)
                Spacer()
                Text(String(dailyOrders.count) + " 单")
                    .font(.caption).foregroundColor(.secondary)
            }
            ForEach(dailyOrders) { order in
                dailyOrderCard(order)
            }
            if dailyOrders.isEmpty {
                notice("当天暂无已同步采购订单")
            }
        }
    }

    // Render the same safe cloud-detail projection inline; keep a separate
    // navigation action only for editing/recovery, not for reading quantities.
    private func dailyOrderCard(_ order: PurchaseOrderRow) -> some View {
        let detail = CloudPurchaseDetail(order: order, snapshot: model.snapshot)
        let remark = model.snapshot.records["purchase_order|" + order.id]?.payload["remark"]?.text ?? ""
        return VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 8) {
                Text(order.buyer).font(.subheadline.bold())
                Spacer()
                Text(money(order.totalCost)).font(.subheadline.bold())
                NavigationLink(destination: PurchaseCloudDetailView(
                    order: order, bookID: model.selectedBookID ?? "")) {
                    Label("订单操作", systemImage: "square.and.pencil")
                        .font(.caption).foregroundColor(TXTheme.primary)
                }.buttonStyle(.plain)
            }
            if !remark.isEmpty {
                Text(remark).font(.caption).foregroundColor(.secondary)
            }
            if !detail.items.isEmpty {
                Divider()
                HStack {
                    Text("商品").frame(maxWidth: .infinity, alignment: .leading)
                    Text("数量").frame(width: 70, alignment: .trailing)
                    Text("单价").frame(width: 55, alignment: .trailing)
                    Text("金额").frame(width: 65, alignment: .trailing)
                }.font(.caption2).foregroundColor(.secondary)
                ForEach(detail.items) { item in
                    HStack(alignment: .top, spacing: 5) {
                        Text(item.name).frame(maxWidth: .infinity, alignment: .leading)
                        Text(item.quantity.map { String(format: "%g", $0) + item.unit } ?? "—")
                            .frame(width: 70, alignment: .trailing)
                        Text(money(item.unitPrice)).frame(width: 55, alignment: .trailing)
                        Text(money(item.subtotal)).frame(width: 65, alignment: .trailing)
                    }.font(.caption).monospacedDigit()
                }
            }
            if detail.status != .matched {
                Text(detail.note).font(.caption2).foregroundColor(.orange)
            }
        }
        .padding(9)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 9))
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
        guard submittingID == nil,
              workspace.attempt(for: draft) == nil,
              let account = model.account,
              let book = model.selectedBook,
              account.username.lowercased() == draft.account.lowercased(),
              book.id == draft.bookID,
              canCommitCloud, !model.isBusy else { return }
        submittingID = draft.id
        defer { submittingID = nil }
        do {
            let oldSyncTime = model.lastSyncAt
            await model.refresh(forceFull: true)
            guard model.errorMessage == nil,
                  let newSyncTime = model.lastSyncAt,
                  oldSyncTime == nil || newSyncTime > oldSyncTime!,
                  model.selectedBookID == book.id,
                  model.account?.username == account.username,
                  !model.isUsingCachedAuthorization else {
                throw PurchaseAtomicError.scopeChanged
            }
            let events = Array(model.snapshot.records.values)
            let review = PurchaseCloudReconcilePolicy.inspect(
                draft, events: events)
            // Multiple valid orders by one buyer are normal. When completing
            // DISTINCT pending plan sources, an unrelated existing order must
            // not block their atomic CAS completion. The server still prevents
            // same-amount duplicates and all actual plan version conflicts.
            let anotherOrderIsUnrelated =
                review.status == .potentialDuplicate &&
                PurchasePlanCompletionPolicy.pendingSources(
                    draft, events: events)
            guard review.status == .absentFromLatestCloud ||
                  anotherOrderIsUnrelated else {
                workspace.message = review.message
                return
            }
            // Never reserve an immutable outbox using stale capability or
            // a capability from a previous selected book.
            await model.refreshPurchaseCommitCapabilities()
            guard let caps = model.purchaseCommitCapabilities,
                  model.selectedBookID == book.id,
                  model.account?.username == account.username,
                  !model.isUsingCachedAuthorization,
                  caps.eligible(book: book) else {
                throw PurchaseAtomicError.unsupported
            }
            let proposal = try PurchaseCommitPlanningPolicy.prepare(
                draft, account: account, book: book, records: events,
                capabilities: caps)
            guard caps.allows(book: book, proposal: proposal) else {
                throw PurchaseAtomicError.unsupported
            }
            let pending = try workspace.reserve(
                proposal, account: account.username, bookID: book.id)
            guard pending.phase == .prepared else {
                throw PurchaseAtomicError.blockedByAttempt
            }
            do {
                let receipt = try await model.commitPurchase(proposal)
                try workspace.transition(pending, to: .accepted,
                    receipt: receipt, account: account.username, bookID: book.id)
                await verifyCommitted(proposal, receipt: receipt,
                                      account: account.username, bookID: book.id)
            } catch {
                // If a write was attempted and the response is uncertain, do
                // not retry POST, do not change operation id, do not unlock.
                if let existing = workspace.attempt(for: draft),
                   existing.phase == .prepared {
                    try? workspace.transition(existing, to: .unknown,
                        account: account.username, bookID: book.id)
                }
                throw error
            }
        } catch {
            workspace.message = error.localizedDescription
        }
    }

    private func recoverPurchase(_ attempt: PurchaseCommitAttempt) async {
        guard submittingID == nil,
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
