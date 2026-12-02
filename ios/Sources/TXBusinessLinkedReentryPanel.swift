import SwiftUI
import Foundation

struct TXBusinessLinkedReentryTarget: Codable, Equatable, Identifiable {
    struct Source: Codable, Equatable, Identifiable {
        let partner_sync_id: String
        let partner_name: String
        let natural_revision: Int64
        let previous_revision: Int64
        let following_revision: Int64
        let previous: [String]
        let following: [String]
        var wechat: String
        var alipay: String
        var cash: String
        var deduct_wechat: Bool
        var deduct_alipay: Bool
        var deduct_cash: Bool
        var id: String { partner_sync_id }
        var flags: [Bool] { [deduct_wechat,deduct_alipay,deduct_cash] }
        var raw: [Decimal]? { Self.numbers([wechat,alipay,cash]) }
        static func numbers(_ values: [String]) -> [Decimal]? {
            let parsed = values.compactMap { TXPurchaseHistoryLine.decimal($0, places: 2) }
            return values.count == 3 && parsed.count == 3 ? parsed : nil
        }
        var adjusted: [Decimal]? {
            guard let raw, let prev = Self.numbers(previous), let next = Self.numbers(following) else { return nil }
            let values = (0..<3).map { raw[$0] - (flags[$0] ? prev[$0] : 0) + next[$0] }
            return values.allSatisfy { $0 >= 0 && $0 <= 1000000 } && values.reduce(Decimal.zero,+) > 0 ? values : nil
        }
        var versionValid: Bool {
            UUID(uuidString: id)?.uuidString.lowercased() == id && !partner_name.isEmpty &&
                natural_revision > 1 && natural_revision < Int64(Int32.max) &&
                previous_revision >= 0 && previous_revision < Int64(Int32.max) &&
                following_revision >= 0 && following_revision < Int64(Int32.max) &&
                Self.numbers(previous) != nil && Self.numbers(following) != nil
        }
    }
    let record_sync_id: String
    let expected_row_version: Int64
    let store_sync_id: String
    let deletion_operation_id: String
    let expected_customer_cursor: Int64
    let store_name: String
    let expense: String
    let opening: String
    let closing: String
    var sources: [Source]
    var id: String { record_sync_id }
    var totals: [Decimal] {
        sources.compactMap(\.adjusted).reduce([Decimal.zero,0,0]) { a,b in zip(a,b).map { $0.0 + $0.1 } }
    }
    var revenue: Decimal { totals.reduce(Decimal.zero,+) }
    var profit: Decimal? {
        guard let e = TXPurchaseHistoryLine.decimal(expense, places: 2),
              let o = TXPurchaseHistoryLine.decimal(opening, places: 2),
              let c = TXPurchaseHistoryLine.decimal(closing, places: 2) else { return nil }
        return revenue+c-o-e
    }
    var baseValid: Bool {
        !id.isEmpty && id.count <= 80 && expected_row_version > 0 && expected_row_version < Int64.max &&
        UUID(uuidString: store_sync_id)?.uuidString.lowercased() == store_sync_id &&
        UUID(uuidString: deletion_operation_id) != nil && expected_customer_cursor >= 0 &&
        (1...12).contains(sources.count) && Set(sources.map(\.id)).count == sources.count &&
        sources.allSatisfy(\.versionValid)
    }
    var valid: Bool {
        baseValid && sources.allSatisfy { $0.adjusted != nil } && revenue <= 1000000 &&
        profit.map { abs($0) <= 1000000 } == true
    }
    static func equal(_ raw: JSONValue?, _ value: Decimal) -> Bool {
        guard let n = TXFundDataAdapter.number(raw) else { return false }
        return abs(n-NSDecimalNumber(decimal:value).doubleValue) < 0.000001
    }
    func matches(ledger: ReadOnlySnapshot, customer: CustomerReadSnapshot, cursor: Int64, date: String) -> Bool {
        let key = "store_daily_record|" + id
        return baseValid && ledger.records[key] == nil && ledger.versions[key] == expected_row_version &&
            cursor == expected_customer_cursor && sourceMatches(customer,date:date,restored:false)
    }
    func sourceMatches(_ customer: CustomerReadSnapshot, date: String, restored: Bool) -> Bool {
        guard baseValid, let day = BusinessDates.parse(date), BusinessDates.key(day) == date,
              let next = BusinessDates.calendar.date(byAdding: .day,value:1,to:day) else { return false }
        let events = Array(customer.events.values), followingDate = BusinessDates.key(next)
        func morningMatches(_ day: String, _ person: String, _ rev: Int64, _ amounts: [String]) -> Bool {
            let row = customer.events["OVERNIGHT|" + day + "|" + person]
            guard let wanted = Source.numbers(amounts) else { return false }
            switch TXBusinessOvernightReferencePolicy.morning(events,date:day,partner:person) {
            case .missing: return rev == 0 && row == nil && wanted.allSatisfy { $0 == 0 }
            case .invalid: return false
            case .recorded(let a):
                let values = [a.wechat,a.alipay,a.cash].map { Decimal($0 ?? 0)/100 }
                return row?.revision == rev && rev > 0 && values == wanted
            }
        }
        return sources.allSatisfy { s in
            guard let row = customer.events["NATURAL|" + date + "|" + s.id], !row.isDeleted,
                  row.revision == s.natural_revision + (restored ? 1 : 0),
                  row.payload["store_sync_id"]?.text == store_sync_id,
                  row.payload["date"]?.text == date, row.payload["partner_sync_id"]?.text == s.id,
                  morningMatches(date,s.id,s.previous_revision,s.previous),
                  morningMatches(followingDate,s.id,s.following_revision,s.following) else { return false }
            if !restored {
                return ["wechat","alipay","cash"].allSatisfy { Self.equal(row.payload[$0],0) &&
                    row.payload["saved_" + $0] == .null && row.payload["deduct_" + $0] == .bool(true) }
            }
            guard let raw = s.raw, let adjusted = s.adjusted else { return false }
            return ["wechat","alipay","cash"].enumerated().allSatisfy { index, channel in
                Self.equal(row.payload[channel],raw[index]) && Self.equal(row.payload["saved_" + channel],adjusted[index]) &&
                row.payload["deduct_" + channel] == .bool(s.flags[index])
            }
        }
    }
    func ledgerReadback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let row = snapshot.records["store_daily_record|" + id],
              row.rowVersion == expected_row_version + 1, row.payload["date"]?.text == date,
              row.payload["store_sync_id"]?.text == store_sync_id, let profit,
              Self.equal(row.payload["revenue"],revenue), Self.equal(row.payload["profit"],profit),
              zip(["wechat_income","alipay_income","cash_income"],totals).allSatisfy({ Self.equal(row.payload[$0.0],$0.1) }) else { return false }
        let splits = TestBusinessSplitInput.from(row)
        return splits.count == sources.count && sources.allSatisfy { s in
            guard let person = snapshot.records["partner|" + s.id],
                  let pid = AndroidNumericIdentity.exact(person.payload["id"]), let wanted = s.adjusted else { return false }
            let matches = splits.filter { $0.partnerID == pid && $0.partnerName == s.partner_name }
            guard matches.count == 1, let split = matches.first else { return false }
            return Source.numbers([split.wechat,split.alipay,split.cash]) == wanted
        }
    }
}

struct TXBusinessLinkedReentryPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    @State private var allowed = ""
    @State private var rows: [TXBusinessLinkedReentryTarget] = []
    @State private var selected: TXBusinessLinkedReentryTarget?
    @State private var message = ""
    @State private var working = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + date }
    private var formal: Bool { model.selectedBook?.name.hasPrefix("iOS_TEST_") != true }
    private var feature: String { model.linkedLifecycleFeature("business_linked_reentry") }
    private var eligible: Bool {
        model.v34LocalCandidate && model.cachedV33Allows(feature) &&
            model.selectedBook?.role.uppercased() == "OWNER"
    }
    private var active: Bool {
        eligible && allowed == key && !working && !model.isBusy && !model.isCustomerBusy && !model.isLedgerV33Busy &&
            !model.v33HasPending && model.errorMessage == nil
    }
    private func verify() async {
        let original = key
        allowed = ""; rows = []; selected = nil; message = ""
        if eligible, await model.v33Capability(feature), key == original, !Task.isCancelled { allowed = original }
    }
    private func load() {
        guard active else { return }
        let original = key, identity = scope, selectedDate = date
        working = true; rows = []; message = ""
        Task {
            defer { working = false }
            do {
                let result = try await model.v50ReentryCandidates(date:selectedDate,expectedScope:identity)
                guard key == original else { return }
                rows = result
                if result.isEmpty { message = "没有可安全重新录入的关联删除记录" }
            } catch { if key == original { message = error.localizedDescription } }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            if eligible && allowed == key {
                Button(formal ? "查询已删除营业" : "查询可重新录入的营业（测试）", action: load).disabled(!active)
                ForEach(rows) { item in
                    HStack {
                        Text(item.store_name)
                        Spacer()
                        Button("重新录入") { selected = item }.disabled(!active)
                    }
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
            }
        }
        .task(id: key + "|" + String(model.permissionRevision)) { await verify() }
        .sheet(item: $selected) { item in
            TXBusinessLinkedReentryEditor(target:item,date:date) { target in
                selected = nil
                guard active else { return }
                let identity = scope, original = key, selectedDate = date
                working = true
                Task {
                    let result = await model.v50SubmitReentry(target,date:selectedDate,expectedScope:identity)
                    working = false
                    if original == key { message = result; rows = [] }
                }
            }
        }
    }
}

private struct TXBusinessLinkedReentryEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State private var input: TXBusinessLinkedReentryTarget
    @State private var confirm = false
    let date: String
    let onSave: (TXBusinessLinkedReentryTarget) -> Void
    init(target: TXBusinessLinkedReentryTarget, date: String, onSave: @escaping (TXBusinessLinkedReentryTarget) -> Void) {
        _input = State(initialValue:target); self.date = date; self.onSave = onSave
    }
    private func field(_ name: String, value: Binding<String>, deduct: Binding<Bool>, previous: String, following: String) -> some View {
        VStack(alignment:.leading,spacing:4) {
            HStack {
                Text(name)
                TXFastNumericField(text:value,label:name).frame(height:32)
            }
            Toggle("扣减昨日凌晨 " + previous,isOn:deduct).font(.caption)
            Text("本次凌晨 " + following).font(.caption2).foregroundColor(.secondary)
        }
    }
    var body: some View {
        NavigationView {
            Form {
                Section(date + " · " + input.store_name) {
                    Text("沿用原收款人、营业时间、开销和估值；只修改自然日收款与扣减选项。")
                        .font(.caption)
                }
                ForEach($input.sources) { $s in
                    Section(s.partner_name) {
                        field("微信",value:$s.wechat,deduct:$s.deduct_wechat,previous:s.previous[0],following:s.following[0])
                        field("支付宝",value:$s.alipay,deduct:$s.deduct_alipay,previous:s.previous[1],following:s.following[1])
                        field("现金",value:$s.cash,deduct:$s.deduct_cash,previous:s.previous[2],following:s.following[2])
                        if let adjusted = s.adjusted { Text("实际收款 " + NSDecimalNumber(decimal:adjusted.reduce(Decimal.zero,+)).stringValue) }
                    }
                }
                Text("营业额 " + (input.valid ? NSDecimalNumber(decimal:input.revenue).stringValue : "待核对")).bold()
                Text("利润 " + (input.valid ? (input.profit.map { NSDecimalNumber(decimal:$0).stringValue } ?? "待核对") : "待核对"))
                Button("保存营业") { confirm = true }.disabled(!input.valid)
            }
            .navigationTitle("重新录入营业")
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog("确认重新录入原营业？",isPresented:$confirm,titleVisibility:.visible) {
                Button("确认保存") { if input.valid { onSave(input) } }
                Button("取消",role:.cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
