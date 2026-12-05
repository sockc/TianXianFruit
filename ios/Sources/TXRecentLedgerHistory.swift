import Foundation
import SwiftUI
import UIKit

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
        let previous = rows.filter { date($0) < selectedDate }
        let grouped = Dictionary(grouping: previous, by: date)
        // Validate distinct dates, not every order/record in the ledger.
        return Array(grouped.keys.sorted(by: >).lazy.filter { BusinessDates.parse($0) != nil }.prefix(limit)).map { key in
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

/// UIKit recognizers on a row-sized surface, not a SwiftUI exclusive
/// gesture on the scroll container. The enclosing UIScrollView pan may
/// begin immediately; movement cancels a tap/hold, and a hold wins over tap.
private struct TXHistoryTouchSurface: UIViewRepresentable {
    let enabled: Bool
    let canDelete: Bool
    let edit: () -> Void
    let delete: () -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var parent: TXHistoryTouchSurface
        init(_ parent: TXHistoryTouchSurface) { self.parent = parent }
        @objc func tapped(_ recognizer: UITapGestureRecognizer) {
            guard recognizer.state == .ended, parent.enabled else { return }
            parent.edit()
        }
        @objc func held(_ recognizer: UILongPressGestureRecognizer) {
            guard recognizer.state == .began, parent.enabled, parent.canDelete else { return }
            parent.delete()
        }
        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            // Do not force a scroll view to wait half a second for a hold.
            return other is UIPanGestureRecognizer && other.view is UIScrollView
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .clear
        view.isAccessibilityElement = false
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped(_:)))
        let hold = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.held(_:)))
        hold.minimumPressDuration = 0.5
        hold.allowableMovement = 10
        tap.require(toFail: hold)
        for recognizer in [tap as UIGestureRecognizer, hold as UIGestureRecognizer] {
            recognizer.delegate = context.coordinator
            recognizer.delaysTouchesBegan = false
            recognizer.cancelsTouchesInView = false
            view.addGestureRecognizer(recognizer)
        }
        return view
    }
    func updateUIView(_ uiView: UIView, context: Context) {
        context.coordinator.parent = self
        uiView.isUserInteractionEnabled = enabled
    }
}

private struct TXHistoryPressModifier: ViewModifier {
    @Environment(\.isEnabled) private var isEnabled
    let edit: () -> Void
    let delete: () -> Void
    let canDelete: Bool

