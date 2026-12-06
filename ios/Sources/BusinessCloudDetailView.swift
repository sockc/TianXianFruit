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

/// Android's saved manual counts are distinct from imported payer identities.
enum TXBusinessManualCountPolicy {
    static func count(_ raw: JSONValue?) -> Int64? {
        guard let raw else { return nil }
        let n: Int64
        switch raw {
        case .exactInteger(let value): n = value
        case .number(let value):
            guard value.isFinite, value >= 0, value <= Double(Int32.max),
                  value.rounded() == value else { return nil }
            n = Int64(value)
        case .string(let value):
            guard !value.isEmpty, value.allSatisfy({ $0 >= "0" && $0 <= "9" }),
                  let parsed = Int64(value) else { return nil }
            n = parsed
        default: return nil
        }
        return n >= 0 && n <= Int64(Int32.max) ? n : nil
    }

    static func total(_ fresh: Int64?, _ returning: Int64?) -> Int64? {
        guard let fresh, let returning, fresh >= 0, returning >= 0,
              fresh <= Int64(Int32.max), returning <= Int64(Int32.max),
              fresh + returning <= Int64(Int32.max) else { return nil }
        return fresh + returning
    }
}

struct TXBusinessManualCountsView: View {
    let record: SyncEvent?
    @State private var explain = false
    private var fresh: Int64? { TXBusinessManualCountPolicy.count(record?.payload["new_customer"]) }
    private var returning: Int64? { TXBusinessManualCountPolicy.count(record?.payload["old_customer"]) }
    private func cell(_ title: String, _ value: Int64?) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.caption2).foregroundColor(.secondary)
            Text(value.map { String($0) } ?? "—").font(.subheadline.monospacedDigit())
                .frame(maxWidth: .infinity, minHeight: 34, alignment: .leading)
                .padding(.horizontal, 6)
                .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 6))
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text("客户数 · 云端只读").font(.caption2).foregroundColor(.secondary)
                Spacer()
                Button("说明") { explain = true }.font(.caption)
            }
            HStack(spacing: 5) {
                cell("新客", fresh)
                cell("老客", returning)
                cell("客户合计", TXBusinessManualCountPolicy.total(fresh, returning))
            }
        }
        .alert("客户统计说明", isPresented: $explain) {
            Button("确定", role: .cancel) {}
        } message: {
            Text("这里只展示已保存的手工新客、老客；不是付款笔数或账单识别人数。缺失显示 —，明确的零显示 0。已授权的修改需另行保存。")
        }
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
                    TXBusinessManualCountsView(record: record)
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
                        if original == scope { historyMessage = result; if result != TXLedgerV33Proposal.localSavedMessage { await verifyHistory() } }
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


