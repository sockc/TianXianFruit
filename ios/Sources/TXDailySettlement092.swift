import SwiftUI
import UIKit

/// Independent, read-only daily settlement preview. Android generateCashSettlement
/// uses saved allocated profits (not effective cumulative-balance profit shares).
/// The plan is constrained to the settlement center; it never mutates a ledger.
enum TXDailySettlement092Policy {
    struct Row: Identifiable {
        let id: Int64
        let name: String
        let purchase: Double
        let expense: Double
        let receipt: Double
        let profit: Double
        let keep: Double
        let balance: Double
        let center: Bool
    }
    struct Transfer: Identifiable {
        let id: Int64
        let from: String
        let to: String
        let amount: Double
    }
    struct Report {
        let date: String
        let revenue: Double
        let purchase: Double
        let expense: Double
        let profit: Double
        let inventoryDelta: Double
        let rows: [Row]
        let transfers: [Transfer]
        let blocker: String?
    }
    private struct Block: Error {
        let message: String
        init(_ message: String) { self.message = message }
    }
    private struct Person {
        let syncID: String
        let name: String
        let enabled: Bool
    }
    private struct Rule {
        let person: Int64
        let order: Int64
        let ratio: Double
        let center: Bool
    }
    private struct Flow {
        var purchase = 0.0
        var expense = 0.0
        var receipt = 0.0
        var profit = 0.0
    }
    private static func number(_ raw: JSONValue?) -> Double? {
        TXFundDataAdapter.number(raw)
    }

    static func evaluate(_ snapshot: ReadOnlySnapshot, date: String) -> Report {
        do { return try calculate(snapshot, date: date) }
        catch {
            return Report(date: date, revenue: 0, purchase: 0, expense: 0, profit: 0,
                          inventoryDelta: 0, rows: [], transfers: [],
                          blocker: (error as? Block)?.message ?? "当日数据不完整")
        }
    }

    /// Match the current Android UI's per-partner daily fund registration.
    /// This is not an independently settled purchase flag.
    struct PurchaseProgress: Identifiable {
        let id: String
        let name: String
        let purchase: Double
        let need: Double
        let registered: Double
        var remaining: Double { max(0, TXFundAccumulator.roundMoney(need - registered)) }
    }

    static func purchaseProgress(_ snapshot: ReadOnlySnapshot, date: String) -> [PurchaseProgress]? {
        let all = Array(snapshot.records.values)
        let parents = all.filter { $0.tableName == "daily_cash_settlement" &&
            $0.payload["date"]?.text == date }
        guard parents.count == 1, let parent = parents.first,
              let parentID = AndroidNumericIdentity.exact(parent.payload["id"]),
              AndroidNumericIdentity.unique(parent, in: all) else { return nil }
        let children = all.filter { $0.tableName == "settlement_partner" &&
            $0.payload["date"]?.text == date }
        let transfers = all.filter { $0.tableName == "settlement_transfer" &&
            $0.payload["date"]?.text == date }
        var paid: [(Int64, Int64, Double)] = []
        for e in transfers {
            let p = e.payload
            if number(p["settlement_id"]) == 0 { continue }
            guard AndroidNumericIdentity.exact(p["settlement_id"]) == parentID,
                  let from = AndroidNumericIdentity.exact(p["from_partner_id"]),
                  let to = AndroidNumericIdentity.exact(p["to_partner_id"]),
                  let amount = number(p["amount"]), let registered = number(p["settled_amount"]),
                  amount >= 0, registered >= 0, registered <= amount + 0.005 else { return nil }
            paid.append((from, to, registered))
        }
        var result: [PurchaseProgress] = []
        var seen = Set<Int64>()
        for e in children {
            let p = e.payload
            guard AndroidNumericIdentity.exact(p["settlement_id"]) == parentID,
                  let id = AndroidNumericIdentity.exact(p["partner_id"]),
                  seen.insert(id).inserted,
                  let purchase = number(p["purchase_paid"]), purchase >= 0,
                  let balance = number(p["balance"]) else { return nil }
            if purchase <= 0.005 { continue }
            let related = paid.filter { balance >= 0 ? $0.1 == id : $0.0 == id }
            result.append(PurchaseProgress(id: e.syncId, name: p["partner_name"]?.text ?? "未知",
                purchase: purchase, need: abs(balance),
                registered: TXFundAccumulator.roundMoney(related.reduce(0) { $0 + $1.2 })))
        }
        return children.isEmpty ? nil : result.sorted { $0.id < $1.id }
    }