    func body(content: Content) -> some View {
        content.contentShape(Rectangle())
            .overlay {
                TXHistoryTouchSurface(enabled: isEnabled, canDelete: canDelete, edit: edit, delete: delete)
                    .accessibilityHidden(true)
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { if isEnabled { edit() } }
            .accessibilityAction(named: Text("删除记录")) {
                if isEnabled && canDelete { delete() }
            }
    }
}

extension View {
    func txHistoryPress(canDelete: Bool, edit: @escaping () -> Void,
                        delete: @escaping () -> Void) -> some View {
        modifier(TXHistoryPressModifier(edit: edit, delete: delete, canDelete: canDelete))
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
        let days = groups
        LazyVStack(alignment: .leading, spacing: 6) {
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
            if days.isEmpty {
                Text("所选日期之前暂无已同步营业记录")
                    .font(.caption).foregroundColor(.secondary)
            } else {
                ForEach(days, id: \.date) { day in
                    LazyVStack(alignment: .leading, spacing: 5) {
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
                            HStack(alignment: .top, spacing: 5) {
                                if let onSelectRecord {
                                    businessContent(record)
                                        .txHistoryPress(canDelete: canDelete(record), edit: {
                                            onSelectRecord(record)
                                        }, delete: {
                                            onRequestDelete?(record)
                                        })
                                        .disabled(model.inlineLedgerEditing)
                                } else {
                                    NavigationLink(destination: BusinessCloudDetailView(
                                        recordSyncID: record.id, bookID: model.selectedBookID ?? "")) {
                                        businessContent(record)
                                    }.buttonStyle(.plain)
                                }
                                TXBusinessCustomerShortcut(recordSyncID: record.id)
                                    .disabled(model.inlineLedgerEditing)
                            }
                            if record.id != day.rows.last?.id { Divider() }
                        }
                    }
                    .padding(8)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 8))
                }
            }
            Text(days.contains(where: { $0.rows.contains(where: canDelete) }) ?
                 "点击记录编辑 · 长按删除" : "点击查看或编辑 · 当前无删除权限")
                .font(.caption2).foregroundColor(.secondary)
        }
    }

    private func canDelete(_ record: StoreDailyRow) -> Bool {
        onRequestDelete != nil && !model.inlineLedgerEditing &&
        !model.isUsingCachedAuthorization &&
        (model.cachedV33Allows("business_linked_delete_v62") ||
         (model.selectedBook?.name.hasPrefix("iOS_TEST_") == true &&
          model.cachedV33Allows("business_history")))
    }

    private func businessContent(_ record: StoreDailyRow) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 5) {
                Text(record.storeName).font(.subheadline.bold()).foregroundColor(.primary)
                Spacer(minLength: 3)
                Text("营业额 " + record.revenue.formatted(.number.precision(.fractionLength(2))))
                    .font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                    .lineLimit(1).minimumScaleFactor(0.75)
            }
            if let channels = channelSummary(record) {
                Text(channels).font(.caption).foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }.frame(maxWidth: .infinity, alignment: .leading)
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
    var body: some View {
        let days = groups
        let hasSelectedDayOrders = days.first?.date == selectedDate
        let index = CloudPurchaseDetail.Index(snapshot: model.snapshot)
        let presentationPending = model.v33HasPending
        LazyVStack(alignment: .leading, spacing: 9) {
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
            if days.isEmpty {
                Text("暂无当天及此前已同步采购记录")
                    .font(.caption).foregroundColor(.secondary)
            } else {
                ForEach(days, id: \.date) { day in
                    LazyVStack(alignment: .leading, spacing: 7) {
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
                            TXCompactPurchaseOrderCard(order: order,
                                detail: CloudPurchaseDetail(order: order, snapshot: model.snapshot, index: index),
                                presentationKind: TXDirectPurchaseRoute.classify(index.purchaseActivityTypes(orderID: order.id)),
                                presentationPending: presentationPending)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
            Text("点击记录编辑 · 已授权记录可长按删除").font(.caption2).foregroundColor(.secondary)
        }
    }

}

/// Shared Android-style order card for today and every prior purchase day.
/// Uses the existing unique-parent projection; incomplete/ambiguous records
/// remain explicitly marked rather than guessed.
struct TXCompactPurchaseOrderCard: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let detail: CloudPurchaseDetail
    let presentationKind: TXDirectPurchaseRoute.Kind?
    let presentationPending: Bool
    @State private var request: TXPurchaseHistoryRequest?
    @State private var deletion: TXDirectPurchaseDeletion?
    @State private var deleteToken: UUID?
    @State private var working = false
    @State private var message = ""

    private var remark: String {
        model.snapshot.records["purchase_order|" + order.id]?.payload["remark"]?.text ?? ""
    }

    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var ready: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: scope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy || model.inlineLedgerEditing,
            pending: model.v33HasPending)
    }
    private var canDelete: Bool {
        // No per-row disk access or whole-ledger scan during scrolling.
        guard !presentationPending, !working, request == nil, deletion == nil,
              !model.isBusy, !model.isLedgerV33Busy, !model.inlineLedgerEditing,
              !model.isUsingCachedAuthorization, model.errorMessage == nil,
              model.lastSyncAt != nil, let kind = presentationKind else { return false }
        let feature = kind == .planned ? "purchase_plan_delete" : "purchase_history_delete"
        return model.cachedV33Allows(feature)
    }

    private func openEdit() {
        guard !working, !model.inlineLedgerEditing, !model.isBusy, request == nil, deletion == nil,
              let account = model.account?.username, let bookID = model.selectedBookID,
              let current = model.snapshot.records["purchase_order|" + order.id],
              PurchaseOrderRow(current)?.date == order.date else { return }
        request = TXPurchaseHistoryRequest(entry: .edit, account: account, bookID: bookID)
    }

    private func prepareDelete() {
        guard canDelete, let account = model.account?.username, let book = model.selectedBookID,
              ready,
              let kind = TXDirectPurchaseRoute.kind(orderID: order.id, snapshot: model.snapshot),
              kind == presentationKind,
              model.cachedV33Allows(kind == .planned ? "purchase_plan_delete" : "purchase_history_delete"),
              let row = model.snapshot.records["purchase_order|" + order.id],
              row.payload["date"]?.text == order.date else {
            message = "当前采购记录或权限已变化，请同步后重试"; return
        }
        let original = scope, version = row.rowVersion, token = UUID()
        working = true; message = ""; deleteToken = token
        Task {
            defer { if deleteToken == token { working = false } }
            do {
                let value: TXDirectPurchaseDeletion.Value
                if kind == .planned {
                    let target = try await model.v47PurchasePlanDeletePreview(date: order.date, orderID: order.id, expectedScope: original)
                    guard target.matches(model.snapshot) else { throw TXSettlementAtomicError.stale }
                    value = .planned(target)
                } else {
                    guard let target = TXPurchaseHistoryEditor.target(order: order, snapshot: model.snapshot) else {
                        throw TXSettlementAtomicError.stale
                    }
                    value = .temporary(target)
                }
                guard deleteToken == token, scope == original, ready,
                      model.snapshot.records["purchase_order|" + order.id]?.rowVersion == version,
                      TXDirectPurchaseRoute.kind(orderID: order.id, snapshot: model.snapshot) == kind else { return }
                deletion = TXDirectPurchaseDeletion(account: account, bookID: book, version: version, value: value)
            } catch {
                if deleteToken == token && scope == original { message = error.localizedDescription }
            }
        }
    }

    private func confirmDelete(_ target: TXDirectPurchaseDeletion) {
        guard !working, ready, target.account == model.account?.username,
              target.bookID == model.selectedBookID,
              model.snapshot.records["purchase_order|" + order.id]?.rowVersion == target.version,
              target.matches(orderID: order.id, date: order.date, snapshot: model.snapshot) else {
            deletion = nil; message = "原采购记录或权限已变化，请重新长按核对"; return
        }
        let original = scope, token = UUID()
        working = true; deletion = nil; message = ""; deleteToken = token
        Task {
            let result: String
            switch target.value {
            case .temporary(var value):
                guard model.cachedV33Allows("purchase_history_delete") else {
                    if deleteToken == token { working = false; message = "当前采购记录没有删除权限" }; return
                }
                value.action = "delete"
                result = await model.v43SubmitPurchaseHistory(value, date: order.date, expectedScope: original)
            case .planned(let value):
                guard model.cachedV33Allows("purchase_plan_delete") else {
                    if deleteToken == token { working = false; message = "当前计划采购没有删除权限" }; return
                }
                result = await model.v47SubmitPurchasePlanDelete(value, date: order.date, expectedScope: original)
            }
            if deleteToken == token && scope == original { working = false; message = result }
        }
    }

    private var editPresented: Binding<Bool> {
        Binding(get: { request != nil }, set: { if !$0 { request = nil } })
    }
    private var deletePresented: Binding<Bool> {
        Binding(get: { deletion != nil }, set: { if !$0 { deletion = nil } })
    }
    private func deletionMessage(_ value: TXDirectPurchaseDeletion) -> String {
        let amount = order.totalCost.formatted(.number.precision(.fractionLength(2)))
        let identity = [order.date, order.buyer, amount].joined(separator: " · ")
        return identity + "\n" + value.warning + " 系统仍将核对库存、结算及关联记录；真实转账不改动。"
    }
    private var rowContent: some View {
        VStack(alignment: .leading, spacing: 4) {
            TXCompactPurchaseOrderContent(order: order, detail: detail, remark: remark)
                .txHistoryPress(canDelete: canDelete, edit: openEdit, delete: prepareDelete)
                .disabled(model.inlineLedgerEditing || working)
                .accessibilityHint(canDelete ? "点击编辑，长按删除" : "点击查看或编辑")
            if working { ProgressView().controlSize(.small) }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
    }
    private var editorContent: some View {
        Group {
            if let request {
                TXDirectPurchaseHistoryEditor(order: order, request: request, onClose: { self.request = nil })
            }
        }
    }
    var body: some View {
        rowContent
        .sheet(isPresented: editPresented) { editorContent }
        .alert(deletion?.title ?? "删除采购？", isPresented: deletePresented, presenting: deletion) { value in
            Button("确认删除", role: .destructive) { confirmDelete(value) }
            Button("取消", role: .cancel) { deletion = nil }
        } message: { value in
            Text(deletionMessage(value))
        }
        .onChange(of: scope) { _ in
            request = nil; deletion = nil; deleteToken = nil; working = false; message = ""
        }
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