/// Original-place history correction, using exactly the existing V44 permission
/// and row-version checks. Formal records remain read-only on this route.
struct TXInlineBusinessHistory: View {
    @EnvironmentObject private var model: LedgerViewModel
    let recordID: String
    let bookID: String
    let date: String
    let onClose: () -> Void
    var deleteRequested = false
    var preferredFormalMode: TXFormalBusinessWorkspaceMode? = nil
    @State private var confirmDelete = false
    @State private var authorizedScope = ""
    @State private var target: TXBusinessHistoryTarget?
    @State private var checking = true
    @State private var saving = false
    @State private var message = ""

    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var record: SyncEvent? {
        guard model.selectedBookID == bookID else { return nil }
        return model.snapshot.records["store_daily_record|" + recordID]
    }
    private var allowed: Bool {
        guard model.selectedBookID == bookID, let record, let target,
              record.rowVersion == target.expected_row_version, record.payload["date"]?.text == date,
              BusinessCorrectionEntryPolicy.allowed(book: model.selectedBook, record: record,
                events: Array(model.snapshot.records.values), cachedAuthorization: model.isUsingCachedAuthorization)
        else { return false }
        return TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: authorizedScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private func verify() async {
        let original = scope
        defer { checking = false }
        guard model.selectedBookID == bookID, let record, record.payload["date"]?.text == date,
              BusinessCorrectionEntryPolicy.allowed(book: model.selectedBook, record: record,
                  events: Array(model.snapshot.records.values), cachedAuthorization: model.isUsingCachedAuthorization),
              let candidate = TXBusinessHistoryEditor.target(record, snapshot: model.snapshot),
              await model.v33Capability("business_history"),
              !Task.isCancelled, original == scope, model.selectedBookID == bookID,
              self.record?.rowVersion == candidate.expected_row_version else { return }
        authorizedScope = original
        target = candidate
        if deleteRequested && allowed { confirmDelete = true }
    }
    private func submit(_ value: TXBusinessHistoryTarget) async {
        guard !saving, allowed, value.valid, value.action == (deleteRequested ? "delete" : "edit"),
              value.record_sync_id == recordID, value.expected_row_version == target?.expected_row_version
        else { return }
        let original = scope
        saving = true
        defer { saving = false }
        let result = await model.v44SubmitBusinessHistory(value, date: date, expectedScope: original)
        if scope == original {
            message = result
            if result == TXLedgerV33Proposal.localSavedMessage { onClose(); return }
            if deleteRequested && !model.v33HasPending && model.snapshot.records["store_daily_record|" + recordID] == nil &&
                model.snapshot.versions["store_daily_record|" + recordID] == value.expected_row_version + 1 { onClose() }
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if checking {
                EmptyView()
                Button("取消编辑", action: onClose)
            } else if deleteRequested {
                HStack {
                    Text("删除营业记录").font(.headline)
                    Spacer()
                    Button("取消", action: onClose).disabled(saving)
                }
                Text((record?.payload["store_name"]?.text ?? "") + " · " + date).font(.subheadline)
                if model.selectedBook?.name.hasPrefix("iOS_TEST_") != true && model.cachedV33Allows("business_linked_delete_v62") {
                    TXBusinessLinkedDeletePanel(recordID: recordID, date: date, bookID: bookID, autoStart: true, onVerifiedDelete: onClose)
                } else if allowed, target != nil {
                    Text("仅已授权且没有关联来源的独立测试营业可删除。").font(.caption).foregroundColor(.secondary)
                    Button("确认删除此营业记录", role: .destructive) { confirmDelete = true }
                        .buttonStyle(.bordered).disabled(saving)
                } else {
                    Text("此记录未获得营业删除授权；正式历史及关联账单仍受保护。").font(.caption).foregroundColor(.orange)
                }
            } else if let target {
                TXInlineBusinessHistoryForm(target: target,
                    storeName: record?.payload["store_name"]?.text ?? "",
                    snapshot: model.snapshot, enabled: allowed && !saving,
                    saving: saving, onClose: onClose,
                    onSave: { value in Task { await submit(value) } })
                if !allowed && !saving {
                    Text("记录或权限已变化，不能覆盖云端，请关闭后重新载入。")
                        .font(.caption).foregroundColor(.orange)
                }
            } else {
                HStack {
                    Text("营业记录").font(.headline)
                    Spacer()
                    Button("关闭", action: onClose).foregroundColor(.red)
                        .disabled(model.isBusinessCommitBusy || model.isLedgerV33Busy || model.isBusy || model.isCustomerBusy)
                }
                if model.selectedBook?.name.hasPrefix("iOS_TEST_") == true {
                    Text("普通手工修改未获得授权；可查看营业明细中的其他操作。")
                        .font(.caption).foregroundColor(.orange)
                }
                NavigationLink(destination: BusinessCloudDetailView(recordSyncID: recordID, bookID: bookID)) {
                    Text("营业明细 · 其他操作 ›").font(.caption)
                }.disabled(model.isBusinessCommitBusy || model.isLedgerV33Busy)
            }
            if !deleteRequested, let record, model.selectedBook?.name.hasPrefix("iOS_TEST_") != true {
                TXFormalBusinessWorkspace(record: record, bookID: bookID, date: date,
                    preferredMode: preferredFormalMode, onSaved: onClose)
                    .id(bookID + "|" + recordID + "|" + (model.account?.username ?? ""))
            }
            if model.v33HasPending && !saving {
                Button("核对原操作（不新建记录）") {
                    Task { message = await model.v33Recover() }
                }.disabled(model.isBusy || model.isLedgerV33Busy)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .padding(10)
        .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
        .task(id: scope + "|" + String(model.permissionRevision)) { await verify() }
        .confirmationDialog("删除此营业记录？", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("删除营业", role: .destructive) {
                if allowed, var value = target { value.action = "delete"; Task { await submit(value) } }
            }
            Button("取消", role: .cancel) {}
        } message: { Text("服务器会重新核对版本及关联数据；未获得授权时不会执行。") }
    }
}

private struct TXInlineBusinessHistoryForm: View {
    let original: TXBusinessHistoryTarget
    let storeName: String
    let snapshot: ReadOnlySnapshot
    let enabled: Bool
    let saving: Bool
    let onClose: () -> Void
    let onSave: (TXBusinessHistoryTarget) -> Void
    @State private var input: TXBusinessHistoryTarget
    @State private var confirm = false
    @State private var discard = false

    init(target: TXBusinessHistoryTarget, storeName: String, snapshot: ReadOnlySnapshot,
         enabled: Bool, saving: Bool, onClose: @escaping () -> Void,
         onSave: @escaping (TXBusinessHistoryTarget) -> Void) {
        original = target; self.storeName = storeName; self.snapshot = snapshot
        self.enabled = enabled; self.saving = saving; self.onClose = onClose; self.onSave = onSave
        _input = State(initialValue: target)
    }
    private var canSave: Bool {
        enabled && input.valid && (TXPurchaseHistoryLine.decimal(original.expense, places: 2) != 0 ||
            TXPurchaseHistoryLine.decimal(input.expense, places: 2) == 0)
    }
    private func person(_ id: String) -> String {
        snapshot.records["partner|" + id]?.payload["name"]?.text ?? "收款人"
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack {
                Text("正在原地编辑").foregroundColor(TXTheme.primary).font(.subheadline.bold())
                Spacer()
                Button("取消编辑") { if input == original { onClose() } else { discard = true } }
                    .foregroundColor(.red).disabled(saving)
            }
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 6) {
                    VStack(alignment: .leading) {
                        Text("位置").font(.caption2).foregroundColor(.secondary)
                        Text(storeName).font(.subheadline.bold()).lineLimit(1)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack {
                        Text("开始").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际开摊时间", value: $input.start, fallback: "16:00")
                    }
                    VStack {
                        Text("结束").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际收摊时间", value: $input.end, fallback: "23:59")
                    }
                }
                ForEach($input.collectors) { $c in
                    HStack(alignment: .bottom, spacing: 4) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("收款人").font(.caption2).foregroundColor(.secondary)
                            Text(person(c.id)).font(.caption.bold()).lineLimit(1)
                                .minimumScaleFactor(0.7).frame(minHeight: 32)
                        }.frame(maxWidth: .infinity, alignment: .leading)
                        TXReceiptChannelInput(label: "微信", value: $c.wechat, compact: true)
                        TXReceiptChannelInput(label: "支付宝", value: $c.alipay, compact: true)
                        TXReceiptChannelInput(label: "现金", value: $c.cash, compact: true)
                    }
                }
                HStack(spacing: 6) {
                    TXReceiptChannelInput(label: "日常开销", value: $input.expense, compact: true)
                    VStack(alignment: .leading) {
                        Text("费用付款人").font(.caption2).foregroundColor(.secondary)
                        Text("原归属不变").font(.caption).foregroundColor(.secondary)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                }
                DisclosureGroup("库存估值") {
                    HStack(spacing: 5) {
                        TXReceiptChannelInput(label: "开摊估值", value: $input.opening, compact: true)
                        TXReceiptChannelInput(label: "收摊估值", value: $input.closing, compact: true)
                    }
                }.font(.caption)
            }.disabled(!enabled)
            TXBusinessContributionView(date: snapshot.records["store_daily_record|" + original.record_sync_id]?.payload["date"]?.text ?? "",
                revenue: NSDecimalNumber(decimal: input.revenue).stringValue,
                contribution: input.profit.map { NSDecimalNumber(decimal: $0).stringValue } ?? "待核对")
            Text("此路径只允许独立测试营业更正；原位置、收款人、费用付款人及客户、凌晨归属不变。")
                .font(.caption2).foregroundColor(.secondary)
            Button { confirm = true } label: {
                Text(saving ? "保存中…" : "保存修改").font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 42)
            }.buttonStyle(.borderedProminent).disabled(!canSave || saving)
        }
        .confirmationDialog("确认保存修改？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { if canSave { onSave(input) } }
            Button("取消", role: .cancel) {}
        }
        .confirmationDialog("放弃未保存的修改？", isPresented: $discard, titleVisibility: .visible) {
            Button("放弃并关闭", role: .destructive, action: onClose)
            Button("继续编辑", role: .cancel) {}
        }
    }
}


