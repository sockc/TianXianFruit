import SwiftUI

/// Read-side routing only. A saved day is not a request to regenerate a
/// settlement using today's master data, rules or profit distribution.
enum TXSavedDailyReadPolicy {
    enum Mode: Equatable { case preview, saved, review }
    struct Result {
        let mode: Mode
        let parents: [SyncEvent]
        let funds: [SyncEvent]
        let transfers: [SyncEvent]
        let allocations: [SyncEvent]
        let note: String?
        var linkedTransferIDs: Set<String> {
            mode == .saved ? Set(transfers.map(\.syncId)) : []
        }
    }

    static func inspect(_ snapshot: ReadOnlySnapshot, date: String) -> Result {
        let all = snapshot.records.values.filter { !$0.isDeletion }
        let allParents = all.filter { $0.tableName == "daily_cash_settlement" }
        let parents = allParents.filter { $0.payload["date"]?.text == date }.sorted { $0.syncId < $1.syncId }
        let ids = Set(parents.compactMap { AndroidNumericIdentity.exact($0.payload["id"]) })
        let funds = all.filter {
            $0.tableName == "settlement_partner" &&
                ($0.payload["date"]?.text == date ||
                 AndroidNumericIdentity.exact($0.payload["settlement_id"]).map { ids.contains($0) } == true)
        }.sorted { $0.syncId < $1.syncId }
        let transfers = all.filter {
            guard $0.tableName == "settlement_transfer",
                  TXFundDataAdapter.number($0.payload["settlement_id"]) != 0 else { return false }
            return $0.payload["date"]?.text == date ||
                AndroidNumericIdentity.exact($0.payload["settlement_id"]).map { ids.contains($0) } == true
        }.sorted { $0.syncId < $1.syncId }
        let shares = all.filter {
            $0.tableName == "profit_distribution" && $0.payload["date"]?.text == date
        }.sorted { $0.syncId < $1.syncId }
        func result(_ mode: Mode, _ note: String? = nil) -> Result {
            Result(mode: mode, parents: parents, funds: funds, transfers: transfers, allocations: shares, note: note)
        }
        if parents.isEmpty && funds.isEmpty && transfers.isEmpty { return result(.preview) }
        guard parents.count == 1, let parent = parents.first,
              let id = AndroidNumericIdentity.exact(parent.payload["id"]),
              allParents.filter({ AndroidNumericIdentity.exact($0.payload["id"]) == id }).count == 1 else {
            return result(.review, "日结主记录缺失或身份重复；只展示原始记录，不重新计算。")
        }
        func linked(_ event: SyncEvent) -> Bool {
            event.payload["date"]?.text == date &&
            AndroidNumericIdentity.exact(event.payload["settlement_id"]) == id
        }
        let partnerIDs = funds.compactMap { AndroidNumericIdentity.exact($0.payload["partner_id"]) }
        guard funds.allSatisfy(linked), transfers.allSatisfy(linked),
              partnerIDs.count == funds.count, Set(partnerIDs).count == funds.count,
              transfers.allSatisfy({ event in
                  let p = event.payload
                  guard let from = AndroidNumericIdentity.exact(p["from_partner_id"]),
                        let to = AndroidNumericIdentity.exact(p["to_partner_id"]), from != to,
                        let amount = TXFundDataAdapter.number(p["amount"]),
                        let paid = TXFundDataAdapter.number(p["settled_amount"]),
                        amount >= 0, paid >= 0, paid <= amount + 0.005 else { return false }
                  return p["settlement_kind"]?.text.uppercased() == "DAILY"
              }) else {
            return result(.review, "日结子记录归属或转账登记存在异常；保留原始记录，需核对。")
        }
        let missingMoney = ["revenue", "purchase_cost", "expense", "profit"].contains {
            TXFundDataAdapter.number(parent.payload[$0]) == nil
        }
        return result(.saved, missingMoney ? "部分原始金额未同步；缺失值不按零处理。" : nil)
    }

    static func amount(_ event: SyncEvent, _ field: String) -> String {
        guard let value = TXFundDataAdapter.number(event.payload[field]) else { return "待核对" }
        return value.formatted(.number.precision(.fractionLength(0...2)))
    }

