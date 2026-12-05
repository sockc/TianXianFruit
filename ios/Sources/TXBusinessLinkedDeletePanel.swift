import SwiftUI

/// Separate test and formal lifecycle gates; exact dual-stream preview.
struct TXBusinessLinkedDeletePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let recordID: String
    let date: String
    let bookID: String
    var autoStart = false
    var onVerifiedDelete: (() -> Void)? = nil
    @State private var attemptedAutoStart = false
    @State private var allowedScope = ""
    @State private var target: TXBusinessLinkedDeleteTarget?
    @State private var working = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var formal: Bool { model.selectedBook?.name.hasPrefix("iOS_TEST_") != true }
    private var feature: String { model.linkedLifecycleFeature("business_linked_delete") }
    private var eligible: Bool {
        model.selectedBookID == bookID && model.v34LocalCandidate && model.cachedV33Allows(feature) &&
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
        guard eligible, await model.v33Capability(feature),
              original == scope, !Task.isCancelled else { return }
        allowedScope = original
        if autoStart && !attemptedAutoStart && active {
            attemptedAutoStart = true
            preview()
        }
    }
    private func preview() {
        guard active else { return }
        let original = scope
        working = true; target = nil; message = ""
        Task {
            defer { working = false }
            do {
                let value = try await model.v48LinkedDeletePreview(date: date, recordID: recordID, expectedScope: original)
                if original == scope {
                    target = value
                    if autoStart && value.matches(ledger: model.snapshot, customer: model.customerSnapshot,
                        cursor: model.customerCursor, date: date) { confirm = true }
                }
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
            if original == scope {
                message = result; self.target = nil
                let key = "store_daily_record|" + target.record_sync_id
                if result == TXHistorySaveOutcome.verifiedServerMessage,
                   !model.v33HasPending, model.snapshot.records[key] == nil,
                   model.snapshot.versions[key] == target.expected_row_version + 1,
                   target.sourceMatches(model.customerSnapshot, date: date, cleared: true) {
                    onVerifiedDelete?()
                }
            }
        }
    }
    var body: some View {
        if eligible && allowedScope == scope {
            Section(formal ? "删除营业" : "关联营业删除（测试）") {
                if recordExists {
                    Button("核对删除影响", action: preview).disabled(!active)
                } else {
                    Text("原营业已不在当前记录中，请核对上次操作。可在营业页查询可重新录入的记录。")
                        .font(.caption).foregroundColor(.secondary)
                }
                if recordExists, let target {
                    Text("清除 " + String(target.sources.count) + " 个自然日来源；保留前后两天的收款人凌晨记录。")
                        .font(.caption)
                    Button("确认关联删除", role: .destructive) { confirm = true }
                        .disabled(!active || !target.matches(ledger: model.snapshot, customer: model.customerSnapshot, cursor: model.customerCursor, date: date))
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
                Text("已导入实际账单或存在下游财务、库存历史时禁止操作。独立凌晨收款保留，旧设备不能重新认领已删除来源。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            .alert("删除营业及其自然日来源？", isPresented: $confirm) {
                Button("确认删除", role: .destructive) { submit() }
                Button("取消", role: .cancel) {}
            } message: { Text("删除原营业，清除所属自然日来源。凌晨金额独立保留；可在营业页查询原记录重新录入。") }
        } else {
            EmptyView().task(id: scope + "|" + String(model.permissionRevision)) { await verify() }
        }
    }
}