/// Formal-only customer count correction. All other fields remain in the
/// original business editor; this panel never writes an entire sale.
private struct TXFormalBusinessCountsPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let record: SyncEvent
    let bookID: String
    let date: String
    var autoStart = false
    var onSaved: (() -> Void)? = nil
    @State private var attemptedAutoStart = false
    @State private var authorizedScope = ""
    @State private var fresh = ""
    @State private var returning = ""
    @State private var version: Int64 = 0
    @State private var editing = false
    @State private var saving = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var permitted: Bool {
        model.selectedBookID == bookID && scope == authorizedScope && model.cachedV33Allows("business_counts_v57") &&
            !model.isUsingCachedAuthorization && model.lastSyncAt != nil && model.errorMessage == nil &&
            !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending
    }
    private var target: TXBusinessCountsV57Target? {
        guard version == record.rowVersion,
              let a = TXBusinessManualCountPolicy.count(.string(fresh)),
              let b = TXBusinessManualCountPolicy.count(.string(returning)) else { return nil }
        let value = TXBusinessCountsV57Target(record_sync_id: record.syncId, expected_row_version: version,
            new_customer: a, old_customer: b)
        return value.valid ? value : nil
    }
    private func check() async {
        let original = scope
        authorizedScope = ""
        if await model.v33Capability("business_counts_v57"), !Task.isCancelled,
           scope == original, model.selectedBookID == bookID {
            authorizedScope = original
            if autoStart && !attemptedAutoStart && permitted {
                attemptedAutoStart = true
                load()
            }
        }
    }
    private func load() {
        guard permitted, !editing, !saving,
              model.snapshot.records["store_daily_record|" + record.syncId]?.rowVersion == record.rowVersion else { return }
        fresh = TXBusinessManualCountPolicy.count(record.payload["new_customer"]).map { String($0) } ?? ""
        returning = TXBusinessManualCountPolicy.count(record.payload["old_customer"]).map { String($0) } ?? ""
        version = record.rowVersion
        editing = true
    }
    private func submit() async {
        guard permitted, !saving, let target else { return }
        let original = scope
        saving = true
        defer { saving = false }
        let result = await model.v57SubmitBusinessCounts(target, date: date, expectedScope: original)
        if scope == original {
            message = result
            if TXHistorySaveOutcome.canClose(result) { editing = false; onSaved?(); return }
            if !model.v33HasPending && model.snapshot.records["store_daily_record|" + record.syncId]?.rowVersion == version + 1,
               TXBusinessManualCountPolicy.count(model.snapshot.records["store_daily_record|" + record.syncId]?.payload["new_customer"]) == target.new_customer,
               TXBusinessManualCountPolicy.count(model.snapshot.records["store_daily_record|" + record.syncId]?.payload["old_customer"]) == target.old_customer {
                editing = false
            }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if !editing {
                TXBusinessManualCountsView(record: record)
                if permitted {
                    Button("修改客户数", action: load).font(.caption)
                }
            } else {
                HStack(alignment: .bottom, spacing: 5) {
                    TXReceiptChannelInput(label: "新客", value: $fresh, compact: true)
                    TXReceiptChannelInput(label: "老客", value: $returning, compact: true)
                    VStack(alignment: .leading) {
                        Text("客户合计").font(.caption2).foregroundColor(.secondary)
                        Text(target.map { String($0.new_customer + $0.old_customer) } ?? "—")
                            .font(.subheadline.monospacedDigit()).frame(minHeight: 32)
                    }.frame(maxWidth: .infinity)
                }.disabled(!permitted || saving || version != record.rowVersion)
                HStack {
                    Button("取消") { editing = false }.disabled(saving)
                    Spacer()
                    Button("保存客户数") {
                        if onSaved != nil { Task { await submit() } } else { confirm = true }
                    }.buttonStyle(.borderedProminent)
                        .disabled(!permitted || saving || target == nil)
                }
                Text("只修改手工客户数；已有关联结算或经营评分的日期暂不开放。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id: scope + "|" + String(model.permissionRevision)) { await check() }
        .confirmationDialog("确认修改客户数？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { Task { await submit() } }
            Button("取消", role: .cancel) {}
        }
    }
}


/// Existing formal record details; never re-upload receipt splits or customer events.
private struct TXFormalBusinessDetailsPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let record: SyncEvent
    let bookID: String
    let date: String
    var autoStart = false
    var onSaved: (() -> Void)? = nil
    @State private var attemptedAutoStart = false
    @State private var authorizedScope = ""
    @State private var start = ""
    @State private var end = ""
    @State private var expense = ""
    @State private var payer = ""
    @State private var version: Int64 = 0
    @State private var editing = false
    @State private var saving = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var permitted: Bool {
        model.selectedBookID == bookID && scope == authorizedScope && model.cachedV33Allows("business_details_v58") &&
            !model.isUsingCachedAuthorization && model.lastSyncAt != nil && model.errorMessage == nil &&
            !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending
    }
    private var target: TXBusinessDetailsV58Target? {
        guard version == record.rowVersion else { return nil }
        let row = model.snapshot.records["partner|" + payer]
        if !payer.isEmpty && row == nil { return nil }
        let value = TXBusinessDetailsV58Target(record_sync_id: record.syncId, expected_row_version: version,
            start: start, end: end, expense: expense, payer_sync_id: payer,
            payer_row_version: row?.rowVersion ?? 0)
        return value.valid ? value : nil
    }
    private func check() async {
        let original = scope
        authorizedScope = ""
        if await model.v33Capability("business_details_v58"), !Task.isCancelled,
           scope == original, model.selectedBookID == bookID {
            authorizedScope = original
            if autoStart && !attemptedAutoStart && permitted {
                attemptedAutoStart = true
                load()
            }
        }
    }
    private func load() {
        guard permitted, !editing, !saving,
              model.snapshot.records["store_daily_record|" + record.syncId]?.rowVersion == record.rowVersion else { return }
        start = record.payload["actual_start_time"]?.text ?? ""
        end = record.payload["actual_end_time"]?.text ?? ""
        expense = TXFundDataAdapter.number(record.payload["expense"]).map {
            String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), $0)
        } ?? ""
        let matches = model.snapshot.testPartners.filter { p in
            AndroidNumericIdentity.same(record.payload["expense_payer_id"],
                model.snapshot.records["partner|" + p.id]?.payload["id"])
        }
        payer = matches.count == 1 ? matches[0].id : ""
        version = record.rowVersion
        editing = true
    }
    private func submit() async {
        guard permitted, !saving, let target else { return }
        let original = scope
        saving = true
        defer { saving = false }
        let result = await model.v58SubmitBusinessDetails(target, date: date, expectedScope: original)
        if scope == original {
            message = result
            if TXHistorySaveOutcome.canClose(result) { editing = false; onSaved?(); return }
            if !model.v33HasPending && target.readback(model.snapshot, date: date) { editing = false }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            if !editing {
                if permitted { Button("修改营业时间、开销及付款人", action: load).font(.subheadline) }
            } else {
                HStack(spacing: 6) {
                    VStack(alignment: .leading) {
                        Text("位置").font(.caption2).foregroundColor(.secondary)
                        Text(record.payload["store_name"]?.text ?? "").font(.subheadline.bold()).lineLimit(1)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack {
                        Text("开始").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际开摊时间", value: $start, fallback: "16:00")
                    }
                    VStack {
                        Text("结束").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际收摊时间", value: $end, fallback: "23:59")
                    }
                }.disabled(!permitted || saving || version != record.rowVersion)
                HStack(alignment: .bottom, spacing: 5) {
                    TXReceiptChannelInput(label: "日常开销", value: $expense, compact: true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("费用付款人").font(.caption2).foregroundColor(.secondary)
                        Picker("费用付款人", selection: $payer) {
                            Text("未指定").tag("")
                            ForEach(model.snapshot.testPartners) { Text($0.name).tag($0.id) }
                        }.pickerStyle(.menu).lineLimit(1).frame(minHeight: 34)
                    }.frame(maxWidth: .infinity)
                }.disabled(!permitted || saving || version != record.rowVersion)
                Text("只更正时间、开销、付款人及相应利润；收款、凌晨、客户与库存不变。有相关结算历史的账本仍受限制。")
                    .font(.caption2).foregroundColor(.secondary)
                Button {
                    if onSaved != nil { Task { await submit() } } else { confirm = true }
                } label: {
                    Text(saving ? "保存中…" : "保存修改").font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 42)
                }.buttonStyle(.borderedProminent).disabled(!permitted || saving || target == nil)
                Button("取消编辑") { editing = false }.disabled(saving).foregroundColor(.red)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id: scope + "|" + String(model.permissionRevision)) { await check() }
        .confirmationDialog("确认保存营业资料？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { Task { await submit() } }
            Button("取消", role: .cancel) {}
        }
    }
}


private struct TXFormalBusinessUnifiedPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let record: SyncEvent
    let bookID: String
    let date: String
    var autoStart = false
    var onSaved: (() -> Void)? = nil
    @State private var attemptedAutoStart = false
    @State private var authorizedScope = ""
    @State private var receiptEditable = false
    @State private var verifiedVersion: Int64 = 0
    @State private var start = ""
    @State private var end = ""
    @State private var expense = ""
    @State private var collectors: [TXBusinessHistoryCollector] = []
    @State private var fresh = ""
    @State private var returning = ""
    @State private var payer = ""
    @State private var version: Int64 = 0
    @State private var editing = false
    @State private var saving = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var permitted: Bool {
        model.selectedBookID == bookID && scope == authorizedScope && verifiedVersion == record.rowVersion && model.cachedV33Allows("business_unified_v59") &&
            !model.isUsingCachedAuthorization && model.lastSyncAt != nil && model.errorMessage == nil &&
            !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending
    }
    private var target: TXBusinessUnifiedV59Target? {
        guard version == record.rowVersion,
              let a = TXBusinessManualCountPolicy.count(.string(fresh)),
              let b = TXBusinessManualCountPolicy.count(.string(returning)) else { return nil }
        let row = model.snapshot.records["partner|" + payer]
        if !payer.isEmpty && row == nil { return nil }
        let value = TXBusinessUnifiedV59Target(record_sync_id: record.syncId, expected_row_version: version,
            start: start, end: end, expense: expense, payer_sync_id: payer,
            payer_row_version: row?.rowVersion ?? 0, collectors: collectors, new_customer: a, old_customer: b)
        return value.valid ? value : nil
    }
    private func check() async {
        let original = scope
        authorizedScope = ""; receiptEditable = false; verifiedVersion = 0
        let revision = record.rowVersion
        if let editable = await model.v60UnifiedEligibility(date: date, recordID: record.syncId, version: revision),
           !Task.isCancelled, scope == original, model.selectedBookID == bookID,
           model.snapshot.records["store_daily_record|" + record.syncId]?.rowVersion == revision {
            authorizedScope = original; receiptEditable = editable; verifiedVersion = revision
            if autoStart && !attemptedAutoStart && !editing {
                attemptedAutoStart = true
                if permitted { load() }
            }
        } else if autoStart && !editing {
            message = "此记录未通过联合修改预检，请返回选择其他已授权操作。"
        }
    }
    private func load() {
        guard let original = TXBusinessHistoryEditor.target(record, snapshot: model.snapshot) else {
            message = "原始收款明细或成本不完整，不能联合修改"; return
        }
        collectors = original.collectors
        fresh = TXBusinessManualCountPolicy.count(record.payload["new_customer"]).map { String($0) } ?? ""
        returning = TXBusinessManualCountPolicy.count(record.payload["old_customer"]).map { String($0) } ?? ""
        start = record.payload["actual_start_time"]?.text ?? ""
        end = record.payload["actual_end_time"]?.text ?? ""
        expense = TXFundDataAdapter.number(record.payload["expense"]).map {
            String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), $0)
        } ?? ""
        let matches = model.snapshot.testPartners.filter { p in
            AndroidNumericIdentity.same(record.payload["expense_payer_id"],
                model.snapshot.records["partner|" + p.id]?.payload["id"])
        }
        payer = matches.count == 1 ? matches[0].id : ""
        version = record.rowVersion
        editing = true
    }
    private func submit() async {
        guard permitted, !saving, let target else { return }
        let original = scope
        saving = true
        defer { saving = false }
        let result = await model.v59SubmitBusinessUnified(target, date: date, expectedScope: original)
        if scope == original {
            message = result
            if TXHistorySaveOutcome.canClose(result) { editing = false; onSaved?(); return }
            if !model.v33HasPending && target.readback(model.snapshot, date: date) { editing = false }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            if !editing {
                if permitted { Button("联合修改营业", action: load).font(.subheadline) }
            } else {
                HStack(spacing: 6) {
                    VStack(alignment: .leading) {
                        Text("位置").font(.caption2).foregroundColor(.secondary)
                        Text(record.payload["store_name"]?.text ?? "").font(.subheadline.bold()).lineLimit(1)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack {
                        Text("开始").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际开摊时间", value: $start, fallback: "16:00")
                    }
                    VStack {
                        Text("结束").font(.caption2).foregroundColor(.secondary)
                        TXBusinessClockInput(label: "实际收摊时间", value: $end, fallback: "23:59")
                    }
                }.disabled(!permitted || saving || version != record.rowVersion)
                ForEach($collectors) { $c in
                    HStack(alignment: .bottom, spacing: 4) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("收款人").font(.caption2).foregroundColor(.secondary)
                            Text(model.snapshot.records["partner|" + c.id]?.payload["name"]?.text ?? "原收款人")
                                .font(.caption.bold()).lineLimit(1).frame(minHeight: 32)
                        }.frame(maxWidth: .infinity)
                        TXReceiptChannelInput(label: "微信", value: $c.wechat, compact: true)
                        TXReceiptChannelInput(label: "支付宝", value: $c.alipay, compact: true)
                        TXReceiptChannelInput(label: "现金", value: $c.cash, compact: true)
                    }.disabled(!permitted || saving || version != record.rowVersion || !receiptEditable)
                }
                if !receiptEditable {
                    Text("原收款有来源保护。本页仅修改营业资料；手工收款请选择“更正自然日及凌晨收款”，关联电子账单请使用账单补录。")
                        .font(.caption).foregroundColor(.orange)
                }
                HStack(alignment: .bottom, spacing: 5) {
                    TXReceiptChannelInput(label: "日常开销", value: $expense, compact: true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("费用付款人").font(.caption2).foregroundColor(.secondary)
                        Picker("费用付款人", selection: $payer) {
                            Text("未指定").tag("")
                            ForEach(model.snapshot.testPartners) { Text($0.name).tag($0.id) }
                        }.pickerStyle(.menu).lineLimit(1).frame(minHeight: 34)
                    }.frame(maxWidth: .infinity)
                }.disabled(!permitted || saving || version != record.rowVersion)
                HStack(alignment: .bottom, spacing: 5) {
                    TXReceiptChannelInput(label: "新客", value: $fresh, compact: true)
                    TXReceiptChannelInput(label: "老客", value: $returning, compact: true)
                    VStack(alignment: .leading) {
                        Text("客户合计").font(.caption2).foregroundColor(.secondary)
                        Text(target.map { String($0.new_customer + $0.old_customer) } ?? "—").font(.subheadline).frame(minHeight: 32)
                    }.frame(maxWidth: .infinity)
                }.disabled(!permitted || saving || version != record.rowVersion)
                TXBusinessContributionView(date: date,
                    revenue: target.map { NSDecimalNumber(decimal: $0.totals.reduce(Decimal.zero,+)).stringValue } ?? "待核对",
                    contribution: target.flatMap { TXBusinessContributionPolicy.contribution(revenue: $0.totals.reduce(Decimal.zero,+), expense: $0.expense, payload: record.payload) } ?? "待核对")
                Text("保留原收款人身份、库存及凌晨数据。服务端按营业日期及相邻自然日重新核验关联来源，结算历史仍受限制。")
                    .font(.caption2).foregroundColor(.secondary)
                Button {
                    if onSaved != nil { Task { await submit() } } else { confirm = true }
                } label: {
                    Text(saving ? "保存中…" : "保存修改").font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 42)
                }.buttonStyle(.borderedProminent).disabled(!permitted || saving || target == nil)
                Button("取消编辑") { editing = false }.disabled(saving).foregroundColor(.red)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id: scope + "|" + String(record.rowVersion) + "|" + String(model.permissionRevision)) { await check() }
        .confirmationDialog("确认保存营业资料？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { Task { await submit() } }
            Button("取消", role: .cancel) {}
        }
    }
}


