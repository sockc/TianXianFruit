import Foundation
import SwiftUI

/// Display-only receipt totals. Uses the same strict cents parser as business
/// upload. No settlement or cross-midnight deduction is performed here.
struct TXBusinessReceiptTotals: Equatable {
    let wechat: Int64
    let alipay: Int64
    let cash: Int64
    var combined: Int64 { wechat + alipay + cash }
}

enum TXBusinessReceiptPolicy {
    static func summary(_ lines: [BusinessCollectorDraftLine]) -> TXBusinessReceiptTotals? {
        guard !lines.isEmpty,
              let amounts = try? BusinessCollectorDraftPolicy.totals(lines) else { return nil }
        return TXBusinessReceiptTotals(
            wechat: amounts.wechat, alipay: amounts.alipay, cash: amounts.cash
        )
    }

    static func individual(_ line: BusinessCollectorDraftLine) -> Int64? {
        summary([line])?.combined
    }
}

/// Input proportions match the Android business form: channel amounts on
/// one row, numeric pad, right-aligned values, multi-collector breakdowns.
struct TXReceiptChannelInput: View {
    let label: String
    @Binding var value: String
    var compact: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: compact ? 2 : 5) {
            Text(label).font(.caption2).foregroundColor(.secondary)
            TXFastNumericField(text: $value, label: label + "收款金额",
                               distinguishEmpty: compact)
                .frame(height: compact ? TXCoreLayout.compactFieldHeight : 36)
        }.frame(maxWidth: .infinity)
    }
}

/// Business-only clock control. Confirming changes the existing HH:mm binding;
/// opening or cancelling the picker never rewrites a draft or its date.
struct TXBusinessClockInput: View {
    let label: String
    @Binding var value: String
    let fallback: String
    @State private var showing = false
    @State private var picked = Date()

    private var calendar: Calendar { BusinessDates.calendar }
    private func seed() {
        let initial = BusinessCollectorDraftPolicy.validClock(value) ? value : fallback
        let parts = initial.split(separator: ":").compactMap { Int($0) }
        guard parts.count == 2 else { picked = Date(); return }
        picked = calendar.date(bySettingHour: parts[0], minute: parts[1], second: 0, of: Date()) ?? Date()
    }

    var body: some View {
        Button {
            seed()
            showing = true
        } label: {
            Text(value.isEmpty ? fallback : value)
                .font(.subheadline.monospacedDigit())
                .foregroundColor(value.isEmpty ? .secondary : .primary)
                .frame(minWidth: 54, minHeight: 34)
                .background(Color(UIColor.systemBackground), in: RoundedRectangle(cornerRadius: 6))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityValue(value.isEmpty ? "未填写" : value)
        .sheet(isPresented: $showing) {
            NavigationView {
                VStack {
                    DatePicker(label, selection: $picked, displayedComponents: .hourAndMinute)
                        .datePickerStyle(.wheel)
                        .labelsHidden()
                        .environment(\.locale, Locale(identifier: "en_GB"))
                        .environment(\.calendar, calendar)
                        .environment(\.timeZone, calendar.timeZone)
                    Spacer()
                }
                .navigationTitle(label)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showing = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("确定") {
                            let components = calendar.dateComponents([.hour, .minute], from: picked)
                            if let hour = components.hour, let minute = components.minute {
                                value = String(format: "%02d:%02d", hour, minute)
                            }
                            showing = false
                        }
                    }
                }
            }
            .navigationViewStyle(.stack)
        }
    }
}

/// Android AppUi.kt business contribution: revenue + closing - opening - expense.
/// Display-only; never used to generate or alter settlements.
enum TXBusinessContributionPolicy {
    static func amount(_ value: JSONValue?) -> Decimal? {
        guard let n = TXFundDataAdapter.number(value), n.isFinite,
              n >= 0, n <= 1_000_000_000,
              abs(n * 100 - (n * 100).rounded()) < 0.00001 else { return nil }
        return Decimal(Int64((n * 100).rounded())) / 100
    }
    static func contribution(revenue: Decimal, expense: String,
                             payload: [String: JSONValue]) -> String? {
        guard let e = TXPurchaseHistoryLine.decimal(expense, places: 2), e >= 0,
              let o = amount(payload["opening_stock_value"]), let c = amount(payload["stock_left_value"])
        else { return nil }
        return NSDecimalNumber(decimal: revenue + c - o - e).stringValue
    }
    static func sharedPurchase(date: String, records: [SyncEvent]) -> Decimal? {
        var total = Decimal.zero
        for row in records where row.tableName == "purchase_order" && !row.isDeletion {
            guard let day = row.payload["date"]?.text, BusinessDates.parse(day) != nil else { return nil }
            guard day == date else { continue }
            guard let cost = amount(row.payload["total_cost"]) else { return nil }
            total += cost
        }
        return total
    }
}

