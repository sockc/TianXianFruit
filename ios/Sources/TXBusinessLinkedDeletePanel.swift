import SwiftUI

/// Isolated test pilot; no formal ledger mutation. Exact dual-stream preview.
struct TXBusinessLinkedDeletePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let recordID: String
    let date: String
    let bookID: String
    @State private var allowedScope = ""
    @State private var target: TXBusinessLinkedDeleteTarget?
    @State private var working = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var eligible: Bool {
        model.selectedBookID == bookID && TXTestBookAccess.isCandidate(model.selectedBook, account: model.account, offline: model.isUsingCachedAuthorization) &&
            model.selectedBook?.role.uppercased() == "OWNER"
    }
    private var recordExists: Bool {
        model.selectedBookID == bookID &&
            model.snapshot.records["store_daily_record|" + recordID] != nil
    }
    private var active: Bool {
        recordExists && eligible && allowedScope == scope && !working && !model.isBusy && !model.isCustomerBusy &&
            !model.isLedgerV33Busy && !model.v33HasPending && model.errorMessage == nil
    }
    private func verify() async {
        let original = scope
        allowedScope = ""; target = nil
        guard eligible, await model.v33Capability("business_linked_delete"),
              original == scope, !Task.isCancelled else { return }
        allowedScope = original
    }
    private func preview() {
        guard active else { return }
        let original = scope
        working = true; target = nil; message = ""
        Task {
            defer { working = false }
            do {
                let value = try await model.v48LinkedDeletePreview(date: date, recordID: recordID, expectedScope: original)
                if original == scope { target = value }
            } catch { if original == scope { message = error.localizedDescription } }
        }
    }
    private func submit() {
        guard active, let target,
              target.matches(ledger: model.snapshot, customer: model.customerSnapshot, cursor: model.customerCursor, date: date) else { return }
        let original = scope
        working = true
        Task {
            let result = await model.v48SubmitLinkedDelete(target, date: date, expectedScope: original)
            working = false
            if original == scope { message = result; self.target = nil }
        }
    }
    var body: some View {
        if eligible && allowedScope == scope {
            Section("关联营业删除（测试）") {
                if recordExists {
                    Button("核对删除影响", action: preview).disabled(!active)
                } else {
                    Text("原营业已不在当前记录中，请核对上次操作。关联删除后的重新录入尚未开放。")
                        .font(.caption).foregroundColor(.secondary)
                }
                if recordExists, let target {
                    Text("清除 " + String(target.sources.count) + " 个自然日来源；保留前后两天的收款人凌晨记录。")
                        .font(.caption)
                    Button("确认关联删除", role: .destructive) { confirm = true }
                        .disabled(!active || !target.matches(ledger: model.snapshot, customer: model.customerSnapshot, cursor: model.customerCursor, date: date))
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
                Text("仅隔离测试账本；已导入实际账单或存在下游财务、库存历史时禁止操作。V49 会拒绝旧设备重新认领已删除来源。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            .alert("删除营业及其自然日来源？", isPresented: $confirm) {
                Button("确认删除", role: .destructive) { submit() }
                Button("取消", role: .cancel) {}
            } message: { Text("删除原营业，清除所属自然日来源。凌晨金额独立保留；本版暂不支持该类删除后的重新录入。") }
        } else {
            EmptyView().task(id: scope) { await verify() }
        }
    }
}
