import Foundation
import SwiftUI

/// Read-only cloud detail for every ledger. Only an isolated test book can
/// enter the existing guarded business-correction workflow.
enum BusinessCorrectionEntryPolicy {
    static func allowed(book: CloudBook?, record: SyncEvent?,
                        events: [SyncEvent], cachedAuthorization: Bool) -> Bool {
        guard book?.name.hasPrefix("iOS_TEST_") == true else { return false }
        return historyBillEligible(book:book,record:record,events:events,cachedAuthorization:cachedAuthorization)
    }

    // Structural eligibility only. V4 submission still requires fresh server capability.
    static func historyBillEligible(book: CloudBook?, record: SyncEvent?,
                                    events: [SyncEvent], cachedAuthorization: Bool) -> Bool {
        guard let book, let record,
              book.isAvailable,
              ["OWNER", "EDITOR"].contains(book.role.uppercased()),
              !cachedAuthorization,
              record.tableName == "store_daily_record", !record.isDeletion,
              record.rowVersion > 0,
              let day = record.payload["date"]?.text,
              let storeID = record.payload["store_sync_id"]?.text,
              !day.isEmpty, !storeID.isEmpty,
              record.syncId == BusinessUploadPolicy.androidSyncID(
                  date: day, storeSyncID: storeID),
              let details = record.payload["receipt_splits_json"]?.text,
              !details.isEmpty,
              !TestBusinessSplitInput.from(record).isEmpty,
              !TestBusinessEditPolicy.hasDerivedSettlement(
                  date: day, events: events)
        else { return false }
        return true
    }
}

struct BusinessCloudDetailView: View {
    @EnvironmentObject private var model: LedgerViewModel

