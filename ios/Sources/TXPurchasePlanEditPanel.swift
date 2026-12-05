import Foundation
import SwiftUI

struct TXPurchasePlanEditTarget: Codable, Equatable, Identifiable {
    struct Line: Codable, Equatable, Identifiable {
        let sync_id: String
        let expected_row_version: Int64
        let collaboration_sync_id: String
        var quantity: String
        var unit_price: String
        var unit_weight_jin: String
        let unit: String
        var id: String { sync_id }
        var value: TXPurchaseHistoryLine {
            .init(sync_id: sync_id, expected_row_version: expected_row_version,
                  quantity: quantity, unit_price: unit_price, unit_weight_jin: unit_weight_jin, unit: unit)
        }
    }
    let order_sync_id: String
    let versions: [TXPurchasePlanDeleteTarget.Version]
    var remark: String
    var lines: [Line]
    var id: String { order_sync_id }
    var total: Decimal { lines.compactMap { $0.value.subtotal }.reduce(Decimal.zero,+) }
    var changedVersions: [TXPurchasePlanDeleteTarget.Version] {
        versions.filter { ["purchase_order","purchase_item","purchase_collaboration"].contains($0.table_name) }
    }
    var valid: Bool {
        let base = TXPurchasePlanDeleteTarget(order_sync_id: order_sync_id, versions: versions)
        guard base.valid, remark.count <= 1000, (1...30).contains(lines.count),
              lines.allSatisfy({ $0.value.valid }),
              Set(lines.map(\.id)).count == lines.count,
              Set(lines.map(\.collaboration_sync_id)).count == lines.count,
              Set(lines.map(\.id)) == Set(versions.filter { $0.table_name == "purchase_item" }.map(\.sync_id)),
              Set(lines.map(\.collaboration_sync_id)) == Set(versions.filter { $0.table_name == "purchase_collaboration" }.map(\.sync_id)),
              total <= 1000000 else { return false }
        return lines.allSatisfy { line in
            versions.contains { $0.table_name == "purchase_item" && $0.sync_id == line.id && $0.row_version == line.expected_row_version }
        }
    }
    func matches(_ snapshot: ReadOnlySnapshot) -> Bool {
        guard valid, versions.allSatisfy({ snapshot.records[$0.id]?.rowVersion == $0.row_version }) else { return false }
        return lines.allSatisfy { line in
            guard let item = snapshot.records["purchase_item|" + line.id],
                  let c = snapshot.records["purchase_collaboration|" + line.collaboration_sync_id],
                  let p = c.payload["plan_item_sync_id"]?.text,
                  let plan = snapshot.records["purchase_plan_item|" + p] else { return false }
            return item.payload["unit"]?.text == line.unit && plan.payload["unit"]?.text == line.unit &&
                c.payload["purchase_order_sync_id"]?.text == order_sync_id &&
                AndroidNumericIdentity.exact(item.payload["fruit_id"]) != nil &&
                AndroidNumericIdentity.exact(item.payload["fruit_id"]) == AndroidNumericIdentity.exact(plan.payload["fruit_id"]) &&
                versions.contains { $0.table_name == "purchase_plan_item" && $0.sync_id == p }
        }
    }
    private func equal(_ raw: JSONValue?, _ expected: Decimal) -> Bool {
        guard let actual = TXFundDataAdapter.number(raw) else { return false }
        return abs(actual - NSDecimalNumber(decimal: expected).doubleValue) < 0.000001
    }
    func readback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let order = snapshot.records["purchase_order|" + order_sync_id],
              order.payload["date"]?.text == date, equal(order.payload["total_cost"],total),
              order.payload["remark"]?.text == remark.trimmingCharacters(in: .whitespacesAndNewlines) else { return false }
        let changed = Set(changedVersions.map(\.id))
        guard versions.allSatisfy({ snapshot.records[$0.id]?.rowVersion == $0.row_version + (changed.contains($0.id) ? 1 : 0) }) else { return false }
        return lines.allSatisfy { line in
            guard let item = snapshot.records["purchase_item|" + line.id],
                  let collab = snapshot.records["purchase_collaboration|" + line.collaboration_sync_id],
                  let quantity = TXPurchaseHistoryLine.decimal(line.quantity,places:3),
                  let price = TXPurchaseHistoryLine.decimal(line.unit_price,places:2),
                  let weight = TXPurchaseHistoryLine.decimal(line.unit_weight_jin,places:3),
                  let cost = line.value.subtotal else { return false }
            return item.payload["unit"]?.text == line.unit &&
                equal(item.payload["quantity"],quantity) && equal(item.payload["unit_price"],price) &&
                equal(item.payload["unit_weight_jin"],weight) && equal(item.payload["total_cost"],cost) &&
                equal(collab.payload["actual_quantity"],quantity) && equal(collab.payload["actual_amount"],cost) &&
                collab.payload["purchase_order_sync_id"]?.text == order_sync_id
        }
    }
}