/// Revision-bound manual NATURAL/OVERNIGHT correction. Imported bills remain
/// in the established V4 bill route. This does not rewrite other sale fields.
private struct TXFormalLinkedBusinessEditPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let record: SyncEvent
    let bookID: String
    let date: String
    var onSaved: (() -> Void)? = nil
    var autoStart = false
    @State private var attemptedAutoStart = false
    @State private var authorized = false
    @State private var preview: TXBusinessLinkedEditV61Preview?
    @State private var lines: [TXBusinessV2CollectorInput] = []
    @State private var working = false
    @State private var confirm = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var enabled: Bool {
        authorized && model.selectedBookID == bookID && model.cachedV33Allows("business_linked_edit_v61") &&
        !model.isUsingCachedAuthorization && !model.isBusy && !model.isCustomerBusy &&
        !model.isLedgerV33Busy && !model.v33HasPending && model.customerError == nil
    }
    private var target: TXBusinessLinkedEditV61Target? {
        guard let preview, preview.source.matches(ledger: model.snapshot, customer: model.customerSnapshot,
                cursor: model.customerCursor, date: date), preview.source.record_sync_id == record.syncId else { return nil }
        let events = Array(model.customerSnapshot.events.values)
        var requests: [TXBusinessV2Natural] = []
        var adjusted: [TXBusinessHistoryCollector] = []
        for line in lines {
            guard let s = preview.source.sources.first(where: { $0.id == line.partner }),
                  let req = try? line.request(previousRevision: s.previous_revision, followingRevision: s.following_revision),
                  let reference = TXBusinessOvernightReferencePolicy.reference(events, businessDate: date, partner: line.partner),
                  let amounts = try? TXBusinessV2Preparation.adjusted(req, previous: reference.previous, following: reference.following),
                  amounts.count == 3, amounts.reduce(0,+) > 0 else { return nil }
            requests.append(req)
            adjusted.append(.init(partner_sync_id: line.partner, wechat: BusinessCommitPolicy.money(amounts[0]),
                alipay: BusinessCommitPolicy.money(amounts[1]), cash: BusinessCommitPolicy.money(amounts[2])))
        }
        let value = TXBusinessLinkedEditV61Target(source: preview.source, natural: requests, collectors: adjusted)
        return value.valid ? value : nil
    }
    private func load() async {
        guard enabled, !working else { return }
        working = true
        defer { working = false }
        do {
            let result = try await model.v61LinkedEditPreview(date: date, recordID: record.syncId, expectedScope: scope)
            guard result.source.record_sync_id == record.syncId else { return }
            lines = result.natural.map { n in
                var line = TXBusinessV2CollectorInput()
                line.partner = n.partnerSyncID
                line.wechat.natural = n.wechat; line.alipay.natural = n.alipay; line.cash.natural = n.cash
                line.wechat.deduct = n.deductWechat; line.alipay.deduct = n.deductAlipay; line.cash.deduct = n.deductCash
                line.acknowledge(previous: n.previousRevision, following: n.followingRevision)
                return line
            }
            preview = result; message = ""
        } catch { message = error.localizedDescription }
    }
    private func submit() async {
        guard enabled, !working, let target else { return }
        working = true
        defer { working = false }
        message = await model.v61SubmitLinkedEdit(target, date: date, expectedScope: scope)
        if message == TXLedgerV33Proposal.localSavedMessage ||
            (!model.v33HasPending && target.ledgerReadback(model.snapshot, date: date)) {
            preview = nil; lines = []
            if TXHistorySaveOutcome.canClose(message) { onSaved?() }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            if preview == nil {
                if authorized { Button("更正自然日及凌晨收款") { Task { await load() } }.disabled(!enabled || working) }
            } else {
                Text("自然日收款 · 非扣减后营业额").font(.subheadline.bold())
                ForEach($lines) { $line in
                    TXLinkedEditCollectorRow(line: $line, date: date, events: Array(model.customerSnapshot.events.values))
                        .disabled(!enabled || working || target == nil && preview?.source.expected_row_version != record.rowVersion)
                }
                TXBusinessContributionView(date: date,
                    revenue: target.map { NSDecimalNumber(decimal: $0.collectors.compactMap(\.amounts).flatMap { $0 }.reduce(Decimal.zero,+)).stringValue } ?? "待核对",
                    contribution: target.flatMap { t in
                        guard let expense = TXBusinessContributionPolicy.amount(record.payload["expense"]) else { return nil }
                        return TXBusinessContributionPolicy.contribution(revenue: t.collectors.compactMap(\.amounts).flatMap { $0 }.reduce(Decimal.zero,+),
                            expense: NSDecimalNumber(decimal: expense).stringValue, payload: record.payload)
                    } ?? "待核对")
                Text("原收款人、位置、时间、费用、客户数保持不变。修改先保存本机，后台按原版本核对两路数据；若有关联账单、结算或次日依赖，服务器拒绝覆盖。")
                    .font(.caption2).foregroundColor(.secondary)
                Button {
                    if onSaved != nil { Task { await submit() } } else { confirm = true }
                } label: {
                    Text("保存收款修改").font(.headline).frame(maxWidth: .infinity, minHeight: 42)
                }.buttonStyle(.borderedProminent).disabled(!enabled || working || target == nil)
                Button("取消编辑") { preview = nil; lines = [] }.disabled(working)
            }
            if working { ProgressView().font(.caption) }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id: scope + "|" + String(model.permissionRevision)) {
            authorized = await model.v33Capability("business_linked_edit_v61")
            if autoStart && !attemptedAutoStart && enabled {
                attemptedAutoStart = true
                await load()
            }
        }
        .confirmationDialog("确认保存自然日及凌晨收款？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { Task { await submit() } }
            Button("取消", role: .cancel) {}
        }
    }
}

