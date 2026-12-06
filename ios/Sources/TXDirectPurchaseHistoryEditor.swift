import SwiftUI

enum TXHistorySaveOutcome {
    static let verifiedServerMessage = "服务端提交成功，已同步核对全部变更记录"
    static func canClose(_ message: String) -> Bool {
        message == TXLedgerV33Proposal.localSavedMessage || message == verifiedServerMessage
    }
}

enum TXDirectPurchaseRoute {
    enum Kind: Equatable { case temporary, planned }
    enum Editor: Equatable { case history, items, planned }
    static func classify(_ types: [String]) -> Kind? {
        guard types.count == 1 else { return nil }
        switch types[0] {
        case "TEMPORARY": return .temporary
        case "PLANNED": return .planned
        default: return nil
        }
    }
    static func kind(orderID: String, snapshot: ReadOnlySnapshot) -> Kind? {
        let activities = snapshot.records.values.filter {
            $0.tableName == "purchase_activity" && !$0.isDeletion &&
            $0.payload["order_sync_id"]?.text == orderID
        }
        return classify(activities.map { $0.payload["purchase_type"]?.text ?? "" })
    }
    // Prefer a simple amount/quantity edit only if the known local evidence
    // has no downstream dependency, or the existing finance-proof path is
    // authorized. This is UI routing, not authorization to write.
    static func preferSimpleHistory(date: String, snapshot: ReadOnlySnapshot, financeProofAllowed: Bool) -> Bool {
        if financeProofAllowed { return true }
        let linkedTables: Set<String> = ["inventory_snapshot", "store_daily_record", "profit_distribution",
            "daily_cash_settlement", "settlement_partner", "settlement_transfer"]
        return !snapshot.records.values.contains { row in
            guard !row.isDeletion, linkedTables.contains(row.tableName) else { return false }
            guard let day = row.payload["date"]?.text, !day.isEmpty else { return true }
            return day >= date
        }
    }
    static func editor(kind: Kind?, history: Bool, items: Bool, plan: Bool,
                       preferHistory: Bool = false) -> Editor? {
        switch kind {
        case .temporary:
            if preferHistory && history { return .history }
            return items ? .items : (history ? .history : nil)
        case .planned: return plan ? .planned : nil
        case nil: return nil
        }
    }
}

struct TXDirectPurchaseDeletion {
    enum Value {
        case temporary(TXPurchaseHistoryTarget)
        case planned(TXPurchasePlanDeleteTarget)
    }
    let account: String
    let bookID: String
    let version: Int64
    let value: Value
    var title: String {
        switch value {
        case .temporary: return "确认删除整单及全部商品？"
        case .planned: return "删除采购订单并恢复待采购？"
        }
    }
    var warning: String {
        switch value {
        case .temporary: return "只删除本单；受影响的未转账方案可能需重新结算。"
        case .planned(let target):
            return "恢复 " + String(target.versions.filter { $0.table_name == "purchase_plan_item" }.count) + " 项待采购；保留原计划预计金额。"
        }
    }
    func matches(orderID: String, date: String, snapshot: ReadOnlySnapshot) -> Bool {
        guard let parent = snapshot.records["purchase_order|" + orderID],
              parent.rowVersion == version, parent.payload["date"]?.text == date else { return false }
        switch value {
        case .temporary(let target):
            guard TXDirectPurchaseRoute.kind(orderID: orderID, snapshot: snapshot) == .temporary,
                  let row = PurchaseOrderRow(parent),
                  let current = TXPurchaseHistoryEditor.target(order: row, snapshot: snapshot) else { return false }
            return target.order_sync_id == orderID &&
                target.expected_row_version == current.expected_row_version &&
                target.activity_sync_id == current.activity_sync_id &&
                target.activity_row_version == current.activity_row_version &&
                target.lines.map(\.sync_id) == current.lines.map(\.sync_id) &&
                target.lines.map(\.expected_row_version) == current.lines.map(\.expected_row_version)
        case .planned(let target):
            return TXDirectPurchaseRoute.kind(orderID: orderID, snapshot: snapshot) == .planned &&
                target.order_sync_id == orderID && target.matches(snapshot)
        }
    }
}