    static func recordedStatus(_ event: SyncEvent) -> String {
        switch TXFundDataAdapter.number(event.payload["status"]) {
        case 0: return "未结算（原始状态）"
        case 1: return "已结算（原始状态）"
        case 2: return "部分结算（原始状态）"
        default: return "原始状态待核对"
        }
    }
}

/// The existing preview and write actions are not modified. They are entered
/// deliberately for a saved day, rather than being run automatically.
struct TXSavedDailyReadRouter: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    @State private var showCalculation = false

    var body: some View {
        let saved = TXSavedDailyReadPolicy.inspect(model.snapshot, date: date)
        if saved.mode == .preview {
            TXDailySettlement092Panel(date: date)
        } else {
            VStack(alignment: .leading, spacing: 7) {
                TXSavedDailyReadPanel(result: saved)
                if saved.mode == .saved {
                    DisclosureGroup("重新核对／计算（原结算流程）", isExpanded: $showCalculation) {
                        if showCalculation {
                            TXDailySettlement092Panel(date: date)
                        }
                    }.font(.caption)
                } else if model.v33HasPending {
                    // Recovery stays accessible even when the saved data is ambiguous.
                    Button("核对原结算操作") {
                        Task { _ = await model.v33Recover() }
                    }.disabled(model.isLedgerV33Busy || model.isBusy)
                }
            }
        }
    }
}

private struct TXSavedDailyReadPanel: View {
    let result: TXSavedDailyReadPolicy.Result

    private func amount(_ title: String, _ event: SyncEvent, _ field: String) -> some View {
        HStack {
            Text(title).font(.caption).foregroundColor(.secondary)
            Spacer()
            Text(TXSavedDailyReadPolicy.amount(event, field)).font(.caption.bold()).monospacedDigit()
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(result.mode == .saved ? "已保存日结" : "历史日结待核对").font(.subheadline.bold())
            Text("读取原始日结及登记记录，不按当前规则重新分配。")
                .font(.caption2).foregroundColor(.secondary)
            if let note = result.note {
                Label(note, systemImage: "exclamationmark.triangle").font(.caption).foregroundColor(.orange)
            }
            ForEach(result.parents, id: \.syncId) { row in
                VStack(alignment: .leading, spacing: 5) {
                    amount("营业额", row, "revenue")
                    amount("采购金额", row, "purchase_cost")
                    amount("费用", row, "expense")
                    amount("总利润", row, "profit")
                    Text(TXSavedDailyReadPolicy.recordedStatus(row)).font(.caption2).foregroundColor(.secondary)
                }
            }
            Divider()
            Text("实际利润分配").font(.subheadline.bold())
            if result.allocations.isEmpty {
                Text("未同步独立利润分配明细，保留已保存的日结与合伙人资金份额。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            ForEach(result.allocations, id: \.syncId) { row in
                amount(row.payload["partner_name"]?.text ?? "合伙人待核对", row, "allocated_profit")
            }
            Divider()
            Text("已保存资金轧差").font(.subheadline.bold())
            if result.funds.isEmpty {
                Text("没有已同步的合伙人资金明细。").font(.caption2).foregroundColor(.secondary)
            }
            ForEach(result.funds, id: \.syncId) { row in
                DisclosureGroup {
                    amount("实际收款", row, "revenue_received")
                    amount("采购垫付", row, "purchase_paid")
                    amount("费用垫付", row, "expense_paid")
                    amount("原利润份额", row, "profit_share")
                    amount("应留存", row, "should_keep")
                } label: {
                    amount(row.payload["partner_name"]?.text ?? "合伙人待核对", row, "balance")
                }
            }
            Divider()
            Text("原始当日转账方案").font(.subheadline.bold())
            if result.transfers.isEmpty {
                Text("未同步当日转账明细，不据此判断已结清。").font(.caption2).foregroundColor(.secondary)
            }
            ForEach(result.transfers, id: \.syncId) { row in
                VStack(alignment: .leading, spacing: 3) {
                    Text((row.payload["from_partner_name"]?.text ?? "待核对") + " → " +
                         (row.payload["to_partner_name"]?.text ?? "待核对")).font(.caption.bold())
                    amount("方案金额", row, "amount")
                    amount("已登记金额", row, "settled_amount")
                }
            }
            Text("原始状态和登记金额不等于跨日有效结清状态；周期结清请查看资金余额及结算记录。")
                .font(.caption2).foregroundColor(.secondary)
        }
        .padding(8)
        .background(Color(UIColor.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 8))
    }
}