    private static func calculate(_ snapshot: ReadOnlySnapshot, date: String) throws -> Report {
        let all = Array(snapshot.records.values)
        let events = all.filter { $0.payload["date"]?.text == date }
        var people: [Int64: Person] = [:]
        func required(_ p: [String: JSONValue], _ k: String) throws -> Double {
            guard let x = number(p[k]) else { throw Block("缺少或无效金额字段：" + k) }
            return x
        }
        func identity(_ p: [String: JSONValue], _ k: String) throws -> Int64 {
            guard let id = AndroidNumericIdentity.exact(p[k]) else {
                throw Block("缺少有效身份字段：" + k)
            }
            return id
        }
        for e in all where e.tableName == "partner" {
            let p = e.payload
            let id = try identity(p, "id")
            let name = p["name"]?.text ?? ""
            guard people[id] == nil, !name.isEmpty, let enabled = number(p["enabled"]),
                  enabled == 0 || enabled == 1 else {
                throw Block("合伙人身份重复或状态缺失")
            }
            people[id] = Person(syncID: e.syncId, name: name, enabled: enabled == 1)
        }
        guard !people.isEmpty else { throw Block("未同步合伙人主数据") }
        guard let historicalNames = TXHistoricalPartnerNames.index(all) else {
            throw Block("合伙人历史名称归属无法核对")
        }
        func partner(_ p: [String: JSONValue], _ key: String, _ nameKey: String) throws -> Int64 {
            let id = try identity(p, key)
            guard let person = people[id] else { throw Block("合伙人引用无法唯一关联：" + key) }
            if let name = p[nameKey]?.text, !name.isEmpty, name != person.name,
               historicalNames[id]?.contains(name) != true {
                throw Block("合伙人身份与名称不一致：" + name)
            }
            return id
        }

        var rules: [Rule] = []
        var seenRules = Set<Int64>()
        for e in all where e.tableName == "profit_rule" {
            let p = e.payload
            let id = try identity(p, "partner_id")
            guard let person = people[id] else { throw Block("利润规则合伙人缺失") }
            if !person.enabled { continue }
            let order = try identity(p, "id")
            guard seenRules.insert(id).inserted else { throw Block("同一合伙人存在多份利润规则") }
            let ratio = try required(p, "percent") / 100
            guard ratio >= 0 else { throw Block("利润比例异常") }
            guard let marker = TXFundDataAdapter.settlementCenterMarker(p["is_settlement_center"])
            else { throw Block("资金中心标记无效，请核对利润分配设置") }
            rules.append(Rule(person: id, order: order, ratio: ratio, center: marker == 1))
        }
        guard Set(rules.map(\.order)).count == rules.count else { throw Block("利润规则ID重复") }
        rules.sort { $0.person < $1.person }
        let explicit = rules.filter(\.center).max { $0.order < $1.order }
        let center = explicit?.person ?? rules.min { $0.order < $1.order }?.person ??
            people.keys.sorted().first { people[$0]?.enabled == true }


        guard let center, let centerName = people[center]?.name else {
            throw Block("请先设置资金中心")
        }
        let daily = events.filter { $0.tableName == "daily_cash_settlement" }
        guard daily.count <= 1 else { throw Block("当日存在重复日结快照") }
        // Even a transfer with an uncertain parent must never be ignored.
        for e in events where e.tableName == "settlement_transfer" {
            let p = e.payload
            guard let parent = number(p["settlement_id"]),
                  let paid = number(p["settled_amount"]), paid >= 0 else {
                throw Block("当日转账记录不完整")
            }
            if parent != 0 && paid > 0.005 {
                throw Block("当天已有实际结算登记，请查看原保存方案，不重新生成")
            }
            if parent != 0 {
                guard let d = daily.first,
                      let parentID = AndroidNumericIdentity.exact(p["settlement_id"]),
                      AndroidNumericIdentity.exact(d.payload["id"]) == parentID else {
                    throw Block("当日转账父记录不明确")
                }
            }
        }
            var flows: [Int64: Flow] = [:]
            var revenue = 0.0, opening = 0.0, closing = 0.0, purchase = 0.0, expense = 0.0
            for e in events where e.tableName == "purchase_order" {
                let p = e.payload
                let amount = try required(p, "total_cost")
                let id = try partner(p, "buyer_id", "buyer_name")
                purchase += amount
                flows[id, default: Flow()].purchase += amount
            }
            for e in events where e.tableName == "store_daily_record" {
                let p = e.payload
                let savedRevenue = try required(p, "revenue")
                let cost = try required(p, "expense")
                revenue += savedRevenue
                expense += cost
                opening += try required(p, "opening_stock_value")
                closing += try required(p, "stock_left_value")
                if cost > 0 {
                    let id = try partner(p, "expense_payer_id", "expense_payer_name")
                    flows[id, default: Flow()].expense += cost
                    }
                var attributed = 0.0
                var splits: [[String: JSONValue]] = []
                if let raw = p["receipt_splits_json"]?.text, !raw.isEmpty {
                    guard let data = raw.data(using: .utf8),
                          let decoded = try? JSONDecoder().decode([[String: JSONValue]].self, from: data)
                    else { throw Block("逐人收款明细无法解析：" + date) }
                    splits = decoded
                }
                if !splits.isEmpty {
                    for split in splits {
                        let channels = try ["wechat_income", "alipay_income", "cash_income"]
                            .map { try required(split, $0) }
                        let channelTotal = TXFundAccumulator.roundMoney(channels.map {
                            TXFundAccumulator.roundMoney($0)
                        }.reduce(0, +))
                        let amount = channelTotal > 0.005 ? channelTotal :
                            TXFundAccumulator.roundMoney(try required(split, "amount"))
                        if amount <= 0.005 { continue }
                        let id = try partner(split, "partner_id", "partner_name")
                        flows[id, default: Flow()].receipt += amount
                        attributed += amount
                            }
                } else {
                    for channel in ["wechat", "alipay", "cash"] {
                        let amount = try required(p, channel + "_income")
                        if abs(amount) <= 0.005 { continue }
                        guard p[channel + "_collector_name"]?.text != "多人收款" else {
                            throw Block("旧版多人收款缺少逐人明细：" + date)
                        }
                        let id = try partner(p, channel + "_collector_id", channel + "_collector_name")
                        flows[id, default: Flow()].receipt += amount
                        attributed += amount
                            }
                }
                guard abs(attributed - savedRevenue) < 0.005 else {
                    throw Block("逐人收款合计与营业额不符：" + date)
                }
            }


        let round = TXFundAccumulator.roundMoney
        let actual = revenue + closing - opening - purchase - expense
        let delta = round(closing - opening)
        func report(_ blocker: String?, _ rows: [Row] = [],
                    _ transfers: [Transfer] = []) -> Report {
            Report(date: date, revenue: revenue, purchase: purchase, expense: expense,
                   profit: actual, inventoryDelta: delta, rows: rows,
                   transfers: transfers, blocker: blocker)
        }
        guard revenue > 0 else { return report("当天还没有营业额") }
        let distributions = events.filter { $0.tableName == "profit_distribution" }
        guard !distributions.isEmpty || abs(actual) <= 0.005 else {
            return report(actual < 0 ? "请先保存当天亏损分担" : "请先保存当天利润分配")
        }
        guard abs(delta) <= 0.01 else {
            return report("开摊／收摊库存估值不同，安卓当日现金结清要求库存差为0")
        }
        var seen = Set<Int64>()
        for e in distributions {
            let p = e.payload
            let id = try partner(p, "partner_id", "partner_name")
            guard seen.insert(id).inserted else { return report("当天利润分配重复，需先核对") }
            flows[id, default: Flow()].profit = try required(p, "allocated_profit")
        }
        if flows[center] == nil { flows[center] = Flow() }
        let rows = try flows.keys.sorted().map { id -> Row in
            guard let f = flows[id], let person = people[id] else {
                throw Block("合伙人身份未确认")
            }
            let keep = round(f.purchase + f.expense + f.profit)
            return Row(id: id, name: person.name, purchase: f.purchase,
                       expense: f.expense, receipt: f.receipt, profit: f.profit,
                       keep: keep, balance: round(keep - f.receipt), center: id == center)
        }
        let total = round(rows.reduce(0) { $0 + $1.balance })
        guard abs(total) <= 0.01 else {
            return report("资金差额未轧平：" + total.formatted(.number.precision(.fractionLength(2))), rows)
        }
        let transfers = rows.filter { !$0.center && abs($0.balance) > 0.005 }.map { row in
            Transfer(id: row.id, from: row.balance > 0 ? centerName : row.name,
                     to: row.balance > 0 ? row.name : centerName, amount: round(abs(row.balance)))
        }
        return report(nil, rows, transfers)
    }
}

