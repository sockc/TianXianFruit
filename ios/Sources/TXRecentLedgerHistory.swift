import Foundation
import SwiftUI

/// Android-compatible "previous seven actual days": the selected day is
/// displayed separately above the history and never consumes one of the 7.
struct TXRecentHistoryDay<Row> {
    let date: String
    let rows: [Row]
}

enum TXRecentLedgerHistoryPolicy {
    static func previousDays<Row>(_ rows: [Row],
                                  before selectedDate: String,
                                  limit: Int = 7,
                                  date: (Row) -> String) -> [TXRecentHistoryDay<Row>] {
        guard limit > 0, BusinessDates.parse(selectedDate) != nil else { return [] }
        let previous = rows.filter {
            let key = date($0)
            return key < selectedDate && BusinessDates.parse(key) != nil
        }
        let grouped = Dictionary(grouping: previous, by: date)
        return grouped.keys.sorted(by: >).prefix(limit).map { key in
            TXRecentHistoryDay(date: key, rows: grouped[key] ?? [])
        }
    }

    static func selectedAndPreviousDays<Row>(_ rows: [Row], selectedDate: String,
                                             date: (Row) -> String) -> [TXRecentHistoryDay<Row>] {
        guard BusinessDates.parse(selectedDate) != nil else { return [] }
        let selected = rows.filter { date($0) == selectedDate }
        let prior = previousDays(rows, before: selectedDate, date: date)
        return selected.isEmpty ? prior : [TXRecentHistoryDay(date: selectedDate, rows: selected)] + prior
    }

    static func weekdayLabel(_ key: String) -> String {
        guard let date = BusinessDates.parse(key) else { return key }
        let day = BusinessDates.calendar.component(.weekday, from: date)
        let names = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"]
        return String(key.suffix(5)) + " · " + names[max(0, min(day - 1, 6))]
    }
}

/// Mirrors Android's recent-seven BUSINESS day list directly below the
/// selected day's business records. Reads only server-backed snapshot rows.
struct TXRecentBusinessDaysView: View {
    @EnvironmentObject private var model: LedgerViewModel
    let selectedDate: String
    var onSelectRecord: ((StoreDailyRow) -> Void)? = nil
    var onRequestDelete: ((StoreDailyRow) -> Void)? = nil
    let onOpenFullHistory: () -> Void

