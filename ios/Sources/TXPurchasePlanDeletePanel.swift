import SwiftUI

/// Explicitly revert completed plan items only when the isolated server approves every dependency.
struct TXPurchasePlanDeletePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let bookID: String
    var autoStart = false
    @State private var attemptedAutoStart = false
    @State private var target: TXPurchasePlanDeleteTarget?
    @State private var authorizedKey = ""
    @State private var message = ""
    @State private var confirm = false
    @State private var working = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + order.id + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) + "|" + String(model.permissionRevision) }
    private var eligible: Bool {
        model.selectedBookID == bookID && model.cachedV33Allows("purchase_plan_delete") &&
            model.snapshot.records.values.contains { $0.tableName == "purchase_activity" &&
                $0.payload["order_sync_id"]?.text == order.id && $0.payload["purchase_type"]?.text == "PLANNED" }
    }
    private var canRequest: Bool {
        eligible && !working && !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending && model.errorMessage == nil
    }
    private var active: Bool {
        canRequest && authorizedKey == key && target?.matches(model.snapshot) == true
    }
    private func load() async {
        let initialKey = key, original = scope
        authorizedKey = ""; target = nil; confirm = false
        guard canRequest, key == initialKey, !Task.isCancelled else { return }
        working = true
        defer { working = false }
        do {
            let result = try await model.v47PurchasePlanDeletePreview(date: order.date, orderID: order.id, expectedScope: original)
            guard key == initialKey, !Task.isCancelled else { return }
            target = result; authorizedKey = initialKey; confirm = true
        } catch { if key == initialKey && !Task.isCancelled { message = error.localizedDescription } }
    }
    private func submit() {
        guard active, let target else { return }
        let original = scope
        working = true
        Task {
            let result = await model.v47SubmitPurchasePlanDelete(target, date: order.date, expectedScope: original)
            working = false
            if original == scope { message = result; self.target = nil; authorizedKey = ""; confirm = false }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if eligible {
                Button(role: .destructive) { Task { await load() } } label: {
                    Label("删除订单并恢复待采购", systemImage: "trash").frame(maxWidth: .infinity)
                }.buttonStyle(.bordered).disabled(!canRequest)
                Text("删除订单后恢复关联待采购项目，保留原预计金额及分配。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            if model.selectedBookID == bookID && !message.isEmpty {
                Text(message).font(.caption).foregroundColor(.secondary)
            }
        }
        .task(id: key) {
            if autoStart && !attemptedAutoStart && canRequest {
                attemptedAutoStart = true
                await load()
            }
        }
        .onChange(of: key) { _ in target = nil; authorizedKey = ""; confirm = false }
        .onChange(of: scope) { _ in message = ""; confirm = false }
        .alert("删除采购订单并恢复计划？", isPresented: $confirm) {
            Button("确认删除", role: .destructive) { submit() }
            Button("取消", role: .cancel) {}
        } message: {
            Text("整单及明细将删除，恢复 " + String(target?.versions.filter { $0.table_name == "purchase_plan_item" }.count ?? 0) + " 项待采购；其他计划及实际盘点保留。" + (model.cachedPurchaseFinanceV64("purchase_plan_delete") ? " 受影响的未转账分配和日结方案将失效；真实转账不改动。" : " 不修改结算记录。"))
        }
    }
}