private struct TXLinkedEditCollectorRow: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Binding var line: TXBusinessV2CollectorInput
    let date: String
    let events: [CustomerChangeEvent]
    private var reference: TXBusinessOvernightReferencePolicy.Reference? {
        TXBusinessOvernightReferencePolicy.reference(events, businessDate: date, partner: line.partner)
    }
    private func values(_ morning: TXBusinessOvernightReferencePolicy.Morning?) -> [Int64?] {
        if case .recorded(let a)? = morning { return [a.wechat,a.alipay,a.cash] }
        return [nil,nil,nil]
    }
    private func toggle(_ value: Int64?, _ flag: Binding<Bool>) -> some View {
        Button { if let value, value > 0 { flag.wrappedValue.toggle() } } label: {
            Text(value.map(BusinessCommitPolicy.money) ?? "—")
                .foregroundColor(value == nil || value == 0 ? .secondary : (flag.wrappedValue ? .green : .red))
                .font(.caption.bold()).frame(maxWidth: .infinity)
        }.buttonStyle(.plain).disabled(value == nil || value == 0)
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(model.snapshot.records["partner|" + line.partner]?.payload["name"]?.text ?? "收款人").font(.caption.bold())
            HStack(spacing: 4) {
                TXReceiptChannelInput(label: "微信", value: $line.wechat.natural, compact: true)
                TXReceiptChannelInput(label: "支付宝", value: $line.alipay.natural, compact: true)
                TXReceiptChannelInput(label: "现金", value: $line.cash.natural, compact: true)
            }
            let previous = values(reference?.previous)
            if previous.contains(where: { $0 != nil && $0 != 0 }) {
                Text("昨日凌晨 · 绿扣减 / 红不扣").font(.caption2)
                HStack(spacing: 4) {
                    toggle(previous[0],$line.wechat.deduct)
                    toggle(previous[1],$line.alipay.deduct)
                    toggle(previous[2],$line.cash.deduct)
                }
            }
            let following = values(reference?.following)
            Button {
                if !line.replaceFollowing {
                    line.wechat.morning = following[0].map(BusinessCommitPolicy.money) ?? ""
                    line.alipay.morning = following[1].map(BusinessCommitPolicy.money) ?? ""
                    line.cash.morning = following[2].map(BusinessCommitPolicy.money) ?? ""
                }
                line.replaceFollowing.toggle()
            } label: {
                Text(line.replaceFollowing ? "取消本次凌晨修改" : "本次凌晨 · " + following.map { $0.map(BusinessCommitPolicy.money) ?? "—" }.joined(separator: " / ")).font(.caption)
            }
            if line.replaceFollowing {
                HStack(spacing: 4) {
                    TXReceiptChannelInput(label: "微信", value: $line.wechat.morning, compact: true)
                    TXReceiptChannelInput(label: "支付宝", value: $line.alipay.morning, compact: true)
                    TXReceiptChannelInput(label: "现金", value: $line.cash.morning, compact: true)
                }
                Text("留空未确认，0 为确认零").font(.caption2)
            }
        }
    }
}


