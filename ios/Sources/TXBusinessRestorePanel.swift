import SwiftUI

/// Explicit, separately authorized recovery of V44 tombstones. Never calls the normal create endpoint.
struct TXBusinessRestorePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    @State private var rows: [TXBusinessRestoreCandidate] = []
    @State private var selection: TXBusinessRestoreCandidate?
    @State private var message = ""
    @State private var working = false
    @State private var authorizedKey = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + date + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) }
    private var candidateBook: Bool {
        TXTestBookAccess.isCandidate(model.selectedBook, account: model.account, offline: model.isUsingCachedAuthorization) &&
            model.selectedBook?.role.uppercased() == "OWNER"
    }
    private var active: Bool {
        candidateBook && authorizedKey == key && !model.isBusy && !model.isLedgerV33Busy &&
            !model.v33HasPending && model.errorMessage == nil && !working
    }
    private func load() async {
        let initialKey = key, initialScope = scope
        authorizedKey = ""; rows = []; selection = nil
        guard candidateBook, model.lastSyncAt != nil,
              await model.v33Capability("business_restore"), key == initialKey, !Task.isCancelled else { return }
        do {
            let result = try await model.v45RestoreCandidates(date: date, expectedScope: initialScope)
            guard key == initialKey, !Task.isCancelled else { return }
            rows = result; authorizedKey = initialKey
        } catch {
            if initialKey == key && !Task.isCancelled { message = error.localizedDescription }
        }
    }
    private func restore(_ item: TXBusinessRestoreCandidate) {
        guard active else { return }
        let original = scope, selectedDate = date
        working = true
        Task {
            let result = await model.v45SubmitRestore(item.target, date: selectedDate, expectedScope: original)
            working = false
            guard scope == original, date == selectedDate else { return }
            message = result
            await load()
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            if candidateBook && authorizedKey == key && !rows.isEmpty {
                Text("已删除营业（测试）").font(.subheadline.bold())
                ForEach(rows) { item in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(item.store_name).font(.subheadline)
                            Text("原营业额 " + item.revenue + " · 利润 " + item.profit)
                                .font(.caption2).foregroundColor(.secondary)
                        }
                        Spacer()
                        Button("恢复") { selection = item }.buttonStyle(.bordered).disabled(!active)
                    }
                }
            }
            if candidateBook && model.v33HasPending {
                Button("核对上次管理／历史操作") {
                    let original = scope
                    Task { let result = await model.v33Recover(); if original == scope { message = result; await load() } }
                }.font(.caption).disabled(model.isBusy || model.isLedgerV33Busy || working)
            }
            if candidateBook && !message.isEmpty { Text(message).font(.caption2).foregroundColor(.secondary) }
        }
        .task(id: key) { await load() }
        .onChange(of: scope) { _ in message = ""; selection = nil }
        .onChange(of: date) { _ in message = ""; selection = nil }
        .alert("恢复原营业记录？", isPresented: Binding(get: { selection != nil }, set: { if !$0 { selection = nil } }), presenting: selection) { item in
            Button("确认恢复") { selection = nil; restore(item) }
            Button("取消", role: .cancel) { selection = nil }
        } message: { item in
            Text(date + " · " + item.store_name + "。恢复原记录，不新建重复营业；恢复后可重新修改。")
        }
    }
}