struct TXPurchasePlanEditPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let bookID: String
    var autoStart = false
    @State private var attemptedAutoStart = false
    @State private var allowed = ""
    @State private var selection: TXPurchasePlanEditTarget?
    @State private var working = false
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + order.id + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) + "|" + String(model.permissionRevision) }
    private var eligible: Bool {
        model.selectedBookID == bookID && model.cachedV33Allows("purchase_plan_edit") &&
            model.snapshot.records.values.contains { $0.tableName == "purchase_activity" &&
                $0.payload["order_sync_id"]?.text == order.id && $0.payload["purchase_type"]?.text == "PLANNED" }
    }
    private var active: Bool {
        eligible && allowed == key && !working && !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending && model.errorMessage == nil
    }
    private func verify() async {
        let original = key
        allowed = ""
        guard eligible, await model.v33Capability("purchase_plan_edit"), key == original, !Task.isCancelled else { return }
        allowed = original
    }
    private func open() {
        guard active else { return }
        let original = key, identity = scope
        working = true; message = ""
        Task {
            defer { working = false }
            do {
                let target = try await model.v51PlanEditPreview(date:order.date,orderID:order.id,expectedScope:identity)
                if key == original { selection = target }
            } catch { if key == original { message = error.localizedDescription } }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            if eligible && allowed == key {
                Button(action:open) {
                    Label("修改已完成计划采购",systemImage:"square.and.pencil").frame(maxWidth:.infinity)
                }.buttonStyle(.borderedProminent).disabled(!active)
                Text("同步修正实际采购金额及数量，保留原计划、商品、单位和采购人。")
                    .font(.caption2).foregroundColor(.secondary)
            }
            if model.selectedBookID == bookID && !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id:key) {
            await verify()
            if autoStart && !attemptedAutoStart && active {
                attemptedAutoStart = true
                open()
            }
        }
        .onChange(of:scope) { _ in selection = nil; message = "" }
        .sheet(item:$selection) { target in
            TXPurchasePlanEditForm(target:target,snapshot:model.snapshot, financeLinked: model.cachedPurchaseFinanceV64("purchase_plan_edit")) { edited in
                selection = nil
                guard active, edited.matches(model.snapshot) else { message = "云端记录已变化，请刷新后重新编辑"; return }
                let original = scope
                working = true
                Task {
                    let result = await model.v51SubmitPlanEdit(edited,date:order.date,expectedScope:original)
                    working = false
                    if original == scope { message = result; if result != TXLedgerV33Proposal.localSavedMessage { await verify() } }
                }
            }
        }
    }
}

struct TXPurchasePlanEditForm: View {
    @Environment(\.dismiss) private var dismiss
    @State private var target: TXPurchasePlanEditTarget
    @State private var confirm = false
    let snapshot: ReadOnlySnapshot
    let financeLinked: Bool
    let directSave: Bool
    let onSave: (TXPurchasePlanEditTarget) -> Void
    init(target: TXPurchasePlanEditTarget,snapshot: ReadOnlySnapshot,financeLinked: Bool = false,directSave: Bool = false,onSave: @escaping (TXPurchasePlanEditTarget) -> Void) {
        _target = State(initialValue:target); self.snapshot = snapshot; self.financeLinked = financeLinked; self.directSave = directSave; self.onSave = onSave
    }
    var body: some View {
        NavigationView {
            Form {
                ForEach($target.lines) { $line in
                    Section(snapshot.records["purchase_item|" + line.id]?.payload["fruit_name"]?.text ?? "商品") {
                        HStack {
                            Text("数量（" + line.unit + "）")
                            TXFastNumericField(text:$line.quantity,label:"数量").frame(height:32)
                        }
                        HStack {
                            Text("单价")
                            TXFastNumericField(text:$line.unit_price,label:"单价").frame(height:32)
                        }
                        HStack {
                            Text("每件重量（斤）")
                            TXFastNumericField(text:$line.unit_weight_jin,label:"重量").frame(height:32)
                        }
                        Text("总价 " + (line.value.subtotal.map { NSDecimalNumber(decimal:$0).stringValue } ?? "待核对"))
                    }
                }
                TextField("备注",text:$target.remark)
                Text("采购合计 " + (target.valid ? NSDecimalNumber(decimal:target.total).stringValue : "待核对")).bold()
                Text(financeLinked ? "系统自动核验库存与账务；金额变化使当日未转账的旧分配和方案失效。原盘点、营业和真实转账不改动；已转账或后续财务关联仍限制修改。" : "保留商品、单位、采购人、原计划状态及分配；存在下游库存、营业或结算关联时不可修改。").font(.caption)
                Button("保存修改") { if directSave { onSave(target) } else { confirm = true } }.disabled(!target.valid)
            }
            .navigationTitle("计划采购历史修改")
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog(financeLinked ? "确认更正采购？受影响的未转账方案需要重新结算。" : "确认修改采购及协作实购金额？",isPresented:$confirm,titleVisibility:.visible) {
                Button("确认保存") { if target.valid { onSave(target) } }
                Button("取消",role:.cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
