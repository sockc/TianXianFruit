import Foundation
import SwiftUI

struct TXBusinessMetadataTarget: Codable, Equatable {
    let source: TXBusinessLinkedDeleteTarget
    let preserved: [String: JSONValue]
    var start: String
    var end: String
    var expense: String
    var opening: String
    var closing: String

    static let required = Set(["id","date","store_id","store_sync_id","store_name","receipt_splits_json","revenue","wechat_income","alipay_income","cash_income","new_customer","old_customer","purchase_cost"])
    var revenue: Decimal? {
        guard let n = TXFundDataAdapter.number(preserved["revenue"]), n >= 0, n <= 1000000 else { return nil }
        return Decimal(string:String(format:"%.2f",locale:Locale(identifier:"en_US_POSIX"),n))
    }
    var profit: Decimal? {
        guard let revenue, let e = TXPurchaseHistoryLine.decimal(expense,places:2),
              let o = TXPurchaseHistoryLine.decimal(opening,places:2),
              let c = TXPurchaseHistoryLine.decimal(closing,places:2) else { return nil }
        return revenue + c - o - e
    }
    var baseValid: Bool {
        source.valid && Self.required.isSubset(of:Set(preserved.keys)) && preserved["store_sync_id"]?.text == source.store_sync_id && revenue != nil
    }
    var valid: Bool {
        baseValid && BusinessCollectorDraftPolicy.validClock(start) && BusinessCollectorDraftPolicy.validClock(end) &&
        start != end && profit.map { abs($0) <= 1000000 } == true
    }
    func preserves(_ row: SyncEvent) -> Bool {
        preserved.allSatisfy { row.payload[$0.key] == $0.value }
    }
    func matches(ledger: ReadOnlySnapshot, customer: CustomerReadSnapshot, cursor: Int64, date: String) -> Bool {
        guard baseValid, source.matches(ledger:ledger,customer:customer,cursor:cursor,date:date),
              let row = ledger.records["store_daily_record|" + source.record_sync_id] else { return false }
        return preserves(row)
    }
    func readback(_ ledger: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let row = ledger.records["store_daily_record|" + source.record_sync_id],
              row.rowVersion == source.expected_row_version + 1, row.payload["date"]?.text == date,
              preserves(row), row.payload["actual_start_time"]?.text == start,
              row.payload["actual_end_time"]?.text == end, let profit else { return false }
        func equal(_ key: String, _ value: Decimal) -> Bool {
            guard let n = TXFundDataAdapter.number(row.payload[key]) else { return false }
            return abs(n-NSDecimalNumber(decimal:value).doubleValue) < 0.000001
        }
        return equal("profit",profit) && [("expense",expense),("opening_stock_value",opening),("stock_left_value",closing)].allSatisfy {
            guard let n = TXPurchaseHistoryLine.decimal($0.1,places:2) else { return false }
            return equal($0.0,n)
        }
    }
}

struct TXBusinessMetadataPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let recordID: String
    let date: String
    let bookID: String
    @State private var allowedScope = ""
    @State private var target: TXBusinessMetadataTarget?
    @State private var working = false
    @State private var editing = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var eligible: Bool {
        model.selectedBookID == bookID && TXTestBookAccess.isCandidate(model.selectedBook,account:model.account,offline:model.isUsingCachedAuthorization) &&
            model.selectedBook?.role.uppercased() == "OWNER"
    }
    private var active: Bool {
        eligible && allowedScope == scope && !working && !model.isBusy && !model.isCustomerBusy &&
            !model.isLedgerV33Busy && !model.v33HasPending && model.errorMessage == nil
    }
    private func verify() async {
        let original = scope
        allowedScope = ""
        guard eligible, await model.v33Capability("business_metadata"), original == scope, !Task.isCancelled else { return }
        allowedScope = original
    }
    private func open() {
        guard active else { return }
        let original = scope
        working = true; message = ""
        Task {
            defer { working = false }
            do {
                let result = try await model.v54MetadataPreview(date:date,recordID:recordID,expectedScope:original)
                guard original == scope else { return }
                target = result; editing = true
            } catch { if original == scope { message = error.localizedDescription } }
        }
    }
    var body: some View {
        Group {
            if eligible && allowedScope == scope {
                Section("关联营业更正（测试）") {
                    Button("修改营业时间、开销及估值",action:open).disabled(!active)
                    Text("原账单、客户数、收款人及凌晨来源保持不变。电子收款金额请使用已有账单补录功能。")
                        .font(.caption2).foregroundColor(.secondary)
                    if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
                }
            }
        }
        .task(id:scope) { await verify() }
        .onChange(of:scope) { _ in editing = false; target = nil; message = "" }
        .sheet(isPresented:$editing) {
            if let target {
                TXBusinessMetadataForm(target:target) { value in
                    editing = false
                    guard active, value.matches(ledger:model.snapshot,customer:model.customerSnapshot,cursor:model.customerCursor,date:date) else {
                        message = "数据已变化，请重新核对"; return
                    }
                    let original = scope
                    working = true
                    Task {
                        let result = await model.v54SubmitMetadata(value,date:date,expectedScope:original)
                        working = false
                        if original == scope { message = result; self.target = nil }
                    }
                }
            }
        }
    }
}

private struct TXBusinessMetadataForm: View {
    @Environment(\.dismiss) private var dismiss
    @State private var value: TXBusinessMetadataTarget
    @State private var confirm = false
    let onSave: (TXBusinessMetadataTarget) -> Void
    init(target: TXBusinessMetadataTarget,onSave: @escaping (TXBusinessMetadataTarget) -> Void) {
        _value = State(initialValue:target); self.onSave = onSave
    }
    private func field(_ label: String, _ input: Binding<String>) -> some View {
        HStack { Text(label); TXFastNumericField(text:input,label:label).frame(height:32) }
    }
    var body: some View {
        NavigationView {
            Form {
                Section("营业时间") {
                    HStack {
                        TextField("开始",text:$value.start).keyboardType(.numbersAndPunctuation)
                        TextField("结束",text:$value.end).keyboardType(.numbersAndPunctuation)
                    }
                }
                Section("开销与估值") {
                    field("开销",$value.expense)
                    field("开摊估值",$value.opening)
                    field("收摊估值",$value.closing)
                }
                Section("金额核对") {
                    Text("原营业额 " + (value.revenue.map { NSDecimalNumber(decimal:$0).stringValue } ?? "待核对"))
                    Text("修改后利润 " + (value.profit.map { NSDecimalNumber(decimal:$0).stringValue } ?? "待核对")).bold()
                    Text("保留全部原账单及收款；新增开销需指定付款人，本版仅支持原已有开销。库存和财务历史禁止更正。").font(.caption)
                }
                Button("保存修改") { confirm = true }.disabled(!value.valid)
            }
            .navigationTitle("营业历史更正")
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog("确认更正原营业？",isPresented:$confirm,titleVisibility:.visible) {
                Button("确认保存") { if value.valid { onSave(value) } }
                Button("取消",role:.cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
