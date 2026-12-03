import SwiftUI

enum TXPurchaseHistoryEntry: Equatable {
    case edit, delete
}

struct TXPurchaseHistoryRequest {
    let entry: TXPurchaseHistoryEntry
    let account: String
    let bookID: String
    func matches(account: String?, bookID: String?) -> Bool {
        account == self.account && bookID == self.bookID
    }
}

/// Current cloud detail; isolated history operations use dedicated endpoints.
 // Switching books invalidates this screen.
struct PurchaseCloudDetailView: View {
    @EnvironmentObject private var model: LedgerViewModel
    private let originalOrder: PurchaseOrderRow
    let bookID: String
    private let historyRequest: TXPurchaseHistoryRequest?
    init(order: PurchaseOrderRow, bookID: String, showRecordActions: Bool = false,
         historyRequest: TXPurchaseHistoryRequest? = nil) {
        originalOrder = order; self.bookID = bookID
        self.historyRequest = historyRequest
        _showRecordActions = State(initialValue: showRecordActions)
    }
    private var currentOrder: PurchaseOrderRow? {
        guard correctBook else { return nil }
        return model.snapshot.purchases.first { $0.id == originalOrder.id }
    }
    private var order: PurchaseOrderRow { currentOrder ?? originalOrder }
    @State private var historyAllowedScope = ""
    @State private var showRecordActions = false
    @State private var showHistoryEditor = false
    @State private var historyMessage = ""
    @State private var attemptedHistoryEntry = false
    @State private var deleteTarget: TXPurchaseHistoryTarget?
    @State private var deleteConfirmation = false
    @State private var deleteScope = ""
    @State private var deletingOrder = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var historyKey: String { scope + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) + "|" + String(model.permissionRevision) }
    private var historyDeleteAllowed: Bool { historyAllowed && model.cachedV33Allows("purchase_history_delete") }
    private var historyAllowed: Bool {
        correctBook && model.cachedV33Allows("purchase_history") && TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: historyAllowedScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private func checkHistory() async {
        let original = scope
        historyAllowedScope = ""
        let allowed = await model.v33Capability("purchase_history")
        if original == scope && !Task.isCancelled {
            historyAllowedScope = allowed ? original : ""
            startRequestedHistory()
        }
    }

    private var correctBook: Bool {
        model.selectedBookID == bookID &&
        (historyRequest?.matches(account: model.account?.username, bookID: model.selectedBookID) ?? true)
    }

    private var plannedOrder: Bool {
        let activities = model.snapshot.records.values.filter {
            $0.tableName == "purchase_activity" && !$0.isDeletion &&
            $0.payload["order_sync_id"]?.text == order.id
        }
        return activities.count == 1 && activities.first?.payload["purchase_type"]?.text == "PLANNED"
    }

    private var preferItemsEditor: Bool {
        !plannedOrder && model.cachedV33Allows("purchase_items_v62") &&
        TXPurchaseItemsTarget.from(order: order, snapshot: model.snapshot) != nil
    }

    private func startRequestedHistory() {
        guard let request = historyRequest, !attemptedHistoryEntry, correctBook,
              currentOrder != nil, !model.inlineLedgerEditing, !model.isBusy,
              !model.isLedgerV33Busy, !model.v33HasPending else { return }
        attemptedHistoryEntry = true
        // Planned orders and the richer item editor retain their own guarded entry.
        if plannedOrder || (request.entry == .edit && preferItemsEditor) { return }
        guard historyAllowed, let target = TXPurchaseHistoryEditor.target(order: order, snapshot: model.snapshot)
        else { historyMessage = "此采购记录暂不可直接修改或删除，请核对权限及关联记录。"; return }
        if request.entry == .edit {
            showHistoryEditor = true
        } else if historyDeleteAllowed {
            deleteTarget = target
            deleteScope = scope
            deleteConfirmation = true
        } else {
            historyMessage = "当前采购记录没有删除权限。"
        }
    }

    private func confirmRequestedDelete() {
        guard !deletingOrder, correctBook, deleteScope == scope, historyDeleteAllowed,
              let original = deleteTarget, let currentOrder,
              let current = TXPurchaseHistoryEditor.target(order: currentOrder, snapshot: model.snapshot),
              current.expected_row_version == original.expected_row_version,
              current.activity_row_version == original.activity_row_version,
              current.lines.map(\.expected_row_version) == original.lines.map(\.expected_row_version),
              current.lines.map(\.sync_id) == original.lines.map(\.sync_id) else {
            historyMessage = "原采购记录或权限已变化，请重新打开记录。"
            return
        }
        var target = original
        target.action = "delete"
        let originalScope = scope
        deletingOrder = true
        Task {
            let result = await model.v43SubmitPurchaseHistory(target, date: currentOrder.date, expectedScope: originalScope)
            deletingOrder = false
            if originalScope == scope { historyMessage = result; await checkHistory() }
        }
    }
    private var detail: CloudPurchaseDetail {
        CloudPurchaseDetail(order: order, snapshot: model.snapshot)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if !correctBook {
                    Label("当前账本已切换，请返回采购列表重新进入", systemImage: "exclamationmark.shield")
                        .foregroundColor(.orange)
                } else if currentOrder == nil {
                    Text("原采购订单已删除或不在当前同步记录中，请返回历史列表。")
                        .foregroundColor(.secondary)
                    if model.v33HasPending {
                        Button("核对上次操作") { Task { historyMessage = await model.v33Recover() } }
                            .disabled(model.isBusy || model.isLedgerV33Busy)
                    }
                    if !historyMessage.isEmpty { Text(historyMessage).font(.caption) }
                } else {
                    VStack(alignment: .leading, spacing: 7) {
                        Text(order.date + " · " + order.buyer).font(.headline)
                        Text("采购订单：" + order.totalCost.formatted(.number.precision(.fractionLength(2))))
                            .font(.title3.bold())
                        if let remark = model.snapshot.records[
                            "purchase_order|" + order.id]?.payload["remark"]?.text,
                           !remark.isEmpty {
                            Text("采购备注：" + remark)
                                .font(.subheadline).foregroundColor(.secondary)
                        }
                        Text(historyAllowed ? "采购记录可申请修改" : "云端记录只读")
                            .font(.caption2).foregroundColor(.secondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    let result = detail
                    VStack(alignment: .leading, spacing: 8) {
                        Label(statusTitle(result.status),
                              systemImage: result.status == .matched
                                ? "checkmark.circle.fill" : "exclamationmark.triangle")
                            .foregroundColor(result.status == .matched ? .green : .orange)
                            .font(.subheadline.bold())
                        Text(result.note).font(.caption).foregroundColor(.secondary)
                        if let itemTotal = result.itemTotal {
                            HStack {
                                Text("商品明细合计")
                                Spacer()
                                Text(itemTotal.formatted(.number.precision(.fractionLength(2))))
                            }.font(.subheadline)
                        }
                        if result.status == .amountDiffers,
                           let difference = result.difference {
                            Text("订单 - 明细：" + difference.formatted(.number.precision(.fractionLength(2))))
                                .font(.caption.bold()).foregroundColor(.orange)
                        }
                    }
                    .padding(12)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 12))
                    Button { showRecordActions.toggle() } label: {
                        HStack {
                            Label("采购记录操作", systemImage: "square.and.pencil")
                            Spacer()
                            Image(systemName: showRecordActions ? "chevron.up" : "chevron.down")
                        }.font(.subheadline.bold()).frame(minHeight: 40).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                    if showRecordActions {
                    if historyAllowed, let target = TXPurchaseHistoryEditor.target(order: order, snapshot: model.snapshot) {
                        Button {
                            showHistoryEditor = true
                        } label: {
                            Label(historyDeleteAllowed ? "修改／删除采购" : "修改采购", systemImage: "square.and.pencil").frame(maxWidth: .infinity)
                        }.buttonStyle(.borderedProminent)
                        .sheet(isPresented: $showHistoryEditor) {
                            TXPurchaseHistoryEditor(target: target, orderDate: order.date, scope: scope, snapshot: model.snapshot, allowDelete: historyDeleteAllowed, financeLinked: model.cachedPurchaseFinanceV64("purchase_history")) { value, original in
                                showHistoryEditor = false
                                guard historyAllowed, original == scope, value.action != "delete" || historyDeleteAllowed else { return }
                                Task {
                                    let result = await model.v43SubmitPurchaseHistory(value, date: order.date, expectedScope: original)
                                    if original == scope { historyMessage = result; await checkHistory() }
                                }
                            }
                        }
                    }
                    TXPurchaseItemsPanel(order: order, bookID: bookID,
                        autoStart: historyRequest?.entry == .edit && preferItemsEditor)
                    TXPurchasePlanEditPanel(order: order, bookID: bookID,
                        autoStart: historyRequest?.entry == .edit && plannedOrder)
                    TXPurchasePlanDeletePanel(order: order, bookID: bookID,
                        autoStart: historyRequest?.entry == .delete && plannedOrder)
                    if model.selectedBook?.name.hasPrefix(TestWritePolicy.prefix) == true {
                        NavigationLink(destination: PurchaseRemarkEditView(order: order, bookID: bookID)) {
                            Label("仅修改采购备注", systemImage: "square.and.pencil").frame(maxWidth: .infinity)
                        }.buttonStyle(.bordered)
                    }
                    }
                    if model.v33HasPending {
                        Button("核对上次操作") { Task { historyMessage = await model.v33Recover(); await checkHistory() } }
                            .disabled(model.isBusy || model.isLedgerV33Busy)
                    }
                    if !historyMessage.isEmpty { Text(historyMessage).font(.caption).foregroundColor(.secondary) }
                    Text("云端商品明细 · \(result.items.count) 条").font(.headline)
                    if result.items.isEmpty {
                        Text("暂无可安全归属的商品明细")
                            .font(.caption).foregroundColor(.secondary)
                    }
                    ForEach(result.items) { item in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text(item.name).font(.subheadline.bold())
                                Spacer()
                                Text(item.subtotal.map {
                                    $0.formatted(.number.precision(.fractionLength(2)))
                                } ?? "金额未提供").font(.subheadline)
                            }
                            HStack {
                                Text("数量：" + (item.quantity.map {
                                    String(format: "%g", $0)
                                } ?? "未知") +
                                (item.unit.isEmpty ? "" : " " + item.unit))
                                Spacer()
                                Text("单价：" + (item.unitPrice.map {
                                    $0.formatted(.number.precision(.fractionLength(2)))
                                } ?? "未知"))
                            }.font(.caption).foregroundColor(.secondary)
                        }
                        .padding(12)
                        .background(Color(UIColor.secondarySystemGroupedBackground),
                                    in: RoundedRectangle(cornerRadius: 12))
                    }
                    Button {
                        Task { await model.refresh() }
                    } label: {
                        Label(model.isBusy ? "正在读取云端…" : "刷新云端采购",
                              systemImage: "arrow.clockwise")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .disabled(model.isBusy)
                    Text(model.lastSyncAt.map {
                        "最近成功读取：\($0.formatted(date: .abbreviated, time: .shortened))"
                    } ?? "尚未完成云端同步")
                        .font(.caption2).foregroundColor(.secondary)
                    if let error = model.errorMessage {
                        Text("同步未成功：" + error)
                            .font(.caption).foregroundColor(.orange)
                    }
                }
            }
            .padding(12)
        }
        .navigationTitle(historyRequest?.entry == .delete ? "删除采购" :
            (historyRequest?.entry == .edit ? "采购历史修改" : "采购商品明细"))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: historyKey) { await checkHistory() }
        .onChange(of: scope) { _ in
            showHistoryEditor = false; historyMessage = ""; historyAllowedScope = ""
            deleteTarget = nil; deleteConfirmation = false; deleteScope = ""
        }
        .confirmationDialog("确认删除整单及全部商品？", isPresented: $deleteConfirmation, titleVisibility: .visible) {
            Button("确认删除", role: .destructive) { confirmRequestedDelete() }
            Button("取消", role: .cancel) { deleteTarget = nil }
        } message: {
            Text(order.date + " · " + order.buyer + " · " + order.totalCost.formatted(.number.precision(.fractionLength(2))) +
                 "。只删除此单，服务器仍将检查库存、营业、结算及关联计划。" +
                 (model.cachedPurchaseFinanceV64("purchase_history") ? " 受影响的未转账分配和方案将失效，需重新结算。" : ""))
        }
    }

    private func statusTitle(_ status: CloudPurchaseDetail.Status) -> String {
        switch status {
        case .matched: return "云端商品金额核对一致"
        case .amountDiffers: return "商品合计与订单金额不同"
        case .incomplete: return "明细尚不完整"
        case .ambiguous: return "商品归属无法确认"
        }
    }
}
private struct TXPurchaseHistoryEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State private var input: TXPurchaseHistoryTarget
    let orderDate: String
    let scope: String
    let snapshot: ReadOnlySnapshot
    let allowDelete: Bool
    let financeLinked: Bool
    let onSave: (TXPurchaseHistoryTarget,String) -> Void
    @State private var confirm = false
    @State private var deleting = false

    init(target: TXPurchaseHistoryTarget, orderDate: String, scope: String, snapshot: ReadOnlySnapshot,
         allowDelete: Bool, financeLinked: Bool = false, onSave: @escaping (TXPurchaseHistoryTarget,String) -> Void) {
        _input = State(initialValue: target)
        self.orderDate = orderDate; self.scope = scope; self.snapshot = snapshot; self.allowDelete = allowDelete; self.financeLinked = financeLinked; self.onSave = onSave
    }
    static func target(order: PurchaseOrderRow, snapshot: ReadOnlySnapshot) -> TXPurchaseHistoryTarget? {
        let detail = CloudPurchaseDetail(order: order, snapshot: snapshot)
        guard detail.status == .matched, let parent = snapshot.records["purchase_order|" + order.id],
              parent.payload["date"]?.text == order.date,
              let buyer = AndroidNumericIdentity.exact(parent.payload["buyer_id"]) else { return nil }
        let people = snapshot.records.values.filter { $0.tableName == "partner" && AndroidNumericIdentity.exact($0.payload["id"]) == buyer }
        let activities = snapshot.records.values.filter { $0.tableName == "purchase_activity" && $0.payload["order_sync_id"]?.text == order.id }
        guard people.count == 1, let person = people.first, activities.count == 1, let activity = activities.first,
              activity.payload["purchase_type"]?.text == "TEMPORARY" else { return nil }
        let lines = detail.items.compactMap { item -> TXPurchaseHistoryLine? in
            guard let event = snapshot.records["purchase_item|" + item.id], let quantity = item.quantity,
                  let price = item.unitPrice, let weight = TXFundDataAdapter.number(event.payload["unit_weight_jin"]) else { return nil }
            return TXPurchaseHistoryLine(sync_id: item.id, expected_row_version: event.rowVersion,
                quantity: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), quantity),
                unit_price: String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), price),
                unit_weight_jin: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), weight), unit: item.unit)
        }
        guard lines.count == detail.items.count else { return nil }
        let target = TXPurchaseHistoryTarget(order_sync_id: order.id, expected_row_version: parent.rowVersion,
            activity_sync_id: activity.syncId, activity_row_version: activity.rowVersion, action: "edit",
            buyer_sync_id: person.syncId, remark: parent.payload["remark"]?.text ?? "", lines: lines)
        return target.valid ? target : nil
    }
    private var people: [SyncEvent] {
        snapshot.records.values.filter { $0.tableName == "partner" && TXFundDataAdapter.number($0.payload["enabled"]) == 1 }
            .sorted { ($0.payload["name"]?.text ?? "") < ($1.payload["name"]?.text ?? "") }
    }
    var body: some View {
        NavigationView {
            Form {
                Section(orderDate) {
                    Picker("采购人", selection: $input.buyer_sync_id) {
                        ForEach(people, id: \.syncId) { Text($0.payload["name"]?.text ?? "").tag($0.syncId) }
                    }
                    TextField("备注", text: $input.remark)
                }
                ForEach($input.lines) { $line in
                    Section(snapshot.records["purchase_item|" + line.id]?.payload["fruit_name"]?.text ?? "商品") {
                        HStack {
                            VStack(alignment: .leading) {
                                Text("数量").font(.caption)
                                TXFastNumericField(text: $line.quantity, label: "数量").frame(height: 32)
                            }
                            VStack(alignment: .leading) {
                                Text("单位").font(.caption)
                                TextField("单位", text: $line.unit)
                            }
                            VStack(alignment: .leading) {
                                Text("单价").font(.caption)
                                TXFastNumericField(text: $line.unit_price, label: "单价").frame(height: 32)
                            }
                        }
                        HStack {
                            Text("每件重量（斤）")
                            TXFastNumericField(text: $line.unit_weight_jin, label: "重量").frame(height: 32)
                        }
                        Text("小计 " + (line.subtotal.map { NSDecimalNumber(decimal: $0).stringValue } ?? "待核对"))
                    }
                }
                Text("合计 " + NSDecimalNumber(decimal: input.total).stringValue).bold()
                Text(financeLinked ? "系统自动核验库存与账务；金额、采购人变化或删除会使当日受影响的未转账方案失效。实际盘点、营业和真实转账保留。" : "仅独立临时采购。日期、商品身份及明细行数不变；存在当日或后续库存、营业、结算及计划关联时，服务器会拒绝修改。").font(.caption)
                Button("保存修改") { deleting = false; confirm = true }.disabled(!input.valid)
                if allowDelete {
                    Button("删除整单", role: .destructive) { deleting = true; confirm = true }.disabled(!input.valid)
                }
            }
            .navigationTitle("采购历史修改")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog(deleting ? "确认删除整单及全部商品？" : "确认保存采购修改？", isPresented: $confirm, titleVisibility: .visible) {
                Button(deleting ? "确认删除" : "确认保存", role: deleting ? .destructive : nil) {
                    guard input.valid, !deleting || allowDelete else { return }
                    var value = input; value.action = deleting ? "delete" : "edit"
                    onSave(value, scope)
                }
                Button("取消", role: .cancel) {}
            } message: {
                if financeLinked { Text("金额或采购人变化、整单删除可能使未转账方案失效，需重新结算；真实转账不改动。") }
            }
        }.navigationViewStyle(.stack)
    }
}