struct TXDailySettlement092Panel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    @State private var result: TXDailySettlement092Policy.Report?
    @State private var resultKey = ""
    @State private var showRows = true
    @State private var showRowDetails = false
    @State private var showCostDetails = false
    @State private var showTransfers = true
    @State private var showPreviewNotes = false
    @State private var sharePayload: TXDailyPreviewShare?
    @State private var shareError = ""

    private var previewKey: String {
        [model.account?.username ?? "", model.selectedBookID ?? "", date,
         String(model.currentCursor), String(model.lastSyncAt?.timeIntervalSince1970 ?? 0),
         String(model.isUsingCachedAuthorization), String(model.errorMessage != nil),
         String(model.isBusy)].joined(separator: "|")
    }

    private var currentResult: TXDailySettlement092Policy.Report? {
        guard resultKey == previewKey, !model.isUsingCachedAuthorization,
              model.errorMessage == nil, !model.isBusy else { return nil }
        return result
    }

    private func calculatePreview() {
        result = nil; resultKey = ""
        guard !model.isBusy, model.lastSyncAt != nil, !model.isUsingCachedAuthorization,
              model.errorMessage == nil else { return }
        result = TXDailySettlement092Policy.evaluate(model.snapshot, date: date)
        resultKey = previewKey
    }

    // Display only a uniquely matched saved share, never infer from rounded money.
    private func savedRatio(_ partnerID: Int64) -> String? {
        let matches = model.snapshot.records.values.filter {
            $0.tableName == "profit_distribution" && !$0.isDeletion &&
            $0.payload["date"]?.text == date &&
            AndroidNumericIdentity.exact($0.payload["partner_id"]) == partnerID
        }
        guard matches.count == 1, let ratio = matches[0].payload["ratio"]?.decimal,
              ratio.isFinite, ratio >= 0, ratio <= 1 else { return nil }
        return (ratio * 100).formatted(.number.precision(.fractionLength(0...2))) + "%"
    }

    private func shareText(_ report: TXDailySettlement092Policy.Report) -> String {
        func money(_ amount: Double) -> String {
            amount.formatted(.number.precision(.fractionLength(0...2)))
        }
        var lines = [
            "天鲜账本 · 当日结算预览",
            report.date,
            "营业额 " + money(report.revenue) + "  进货 " + money(report.purchase) + "  利润 " + money(report.profit),
            "费用 " + money(report.expense) + "  库存估值差 " + money(report.inventoryDelta),
            "", "已保存利润份额"
        ]
        for row in report.rows {
            let ratio = savedRatio(row.id).map { "（" + $0 + "）" } ?? ""
            lines.append(row.name + ratio + "  " + (row.profit > 0 ? "+" : "") + money(row.profit))
        }
        lines += ["", "资金轧差（只读预览）"]
        for row in report.rows {
            lines.append(row.name + "  " + (row.balance > 0 ? "+" : "") + money(row.balance))
        }
        if !report.transfers.isEmpty {
            lines += ["", "预览转账方案"]
            for transfer in report.transfers {
                lines.append(transfer.from + " → " + transfer.to + "  " + money(transfer.amount))
            }
        }
        lines += ["", "此为只读结算预览，不代表转账已登记或资金已结清。"]
        return lines.joined(separator: "\n")
    }

    private func sharePreview(asImage: Bool) {
        shareError = ""
        guard let report = currentResult, report.blocker == nil else { return }
        let text = shareText(report)
        if asImage {
            guard let image = TXDailyPreviewShare.render(text) else {
                shareError = "内容过长，无法生成图片，请使用分享文本。"
                return
            }
            sharePayload = TXDailyPreviewShare(items: [image])
        } else {
            sharePayload = TXDailyPreviewShare(items: [text])
        }
    }

    private var shareButtons: some View {
        HStack(spacing: 8) {
            Button { sharePreview(asImage: true) } label: {
                Text("分享图片").font(.subheadline.bold()).frame(maxWidth: .infinity, minHeight: 32)
            }.buttonStyle(.bordered)
            Button { sharePreview(asImage: false) } label: {
                Text("分享文本").font(.subheadline.bold()).frame(maxWidth: .infinity, minHeight: 32)
            }.buttonStyle(.bordered)
        }.disabled(currentResult == nil || currentResult?.blocker != nil)
    }

    private func amount(_ name: String, _ value: Double) -> some View {
        HStack {
            Text(name).foregroundColor(.secondary)
            Spacer()
            Text(value.formatted(.number.precision(.fractionLength(2))))
                .fontWeight(.semibold)
                .foregroundColor(value < 0 ? .red : .primary)
                .lineLimit(1).minimumScaleFactor(0.7)
        }.font(.caption)
    }

    private func sectionTitle(_ label: String) -> some View {
        Text(label).font(.subheadline.bold())
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func transferLine(_ transfer: TXDailySettlement092Policy.Transfer) -> some View {
        HStack(spacing: 6) {
            Text(transfer.from).font(.caption.bold())
                .lineLimit(2)
            Image(systemName: "arrow.right").font(.caption2).foregroundColor(.secondary)
            Text(transfer.to).font(.caption.bold())
                .lineLimit(2)
            Spacer(minLength: 3)
            Text(transfer.amount.formatted(.number.precision(.fractionLength(2))))
                .font(.subheadline.bold()).monospacedDigit().foregroundColor(TXTheme.primary)
                .lineLimit(1).minimumScaleFactor(0.65)
        }
        .padding(.vertical, 4)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if model.v69DedicatedTestBook {
                Text("当日结算").font(.subheadline.bold())
                Text("专用日期规则账本：先在线核对营业日比例与资金中心。旧规则轧差预览和分享暂不显示；已保存的日结与实际转账记录仍按原记录查看。")
                    .font(.caption2).foregroundColor(.secondary)
                TXLedgerV33DailyActions(date: date)
            } else {
            HStack(spacing: 5) {
                Text("当日结算预览").font(.subheadline.bold())
                Spacer()
                Button("重新核对", action: calculatePreview)
                .font(.caption.bold())
                .buttonStyle(.bordered)
                .disabled(model.isBusy || model.lastSyncAt == nil || model.isUsingCachedAuthorization || model.errorMessage != nil)
            }
            Text("只读计算 · 不写入结算记录")
                .font(.caption2).foregroundColor(.secondary)
            if let result = currentResult {
                if result.blocker == nil || result.revenue > 0 {
                    HStack(spacing: 5) {
                        TXCompactMetric(title: "营业额", value: result.revenue.formatted(.number.precision(.fractionLength(2))), tint: .green)
                        TXCompactMetric(title: "进货", value: result.purchase.formatted(.number.precision(.fractionLength(2))), tint: .purple)
                        TXCompactMetric(title: "利润", value: result.profit.formatted(.number.precision(.fractionLength(2))), tint: .orange)
                    }
                    DisclosureGroup("费用与库存估值差", isExpanded: $showCostDetails) {
                        amount("费用", result.expense)
                        amount("库存估值差", result.inventoryDelta)
                    }.font(.caption2)
                }
                if let blocker = result.blocker {
                    Label(blocker, systemImage: "exclamationmark.triangle")
                        .font(.caption).foregroundColor(.orange)
                }
                shareButtons
                if !shareError.isEmpty { Text(shareError).font(.caption).foregroundColor(.orange) }
                if result.blocker == nil && !result.rows.isEmpty {
                    Divider()
                    sectionTitle("利润分配（已保存份额）")
                    ForEach(result.rows) { row in
                        HStack(spacing: 6) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(row.name).font(.subheadline.bold())
                                if let ratio = savedRatio(row.id) {
                                    Text(ratio).font(.caption).foregroundColor(.secondary)
                                }
                            }
                            Spacer(minLength: 3)
                            Text((row.profit > 0 ? "+" : "") + row.profit.formatted(.number.precision(.fractionLength(0...2))))
                                .font(.subheadline.bold())
                                .foregroundColor(row.profit < 0 ? .red : TXTheme.primary)
                                .lineLimit(1).minimumScaleFactor(0.7)
                        }
                        .padding(10)
                        .background(Color(UIColor.secondarySystemFill), in: RoundedRectangle(cornerRadius: 10))
                    }
                }
                if !result.rows.isEmpty {
                    Divider()
                    DisclosureGroup(isExpanded: $showRows) {
                        ForEach(result.rows) { row in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack {
                                    Text(row.name).font(.subheadline.bold())
                                    if row.center {
                                        Text("资金中心").font(.caption2).foregroundColor(.secondary)
                                    }
                                    Spacer(minLength: 3)
                                    Text(row.balance.formatted(.number.precision(.fractionLength(2))))
                                        .font(.subheadline.bold())
                                        .foregroundColor(row.balance < 0 ? .red : TXTheme.primary)
                                        .lineLimit(1).minimumScaleFactor(0.65)
                                }
                                if showRowDetails {
                                    amount("收款", row.receipt)
                                    amount("采购垫付", row.purchase)
                                    amount("费用垫付", row.expense)
                                    amount("已存利润份额", row.profit)
                                    amount("应留存", row.keep)
                                }
                                if row.id != result.rows.last?.id { Divider() }
                            }
                        }
                        Button(showRowDetails ? "收起轧差明细" : "查看轧差明细") { showRowDetails.toggle() }
                            .font(.caption)
                    } label: { Text("合伙人资金轧差").font(.subheadline.bold()) }
                }
                if result.blocker == nil {
                    Divider()
                    DisclosureGroup(isExpanded: $showTransfers) {
                        if result.transfers.isEmpty {
                            Text("当前预览无资金中心转账需求").font(.caption)
                        }
                        ForEach(result.transfers) { t in
                            transferLine(t)
                            if t.id != result.transfers.last?.id { Divider() }
                        }
                    } label: { Text("最少转账方案 · \(result.transfers.count)笔").font(.subheadline.bold()) }
                    Text("预览方案，不代表已结清或已保存。")
                        .font(.caption2).foregroundColor(.secondary)
                }
            }
            if let progress = TXDailySettlement092Policy.purchaseProgress(model.snapshot, date: date),
               !progress.isEmpty {
                DisclosureGroup {
                    ForEach(progress) { row in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(row.name).font(.caption.bold())
                            amount("采购垫付", row.purchase)
                            amount("当日资金已登记", row.registered)
                            amount("当日资金未登记", row.remaining)
                            Text(row.remaining <= 0.005 ? "当日资金原始方案无剩余" :
                                (row.registered <= 0.005 ? "当日资金未登记" : "当日资金部分登记"))
                                .font(.caption2).foregroundColor(.secondary)
                        }
                    }
                } label: { Text("采购垫付与当日资金登记").font(.caption.bold()) }
            }
            Divider()
            TXLedgerV33DailyActions(date: date)
            DisclosureGroup("结算说明", isExpanded: $showPreviewNotes) {
                Text("采购垫付随当日转账逐笔结算；不会单独推断采购款已结清。")
                    .font(.caption2).foregroundColor(.secondary)
            }.font(.caption2)
            }
        }
        .padding(8)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 8))
        .task(id: previewKey) {
            showRowDetails = false
            shareError = ""
            if !model.v69DedicatedTestBook { calculatePreview() }
        }
        .sheet(item: $sharePayload) { payload in
            TXDailyPreviewActivity(items: payload.items)
        }
    }

    private func tile(_ label: String, _ value: Double) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(label).font(.caption2).foregroundColor(.secondary)
            Text(value.formatted(.number.precision(.fractionLength(2))))
                .font(.subheadline.bold()).lineLimit(1).minimumScaleFactor(0.6)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Presentation-only share content; no ledger mutation or server call.
private struct TXDailyPreviewShare: Identifiable {
    let id = UUID()
    let items: [Any]

    static func render(_ text: String) -> UIImage? {
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineSpacing = 6
        let content = NSAttributedString(string: text, attributes: [
            .font: UIFont.systemFont(ofSize: 20),
            .foregroundColor: UIColor.black,
            .paragraphStyle: paragraph
        ])
        let width: CGFloat = 620
        let options: NSStringDrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]
        let bounds = content.boundingRect(with: CGSize(width: width, height: 10000), options: options, context: nil)
        guard bounds.height.isFinite, bounds.height < 9800 else { return nil }
        let size = CGSize(width: width + 48, height: max(120, ceil(bounds.height) + 48))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            content.draw(with: CGRect(x: 24, y: 24, width: width, height: ceil(bounds.height) + 2),
                         options: options, context: nil)
        }
    }
}

private struct TXDailyPreviewActivity: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