    private var groups: [TXRecentHistoryDay<StoreDailyRow>] {
        TXRecentLedgerHistoryPolicy.previousDays(
            model.snapshot.business, before: selectedDate, date: { $0.date })
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Button(action: onOpenFullHistory) {
                    HStack(spacing: 4) {
                        Text("营业历史").font(.headline)
                        Image(systemName: "chevron.right").font(.caption)
                    }
                }
                Spacer()
                Text("最近7个营业日")
                    .font(.caption2).foregroundColor(.secondary)
            }
            .padding(.top, 4)
            if groups.isEmpty {
                Text("所选日期之前暂无已同步营业记录")
                    .font(.caption).foregroundColor(.secondary)
            } else {
                ForEach(groups, id: \.date) { day in
                    VStack(alignment: .leading, spacing: 5) {
                        HStack(spacing: 6) {
                            Text(TXRecentLedgerHistoryPolicy.weekdayLabel(day.date))
                                .font(.subheadline.bold())
                            Spacer(minLength: 4)
                            Text("\(day.rows.count)个位置 · " +
                                 day.rows.reduce(0.0) { $0 + $1.revenue }
                                    .formatted(.number.precision(.fractionLength(2))))
                                .font(.caption.bold()).foregroundColor(TXTheme.primary)
                                .lineLimit(1).minimumScaleFactor(0.75)
                        }
                        ForEach(day.rows) { record in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack(spacing: 5) {
                                    if let onSelectRecord {
                                        Button { onSelectRecord(record) } label: {
                                            Text(record.storeName).font(.subheadline.bold()).foregroundColor(.primary)
                                        }.buttonStyle(.plain)
                                            .contextMenu {
                                                Button { onSelectRecord(record) } label: { Label("载入营业记录", systemImage: "pencil") }
                                                if let onRequestDelete, model.cachedV33Allows("business_linked_delete_v62") || BusinessCorrectionEntryPolicy.allowed(book: model.selectedBook,
                                                    record: model.snapshot.records["store_daily_record|" + record.id], events: Array(model.snapshot.records.values),
                                                    cachedAuthorization: model.isUsingCachedAuthorization) {
                                                    Button(role: .destructive) { onRequestDelete(record) } label: { Label("删除营业（核验权限）", systemImage: "trash") }
                                                }
                                            }
                                    } else {
                                        NavigationLink(destination: BusinessCloudDetailView(
                                            recordSyncID: record.id, bookID: model.selectedBookID ?? "")) {
                                            Text(record.storeName).font(.subheadline.bold()).foregroundColor(.primary)
                                        }.buttonStyle(.plain)
                                    }
                                    TXBusinessCustomerShortcut(recordSyncID: record.id)
                                    Spacer(minLength: 3)
                                    Text("营业额 " + record.revenue.formatted(.number.precision(.fractionLength(2))))
                                        .font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                                        .lineLimit(1).minimumScaleFactor(0.75)
                                }
                                if let channels = channelSummary(record) {
                                    Text(channels).font(.caption).foregroundColor(.secondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                            }
                            if record.id != day.rows.last?.id { Divider() }
                        }
                    }
                    .padding(8)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 8))
                }
            }
            Text("按实际营业日分组；点位置载入营业记录。修改权限以服务器核验为准。")
                .font(.caption2).foregroundColor(.secondary)
        }
    }

    private func channelSummary(_ row: StoreDailyRow) -> String? {
        guard let payload = model.snapshot.records[
            "store_daily_record|" + row.id]?.payload,
              let wechat = payload["wechat_income"]?.decimal,
              let alipay = payload["alipay_income"]?.decimal,
              let cash = payload["cash_income"]?.decimal else { return nil }
        let channelText = "微信 " + wechat.formatted(.number.precision(.fractionLength(2))) +
            " · 支付宝 " + alipay.formatted(.number.precision(.fractionLength(2))) +
            " · 现金 " + cash.formatted(.number.precision(.fractionLength(2)))
        guard let event = model.snapshot.records["store_daily_record|" + row.id] else {
            return channelText
        }
        let splits = TestBusinessSplitInput.from(event)
        guard !splits.isEmpty else { return channelText }
        let people = splits.prefix(2).compactMap { split -> String? in
            guard let wx = Double(split.wechat),
                  let ali = Double(split.alipay),
                  let cash = Double(split.cash) else { return nil }
            let total = wx + ali + cash
            return split.partnerName + " " +
                total.formatted(.number.precision(.fractionLength(2)))
        }
        if people.isEmpty { return channelText }
        return channelText + " · " + people.joined(separator: " / ") +
            (splits.count > 2 ? " 等收款人" : "")
    }
}

/// Selected date and seven distinct prior PURCHASE days in one list.
struct TXRecentPurchaseDaysView: View {
    @EnvironmentObject private var model: LedgerViewModel
    let selectedDate: String

