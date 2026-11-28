import SwiftUI

/// Explicitly revert completed plan items only when the isolated server approves every dependency.
struct TXPurchasePlanDeletePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let bookID: String
    @State private var target: TXPurchasePlanDeleteTarget?
    @State private var authorizedKey = ""
    @State private var message = ""
    @State private var confirm = false
    @State private var working = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + order.id + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) }
    private var eligible: Bool {
        model.selectedBookID == bookID && TXTestBookAccess.isCandidate(model.selectedBook, account: model.account, offline: model.isUsingCachedAuthorization) &&
            model.selectedBook?.role.uppercased() == "OWNER" &&
            model.snapshot.records.values.contains { $0.tableName == "purchase_activity" &&
                $0.payload["order_sync_id"]?.text == order.id && $0.payload["purchase_type"]?.text == "PLANNED" }
    }
    private var active: Bool {
        eligible && authorizedKey == key && target?.matches(model.snapshot) == true &&
            !working && !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending && model.errorMessage == nil
    }
    private func load() async {
        let initialKey = key, original = scope
        authorizedKey = ""; target = nil; confirm = false
        guard eligible, await model.v33Capability("purchase_plan_delete"), key == initialKey, !Task.isCancelled else { return }
        do {
            let result = try await model.v47PurchasePlanDeletePreview(date: order.date, orderID: order.id, expectedScope: original)
            guard key == initialKey, !Task.isCancelled else { return }
            target = result; authorizedKey = initialKey
        } catch { if key == initialKey && !Task.isCancelled { message = error.localizedDescription } }
    }
    private func submit() {
        guard active, let target else { return }
        let original = scope
        working = true
        Task {
            let result = await model.v47SubmitPurchasePlanDelete(target, date: order.date, expectedScope: original)
            working = false
            if original == scope { message = result; await load() }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if eligible, authorizedKey == key, let target {
                Button(role: .destructive) { confirm = true } label: {
                    Label("删除订单并恢复待采购", systemImage: "trash").frame(maxWidth: .infinity)
                }.buttonStyle(.bordered).disabled(!active)
                Text("将恢复 " + String(target.versions.filter { $0.table_name == "purchase_plan_item" }.count) + " 项采购计划；清除实购金额与完成状态，保留原预计金额及分配。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            if model.selectedBookID == bookID && !message.isEmpty {
                Text(message).font(.caption).foregroundColor(.secondary)
            }
        }
        .task(id: key) { await load() }
        .onChange(of: scope) { _ in message = ""; confirm = false }
        .alert("删除采购订单并恢复计划？", isPresented: $confirm) {
            Button("确认删除", role: .destructive) { submit() }
            Button("取消", role: .cancel) {}
        } message: {
            Text("仅独立测试账本。整单及明细将删除，相关计划恢复待采购，其他计划保留；不修改库存快照或结算记录。")
        }
    }
}