    let recordSyncID: String
    let bookID: String
    @State private var historyScope = ""
    @State private var historyMessage = ""
    @State private var historySelection: TXBusinessHistoryTarget?
    @State private var linkedDate: String?
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var historyKey: String { scope + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) }
    private var historyAllowed: Bool {
        model.selectedBookID == bookID && TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: historyScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private func verifyHistory() async {
        let original = scope
        historyScope = ""
        let allowed = await model.v33Capability("business_history")
        if scope == original && !Task.isCancelled { historyScope = allowed ? original : "" }
    }
    private var record: SyncEvent? {
        guard model.selectedBookID == bookID else { return nil }
        return model.snapshot.records["store_daily_record|" + recordSyncID]
    }

    private var canEdit: Bool {
        BusinessCorrectionEntryPolicy.allowed(
            book: model.selectedBook, record: record,
            events: Array(model.snapshot.records.values),
            cachedAuthorization: model.isUsingCachedAuthorization)
    }

    private var canReviewHistoryBill: Bool {
        BusinessCorrectionEntryPolicy.historyBillEligible(
            book:model.selectedBook,record:record,events:Array(model.snapshot.records.values),
            cachedAuthorization:model.isUsingCachedAuthorization)
    }

    private func amount(_ key: String) -> String {
        let value = record?.payload[key]?.decimal ?? 0
        return value.formatted(.number.precision(.fractionLength(2)))
    }

    /// Compatible with iOS 15 and the iPhone X deployment target.
    private func detailLine(_ label: String, value: String) -> some View {
        HStack {
            Text(label).foregroundColor(.secondary)
            Spacer(minLength: 8)
            Text(value).multilineTextAlignment(.trailing)
        }
        .font(.subheadline)
    }

    @State private var showRecordActions = false
    @State private var showTechnicalDetails = false

    var body: some View {
        Form {
            if let record {
                Section(header: Text("云端营业记录")) {
                    detailLine("营业日期", value: record.payload["date"]?.text ?? "")
                    detailLine("营业位置", value: record.payload["store_name"]?.text ?? "未命名")
                    detailLine("营业额", value: amount("revenue"))
                    detailLine("已保存利润", value: amount("profit"))
                }

                Section(header: Text("收款与成本")) {
                    detailLine("微信", value: amount("wechat_income"))
                    detailLine("支付宝", value: amount("alipay_income"))
                    detailLine("现金", value: amount("cash_income"))
                    detailLine("支出", value: amount("expense"))
                    detailLine("开摊库存估值", value: amount("opening_stock_value"))
                    detailLine("收摊库存估值", value: amount("stock_left_value"))
                    detailLine("实际开摊", value: record.payload["actual_start_time"]?.text ?? "")
                    detailLine("实际收摊", value: record.payload["actual_end_time"]?.text ?? "")
                }

                Section(header: Text("按收款人分配")) {
                    let splits = TestBusinessSplitInput.from(record)
                    if splits.isEmpty {
                        Text("未取得完整收款人明细；金额仍按云端原样显示，禁止在 iOS 猜测归属。")
                            .font(.caption).foregroundColor(.orange)
                    } else {
                        ForEach(splits) { row in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(row.partnerName).font(.subheadline.bold())
                                Text("微信 \(row.wechat) · 支付宝 \(row.alipay) · 现金 \(row.cash)")
                                    .font(.caption).foregroundColor(.secondary)
                            }
                        }
                    }
                }

                Section {
                    Button { showRecordActions.toggle() } label: {
                        HStack {
                            Label("营业记录操作", systemImage: "square.and.pencil")
                            Spacer()
                            Image(systemName: showRecordActions ? "chevron.up" : "chevron.down")
                        }.frame(minHeight: 38)
                    }
                    DisclosureGroup("同步与记录信息", isExpanded: $showTechnicalDetails) {
                        detailLine("云端记录版本", value: String(record.rowVersion))
                    }.font(.caption)
                }
                if showRecordActions {
                if canReviewHistoryBill || model.selectedBook?.name.hasPrefix("iOS_TEST_") == true {
                    Section(header: Text("账单补录")) {
                        NavigationLink(destination: TXHistoryBillPreview(recordSyncID: recordSyncID, bookID: bookID)) {
                            Label("已有营业账单补录 / 原操作核对", systemImage: "doc.text.magnifyingglass")
                        }
                        Text("需有可靠自然日及凌晨来源；正式账本须服务器独立授权，原操作可只读核对。")
                            .font(.caption2).foregroundColor(.secondary)
                    }
                }

                if let date = record.payload["date"]?.text {
                    TXBusinessMetadataPanel(recordID: recordSyncID, date: date, bookID: bookID)
                }
                Section(header: Text("营业记录更正")) {
                    if historyAllowed, let target = TXBusinessHistoryEditor.target(record, snapshot: model.snapshot) {
                        Button("修改／删除营业") { historySelection = target }
                        Text("独立测试营业：原收款人不变；关联凌晨、客流或财务数据时不开放。")
                            .font(.caption2).foregroundColor(.secondary)
                    } else if canEdit {
                        NavigationLink(destination: TestBusinessEditView(
                            focusRecordSyncID: recordSyncID)) {
                            Label("更正此笔营业", systemImage: "pencil.line")
                        }
                        Text("保持日期、位置、收款人身份及凌晨收款规则不变。提交前复核云端版本；已有利润分配或结算记录时禁止更正。")
                            .font(.caption2).foregroundColor(.secondary)
                    } else {
                        Label("此记录保持只读", systemImage: "lock.shield")
                            .foregroundColor(.secondary)
                        Text(model.selectedBook?.name.hasPrefix("iOS_TEST_") == true
                             ? "无完整收款明细、已有结算记录、离线授权或记录身份不符合要求时，不开放更正。"
                             : "正式账本普通手工更正尚未开放；账单补录须单独授权，不改变当日结算。")
                            .font(.caption).foregroundColor(.secondary)
                    }
                }
                }
            } else {
                Section {
                    Text("云端营业记录已变化、被删除或账本已切换，请刷新营业历史。")
                        .foregroundColor(.orange)
                }
            }
            if model.selectedBookID == bookID {
                if showRecordActions, let date = linkedDate ?? record?.payload["date"]?.text {
                    TXBusinessLinkedDeletePanel(recordID: recordSyncID, date: date, bookID: bookID)
                }
                if model.v33HasPending {
                    Button("核对上次操作") { Task { historyMessage = await model.v33Recover(); await verifyHistory() } }
                        .disabled(model.isBusy || model.isLedgerV33Busy)
                }
                if !historyMessage.isEmpty { Text(historyMessage).font(.caption).foregroundColor(.secondary) }
            }
        }
        .navigationTitle("营业明细")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: historyKey) {
            if let date = record?.payload["date"]?.text { linkedDate = date }
            await verifyHistory()
        }
        .onChange(of: scope) { _ in historySelection = nil; historyScope = ""; historyMessage = ""; showRecordActions = false; showTechnicalDetails = false }
        .sheet(isPresented: Binding(get: { historySelection != nil }, set: { if !$0 { historySelection = nil } })) {
            if let target = historySelection, let date = record?.payload["date"]?.text {
                TXBusinessHistoryEditor(target: target, date: date, scope: scope, snapshot: model.snapshot) { value, original in
                    historySelection = nil
                    guard historyAllowed, original == scope else { return }
                    Task {
                        let result = await model.v44SubmitBusinessHistory(value, date: date, expectedScope: original)
                        if original == scope { historyMessage = result; await verifyHistory() }
                    }
                }
            }
        }
    }
}