    private var groups: [TXRecentHistoryDay<PurchaseOrderRow>] {
        TXRecentLedgerHistoryPolicy.selectedAndPreviousDays(
            model.snapshot.purchases, selectedDate: selectedDate, date: { $0.date })
    }
    private var hasSelectedDayOrders: Bool {
        model.snapshot.purchases.contains { $0.date == selectedDate }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack {
                NavigationLink(destination: PurchasesHistoryView()) {
                    HStack(spacing: 4) {
                        Text("采购历史").font(.headline)
                        Image(systemName: "chevron.right").font(.caption)
                    }
                }
                Spacer()
                Text(hasSelectedDayOrders ? "当天 + 前7个采购日" : "最近7个采购日")
                    .font(.caption2).foregroundColor(.secondary)
            }
            .padding(.top, 4)
            if groups.isEmpty {
                Text("暂无当天及此前已同步采购记录")
                    .font(.caption).foregroundColor(.secondary)
            } else {
                ForEach(groups, id: \.date) { day in
                    VStack(alignment: .leading, spacing: 7) {
                        HStack(spacing: 5) {
                            Text(String(day.date.prefix(4)) + "-" + TXRecentLedgerHistoryPolicy.weekdayLabel(day.date))
                                .font(.subheadline.bold())
                            Spacer(minLength: 4)
                            Text("\(day.rows.count)单 · " +
                                 day.rows.reduce(0.0) { $0 + $1.totalCost }
                                    .formatted(.number.precision(.fractionLength(2))))
                                .font(.caption.bold()).foregroundColor(TXTheme.primary)
                                .lineLimit(1).minimumScaleFactor(0.7)
                        }
                        ForEach(day.rows) { order in
                            TXCompactPurchaseOrderCard(order: order)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
            // All available order lines are already visible; tap an order to manage it.
        }
    }

}

/// Shared Android-style order card for today and every prior purchase day.
/// Uses the existing unique-parent projection; incomplete/ambiguous records
/// remain explicitly marked rather than guessed.
struct TXCompactPurchaseOrderCard: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow

    private var detail: CloudPurchaseDetail {
        CloudPurchaseDetail(order: order, snapshot: model.snapshot)
    }

    private var remark: String {
        model.snapshot.records["purchase_order|" + order.id]?.payload["remark"]?.text ?? ""
    }

    var body: some View {
        NavigationLink(destination: PurchaseCloudDetailView(order: order, bookID: model.selectedBookID ?? "")) {
            TXCompactPurchaseOrderContent(order: order, detail: detail, remark: remark)
        }
        .buttonStyle(.plain)
        .accessibilityHint("打开订单操作")
    }
}

private struct TXCompactPurchaseOrderContent: View {
    let order: PurchaseOrderRow
    let detail: CloudPurchaseDetail
    let remark: String

    private var headerText: String {
        let total = order.totalCost.formatted(.number.precision(.fractionLength(0...2)))
        return String(detail.items.count) + "项 · " + total
    }

    private var header: some View {
        HStack(spacing: 5) {
            Text(order.buyer)
                .font(.subheadline.bold())
                .foregroundColor(.primary)
            Spacer(minLength: 4)
            Text(headerText)
                .font(.caption.bold())
                .foregroundColor(TXTheme.primary)
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            header
            ForEach(detail.items) { item in
                TXCompactPurchaseItemRow(item: item)
            }
            if !remark.isEmpty {
                Text(remark).font(.caption2).foregroundColor(.secondary)
            }
            if detail.status != .matched {
                Text(detail.note).font(.caption2).foregroundColor(.orange)
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(UIColor.secondarySystemFill), in: RoundedRectangle(cornerRadius: 11))
    }
}

private struct TXCompactPurchaseItemRow: View {
    let item: CloudPurchaseDetail.Item

    private func amount(_ value: Double?) -> String {
        guard let value else { return "—" }
        return value.formatted(.number.precision(.fractionLength(0...2)))
    }

    private var itemText: String {
        let quantity = item.quantity.map { String(format: "%g", $0) } ?? "—"
        let subtotal = amount(item.subtotal)
        return [item.name, quantity + item.unit, "·", subtotal].joined(separator: " ")
    }

    private var priceText: String {
        let price = amount(item.unitPrice)
        return item.unit.isEmpty ? price : price + "/" + item.unit
    }

    var body: some View {
        HStack(spacing: 5) {
            Text(itemText).font(.caption).foregroundColor(.primary)
            Spacer(minLength: 2)
            Text(priceText).font(.caption2).foregroundColor(.secondary)
            Image(systemName: "chevron.right").font(.caption2).foregroundColor(.secondary)
        }
    }
}