/// The history card presents this view, never PurchaseCloudDetailView followed
/// by a second modal. The existing guarded editors and submit APIs are reused.
struct TXDirectPurchaseHistoryEditor: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let request: TXPurchaseHistoryRequest
    let onClose: () -> Void
    private enum Selection {
        case history(TXPurchaseHistoryTarget)
        case items(TXPurchaseItemsTarget, Bool)
        case planned(TXPurchasePlanEditTarget)
    }
    @State private var selection: Selection?
    @State private var loading = true
    @State private var saving = false
    @State private var message = ""
    @State private var alternate: TXDirectPurchaseRoute.Editor?
    @State private var confirmSwitch = false
    private var scope: String { request.account + "|" + request.bookID }
    private var sameScope: Bool {
        request.matches(account: model.account?.username, bookID: model.selectedBookID)
    }
    private var ready: Bool {
        sameScope && TXBasicDirectoryPolicy.canEdit(
            scope: scope, authorizedScope: scope, localCandidate: model.v34LocalCandidate,
            synced: model.lastSyncAt != nil, cached: model.isUsingCachedAuthorization,
            syncFailed: model.errorMessage != nil, busy: model.isBusy || model.isLedgerV33Busy || model.inlineLedgerEditing,
            pending: model.v33HasPending)
    }
    private var current: PurchaseOrderRow? {
        guard sameScope, let row = model.snapshot.records["purchase_order|" + order.id],
              let value = PurchaseOrderRow(row), value.date == order.date else { return nil }
        return value
    }
    private func load(preferred: TXDirectPurchaseRoute.Editor? = nil) async {
        guard !saving else { return }
        loading = true; message = ""; selection = nil; alternate = nil
        defer { loading = false }
        guard ready, let current, let kind = TXDirectPurchaseRoute.kind(orderID: order.id, snapshot: model.snapshot),
              let row = model.snapshot.records["purchase_order|" + order.id] else {
            message = "此采购记录暂不可修改，请核对同步、权限及原操作。"; return
        }
        let originalVersion = row.rowVersion
        let formal = model.selectedBook?.name.hasPrefix("iOS_TEST_") != true
        let independent = !formal && model.cachedV33Allows("purchase_items")
        let stock = formal ? model.cachedV33Allows("purchase_items_v62") : model.cachedV33Allows("purchase_inventory_items")
        let items = TXPurchaseItemsTarget.from(order: current, snapshot: model.snapshot)
        let history = TXPurchaseHistoryEditor.target(order: current, snapshot: model.snapshot)
        let historyAllowed = model.cachedV33Allows("purchase_history") && history != nil
        let itemsAllowed = (independent || stock) && items != nil
        let defaultRoute = TXDirectPurchaseRoute.editor(kind: kind, history: historyAllowed,
            items: itemsAllowed, plan: model.cachedV33Allows("purchase_plan_edit"),
            preferHistory: TXDirectPurchaseRoute.preferSimpleHistory(date: order.date, snapshot: model.snapshot,
                financeProofAllowed: model.cachedPurchaseFinanceV64("purchase_history")))
        let route: TXDirectPurchaseRoute.Editor?
        if kind == .temporary, preferred == .history, historyAllowed { route = .history }
        else if kind == .temporary, preferred == .items, itemsAllowed { route = .items }
        else { route = defaultRoute }
        if kind == .temporary && historyAllowed && itemsAllowed {
            alternate = route == .items ? .history : .items
        }
        switch route {
        case .history:
            if let history { selection = .history(history) }
        case .items:
            if let items { selection = .items(items, formal || !independent) }
        case .planned:
            do {
                let target = try await model.v51PlanEditPreview(date: order.date, orderID: order.id, expectedScope: scope)
                guard !Task.isCancelled, ready,
                      model.snapshot.records["purchase_order|" + order.id]?.rowVersion == originalVersion,
                      target.matches(model.snapshot) else { throw TXSettlementAtomicError.stale }
                selection = .planned(target)
            } catch { if sameScope && !Task.isCancelled { message = error.localizedDescription } }
        case nil: break
        }
        if case nil = selection, message.isEmpty { message = "原采购记录没有可用的编辑权限或明细无法核对。" }
    }
    private func submit(_ action: @escaping () async -> String) {
        guard !saving, ready else { message = "记录或权限已变化，请重新核对"; return }
        saving = true; message = ""
        Task {
            let result = await action()
            saving = false
            guard sameScope else { return }
            if TXHistorySaveOutcome.canClose(result) { onClose() }
            else {
                // Leave the actual returned result visible. Never report a
                // network/protected finance operation as saved prematurely.
                message = result
                if model.v33HasPending || current == nil { selection = nil }
            }
        }
    }
    var body: some View {
        VStack(spacing: 0) {
            if let alternate, let _ = selection {
                HStack {
                    Spacer()
                    Button(alternate == .history ? "修改采购人／原明细" : "增减或更换商品") {
                        confirmSwitch = true
                    }.font(.subheadline).disabled(saving || !ready)
                }.padding(.horizontal, 12).padding(.top, 8)
            }
            if let selection {
                switch selection {
                case .history(let target):
                    TXPurchaseHistoryEditor(target: target, orderDate: order.date, scope: scope, snapshot: model.snapshot,
                        allowDelete: false, financeLinked: model.cachedPurchaseFinanceV64("purchase_history"), directSave: true) { value, original in
                        guard original == scope else { return }
                        submit { await model.v43SubmitPurchaseHistory(value, date: order.date, expectedScope: original) }
                    }
                case .items(let target, let stock):
                    TXPurchaseItemsForm(target: target, snapshot: model.snapshot, preservingStock: stock,
                        financeLinked: model.cachedPurchaseFinanceV64("purchase_items_v62"), directSave: true) { value in
                        submit { await model.v52SubmitPurchaseItems(value, date: order.date, expectedScope: scope, preservingStock: stock) }
                    }
                case .planned(let target):
                    TXPurchasePlanEditForm(target: target, snapshot: model.snapshot,
                        financeLinked: model.cachedPurchaseFinanceV64("purchase_plan_edit"), directSave: true) { value in
                        submit { await model.v51SubmitPlanEdit(value, date: order.date, expectedScope: scope) }
                    }
                }
            } else {
                NavigationView {
                    VStack(spacing: 12) {
                        if loading { ProgressView("核对原采购记录") }
                        else {
                            Text(message.isEmpty ? "当前采购不可修改" : message).font(.subheadline)
                            if model.v33HasPending {
                                Button("核对原操作") { submitRecovery() }
                            }
                            if let current {
                                NavigationLink("查看采购明细及其他操作",
                                    destination: PurchaseCloudDetailView(order: current, bookID: request.bookID))
                            }
                            Button("重新核对") { Task { await load() } }.disabled(saving)
                        }
                    }.padding()
                    .navigationTitle("采购记录")
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭", action: onClose) } }
                }.navigationViewStyle(.stack)
            }
            if saving { ProgressView().padding(8) }
            if let _ = selection, !message.isEmpty {
                Text(message).font(.caption).padding(8)
            }
        }
        .disabled(saving)
        .interactiveDismissDisabled(saving)
        .confirmationDialog("切换采购修改方式？", isPresented: $confirmSwitch, titleVisibility: .visible) {
            Button("切换并放弃本页未保存修改", role: .destructive) {
                if let alternate { Task { await load(preferred: alternate) } }
            }
            Button("继续编辑", role: .cancel) {}
        } message: {
            Text("采购人更改和商品增减使用不同的原子事务。请先保存当前修改，再修改另一项。")
        }
        .task { await load() }
        .onChange(of: sameScope) { valid in if !valid { onClose() } }
    }
    private func submitRecovery() {
        guard sameScope, !saving else { return }
        saving = true
        Task {
            let result = await model.v33Recover()
            saving = false
            if sameScope { message = result }
        }
    }
}