private struct TXBusinessHistoryEditor: View {
    @Environment(\.dismiss) private var dismiss
    let original: TXBusinessHistoryTarget
    let date: String
    let scope: String
    let snapshot: ReadOnlySnapshot
    let onSave: (TXBusinessHistoryTarget,String) -> Void
    @State private var input: TXBusinessHistoryTarget
    @State private var confirm = false
    @State private var deleting = false

    init(target: TXBusinessHistoryTarget, date: String, scope: String, snapshot: ReadOnlySnapshot,
         onSave: @escaping (TXBusinessHistoryTarget,String) -> Void) {
        original = target; self.date = date; self.scope = scope; self.snapshot = snapshot
        self.onSave = onSave; _input = State(initialValue: target)
    }
    static func target(_ record: SyncEvent, snapshot: ReadOnlySnapshot) -> TXBusinessHistoryTarget? {
        let people = snapshot.records.values.filter { $0.tableName == "partner" }
        let splits = TestBusinessSplitInput.from(record)
        let collectors = splits.compactMap { split -> TXBusinessHistoryCollector? in
            let matches = people.filter { AndroidNumericIdentity.exact($0.payload["id"]) == split.partnerID }
            guard matches.count == 1, let person = matches.first,
                  person.payload["name"]?.text == split.partnerName,
                  TXFundDataAdapter.number(person.payload["enabled"]) == 1 else { return nil }
            return TXBusinessHistoryCollector(partner_sync_id: person.syncId, wechat: split.wechat,
                alipay: split.alipay, cash: split.cash)
        }
        func money(_ key: String) -> String? {
            guard let n = TXFundDataAdapter.number(record.payload[key]), n.isFinite, n >= 0,
                  n <= 1000000, abs(n*100-(n*100).rounded()) < 0.0001 else { return nil }
            return String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), n)
        }
        guard collectors.count == splits.count, let expense = money("expense"),
              let opening = money("opening_stock_value"), let closing = money("stock_left_value"),
              money("purchase_cost").flatMap({ Double($0) }) == 0 else { return nil }
        let t = TXBusinessHistoryTarget(record_sync_id: record.syncId, expected_row_version: record.rowVersion,
            action: "edit", collectors: collectors, expense: expense, opening: opening, closing: closing,
            start: record.payload["actual_start_time"]?.text ?? "", end: record.payload["actual_end_time"]?.text ?? "")
        return t.valid ? t : nil
    }
    private func amount(_ title: String, value: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption2).foregroundColor(.secondary)
            TXFastNumericField(text: value, label: title).frame(height: 32)
        }
    }
    private var canSave: Bool {
        input.valid && (TXPurchaseHistoryLine.decimal(original.expense, places: 2) != 0 ||
            TXPurchaseHistoryLine.decimal(input.expense, places: 2) == 0)
    }
    var body: some View {
        NavigationView {
            Form {
                Section(date) {
                    HStack {
                        Text("实际营业时间")
                        TextField("开始", text: $input.start).keyboardType(.numbersAndPunctuation)
                        TextField("结束", text: $input.end).keyboardType(.numbersAndPunctuation)
                    }
                }
                ForEach($input.collectors) { $c in
                    Section(snapshot.records["partner|" + c.id]?.payload["name"]?.text ?? "收款人") {
                        HStack(spacing: 6) {
                            amount("微信", value: $c.wechat)
                            amount("支付宝", value: $c.alipay)
                            amount("现金", value: $c.cash)
                        }
                    }
                }
                Section {
                    HStack(spacing: 6) {
                        amount("日常开销", value: $input.expense)
                        amount("开摊估值", value: $input.opening)
                        amount("收摊估值", value: $input.closing)
                    }
                    Text("营业额 " + NSDecimalNumber(decimal: input.revenue).stringValue)
                    Text("利润 " + (input.profit.map { NSDecimalNumber(decimal: $0).stringValue } ?? "待核对"))
                }
                Text("仅独立测试营业；原收款人、日期、位置及付款人不变。存在凌晨、客流、库存或财务历史时服务器拒绝写入。")
                    .font(.caption)
                Button("保存修改") { deleting = false; confirm = true }.disabled(!canSave)
                Button("删除营业", role: .destructive) { deleting = true; confirm = true }.disabled(!original.valid)
            }
            .navigationTitle("营业历史修改")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog(deleting ? "确认删除营业记录？" : "确认保存修改？", isPresented: $confirm, titleVisibility: .visible) {
                Button(deleting ? "确认删除" : "确认保存", role: deleting ? .destructive : nil) {
                    guard deleting ? original.valid : canSave else { return }
                    var value = deleting ? original : input
                    value.action = deleting ? "delete" : "edit"
                    onSave(value,scope)
                }
                Button("取消", role: .cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