/// Matches Android's two side-by-side summary cards, without conflating
/// store contribution with the ledger's final profit after shared purchases.
struct TXBusinessContributionView: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    let revenue: String
    let contribution: String
    private var purchaseLabel: String {
        guard model.lastSyncAt != nil, !model.isUsingCachedAuthorization, model.errorMessage == nil,
              let amount = TXBusinessContributionPolicy.sharedPurchase(date: date, records: Array(model.snapshot.records.values))
        else { return "待同步核对" }
        return NSDecimalNumber(decimal: amount).doubleValue.formatted(.number.precision(.fractionLength(2)))
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                TXCompactMetric(title: "本摊营业额", value: revenue, tint: .green)
                TXCompactMetric(title: "经营贡献*", value: contribution, tint: .orange)
            }
            Text("*经营贡献尚未扣除共用进货；今日已同步共用进货 " + purchaseLabel + "，最终利润以结算／首页为准。")
                .font(.caption2).foregroundColor(.secondary)
        }
    }
}

struct TXBusinessReceiptSummaryView: View {
    let lines: [BusinessCollectorDraftLine]
    private var summary: TXBusinessReceiptTotals? {
        TXBusinessReceiptPolicy.summary(lines)
    }
    private func yuan(_ cents: Int64) -> String {
        (Double(cents) / 100.0).formatted(.number.precision(.fractionLength(2)))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("收款合计").font(.subheadline.bold())
                Spacer()
                if let summary {
                    Text(yuan(summary.combined)).font(.subheadline.bold())
                        .foregroundColor(TXTheme.primary)
                } else {
                    Text("输入待核对").font(.caption).foregroundColor(.orange)
                }
            }
            if let summary {
                HStack(spacing: 8) {
                    value("微信", cents: summary.wechat)
                    value("支付宝", cents: summary.alipay)
                    value("现金", cents: summary.cash)
                }
            } else {
                Text("请输入有效收款金额。无效或未完成的输入不会被当作零收入。")
                    .font(.caption2).foregroundColor(.secondary)
            }
        }
        .padding(10)
        .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
    }

    private func value(_ label: String, cents: Int64) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.caption2).foregroundColor(.secondary)
            Text(yuan(cents)).font(.caption.bold())
                .lineLimit(1).minimumScaleFactor(0.65)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Opens the real purchase remark editor from the test workbench. This is
/// navigation only: authentication, live row version and conflict protection
/// remain with PurchaseRemarkEditView and its existing coordinator.
struct TXPurchaseRemarkPickerView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var search = ""

    private var authorized: Bool {
        TXTestBookAccess.isCandidate(model.selectedBook, account: model.account,
                                     offline: model.isUsingCachedAuthorization)
    }
    private var purchases: [PurchaseOrderRow] {
        model.snapshot.purchases.filter { row in
            search.isEmpty || row.date.contains(search) ||
            row.buyer.localizedCaseInsensitiveContains(search)
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Label("采购备注更正 · 选择订单", systemImage: "note.text")
                    .font(.headline)
                Text("先从安卓已同步的采购订单选择一笔，再沿用原有独立测试账号验证。只允许修改备注，不改变订单商品和成本。")
                    .font(.caption).foregroundColor(.secondary)
                if !authorized {
                    Label("当前不是在线授权的 iOS_TEST_ 测试账本，禁止更正。",
                          systemImage: "lock.shield")
                        .foregroundColor(.orange)
                } else {
                    TextField("搜索日期或采购人", text: $search)
                        .textFieldStyle(.roundedBorder)
                    if purchases.isEmpty {
                        Text("没有已同步的采购订单，请先同步。")
                            .font(.caption).foregroundColor(.secondary)
                    }
                    LazyVStack(spacing: 8) {
                        ForEach(Array(purchases.prefix(80))) { order in
                            NavigationLink(destination: PurchaseRemarkEditView(
                                order: order, bookID: model.selectedBookID ?? "")) {
                                HStack {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(order.date + " · " + order.buyer)
                                            .font(.subheadline.bold())
                                            .foregroundColor(.primary)
                                        Text("只能修改备注").font(.caption2)
                                            .foregroundColor(.secondary)
                                    }
                                    Spacer()
                                    Text(order.totalCost.formatted(.number.precision(.fractionLength(2))))
                                        .font(.subheadline).foregroundColor(.primary)
                                    Image(systemName: "chevron.right")
                                        .font(.caption).foregroundColor(.secondary)
                                }
                                .padding(11)
                                .background(Color(UIColor.secondarySystemGroupedBackground),
                                            in: RoundedRectangle(cornerRadius: 10))
                            }
                        }
                    }
                }
                SyncFooter()
            }.padding(12)
        }
        .navigationTitle("采购备注更正")
        .navigationBarTitleDisplayMode(.inline)
    }
}