/// Only one editor is mounted at a time. Each feature still checks its own
/// server capability and exact record version before sending a request.
enum TXFormalBusinessWorkspaceMode: String, CaseIterable, Identifiable {
    case unified, linked, bill, details, counts
    var id: String { rawValue }
    var title: String {
        switch self {
        case .unified: return "营业资料及收款"
        case .linked: return "更正自然日及凌晨收款"
        case .bill: return "账单补录"
        case .details: return "营业时间与开销"
        case .counts: return "客户数"
        }
    }
    static func initial(_ available: [Self], billReservation: Bool, preferred: Self? = nil,
                        receiptEditable: Bool? = nil) -> Self? {
        if billReservation { return available.contains(.bill) ? .bill : nil }
        if let preferred, available.contains(preferred) { return preferred }
        // A verified locked receipt must not open a read-only amount form
        // when the revision-bound NATURAL correction route is authorized.
        if receiptEditable == false && available.contains(.linked) { return .linked }
        if available.contains(.unified) { return .unified }
        if available.contains(.linked) { return .linked }
        return nil
    }
}

private struct TXFormalBusinessWorkspace: View {
    @EnvironmentObject private var model: LedgerViewModel
    let record: SyncEvent
    let bookID: String
    let date: String
    var preferredMode: TXFormalBusinessWorkspaceMode? = nil
    var onSaved: (() -> Void)? = nil
    @State private var modes: [TXFormalBusinessWorkspaceMode] = []
    @State private var active: TXFormalBusinessWorkspaceMode?
    @State private var checking = true
    @State private var confirmReturn = false
    @State private var billReservation = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var busy: Bool {
        model.isBusy || model.isCustomerBusy || model.isLedgerV33Busy || model.isBusinessCommitBusy
    }
    private func inspect() async {
        let original = scope
        checking = true
        defer { checking = false }
        guard model.selectedBookID == bookID, model.account != nil else { return }
        let row = model.snapshot.records["store_daily_record|" + record.syncId]
        var reserved = false
        do { reserved = try TXHistoryBillV4Outbox().load(bookID: bookID, recordID: record.syncId) != nil }
        catch { reserved = true } // preserve access to query-only recovery even if local storage is damaged
        let billEligible = BusinessCorrectionEntryPolicy.historyBillEligible(
            book: model.selectedBook, record: row, events: Array(model.snapshot.records.values),
            cachedAuthorization: model.isUsingCachedAuthorization)
        var result: [TXFormalBusinessWorkspaceMode] = []
        if await model.v33Capability("business_unified_v59") { result.append(.unified) }
        if await model.v33Capability("business_linked_edit_v61") { result.append(.linked) }
        if reserved || billEligible { result.append(.bill) }
        if await model.v33Capability("business_details_v58") { result.append(.details) }
        if await model.v33Capability("business_counts_v57") { result.append(.counts) }
        var receiptEditable: Bool?
        if !reserved, preferredMode == nil, result.contains(.unified), result.contains(.linked), let row {
            receiptEditable = await model.v60UnifiedEligibility(date: date, recordID: row.syncId, version: row.rowVersion)
        }
        guard !Task.isCancelled, scope == original, model.selectedBookID == bookID,
              model.snapshot.records["store_daily_record|" + record.syncId]?.rowVersion == row?.rowVersion else { return }
        modes = result; billReservation = reserved
        if active == nil && !model.v33HasPending {
            // Locked bill recovery takes priority over an optional navigation request.
            active = TXFormalBusinessWorkspaceMode.initial(result, billReservation: reserved, preferred: preferredMode,
                receiptEditable: receiptEditable)
        }
    }
    @ViewBuilder private func editor(_ mode: TXFormalBusinessWorkspaceMode) -> some View {
        switch mode {
        case .unified:
            TXFormalBusinessUnifiedPanel(record: record, bookID: bookID, date: date, autoStart: true, onSaved: onSaved)
        case .linked:
            TXFormalLinkedBusinessEditPanel(record: record, bookID: bookID, date: date, onSaved: onSaved, autoStart: true)
        case .bill:
            TXHistoryBillPreview(recordSyncID: record.syncId, bookID: bookID, inline: true)
        case .details:
            TXFormalBusinessDetailsPanel(record: record, bookID: bookID, date: date, autoStart: true, onSaved: onSaved)
        case .counts:
            TXFormalBusinessCountsPanel(record: record, bookID: bookID, date: date, autoStart: true, onSaved: onSaved)
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if checking && active == nil {
                EmptyView()
            }
            if let active {
                HStack {
                    Text(active.title).font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                    Spacer()
                    Button("切换修改项目") { confirmReturn = true }
                        .font(.caption).disabled(busy)
                }
                editor(active).id(active)
            } else {
                TXBusinessManualCountsView(record: record)
                if model.v33HasPending {
                    Text("有未完成的原操作，请先在下方查询核对。").font(.caption).foregroundColor(.orange)
                } else if !checking {
                    if modes.isEmpty {
                        Text("当前记录没有已授权的修改操作；可查看营业明细，不能绕过服务器权限。").font(.caption).foregroundColor(.secondary)
                    } else {
                        ForEach(modes) { mode in
                            Button {
                                active = mode
                            } label: {
                                HStack {
                                    Text(mode == .bill && billReservation ? "核对原账单补录" : mode.title)
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                }.font(.subheadline).padding(.vertical, 6)
                            }.buttonStyle(.plain).disabled(busy)
                        }
                    }
                }
            }
        }
        .task(id: scope + "|" + String(model.permissionRevision)) { await inspect() }
        .confirmationDialog("切换营业操作？", isPresented: $confirmReturn, titleVisibility: .visible) {
            Button("放弃未提交的修改并返回", role: .destructive) { if !busy { active = nil } }
            Button("继续编辑", role: .cancel) {}
        } message: {
            Text("已提交或锁定的原请求不会删除；未提交的表单将关闭。")
        }
    }
}
