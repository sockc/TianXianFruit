import Foundation
import SwiftUI

struct TXPurchaseItemsTarget: Codable, Equatable {
    struct Version: Codable, Equatable {
        let sync_id: String
        let row_version: Int64
    }
    struct Line: Codable, Equatable, Identifiable {
        var sync_id: String
        var fruit_sync_id: String
        var fruit_row_version: Int64
        var quantity: String
        var unit_price: String
        var unit_weight_jin: String
        var unit: String
        var id: String { sync_id }
        var value: TXPurchaseHistoryLine {
            .init(sync_id:sync_id,expected_row_version:1,quantity:quantity,unit_price:unit_price,unit_weight_jin:unit_weight_jin,unit:unit)
        }
    }
    struct ExpectedChange {
        let key: String
        let version: Int64
        let operation: String
    }
    let order_sync_id: String
    let expected_row_version: Int64
    let activity_sync_id: String
    let activity_row_version: Int64
    let original_items: [Version]
    var lines: [Line]
    var remark: String
    var total: Decimal { lines.compactMap { $0.value.subtotal }.reduce(Decimal.zero,+) }
    var valid: Bool {
        !order_sync_id.isEmpty && !activity_sync_id.isEmpty && expected_row_version > 0 && expected_row_version < Int64.max &&
        activity_row_version > 0 && (1...30).contains(original_items.count) && (1...30).contains(lines.count) &&
        Set(original_items.map(\.sync_id)).count == original_items.count &&
        Set(lines.map(\.id)).count == lines.count &&
        original_items.allSatisfy { !$0.sync_id.isEmpty && $0.row_version > 0 && $0.row_version < Int64.max } &&
        lines.allSatisfy { line in
            line.value.valid && !line.fruit_sync_id.isEmpty && line.fruit_row_version > 0 &&
            (original_items.contains { $0.sync_id == line.id } || UUID(uuidString:line.id)?.uuidString.lowercased() == line.id)
        } && remark.count <= 1000 && total <= 1000000
    }
    var expectedChanges: [ExpectedChange] {
        let kept = Set(lines.map(\.id))
        var rows = original_items.filter { !kept.contains($0.sync_id) }.map {
            ExpectedChange(key:"purchase_item|" + $0.sync_id,version:$0.row_version+1,operation:"DELETE")
        }
        rows += lines.map { line in
            ExpectedChange(key:"purchase_item|" + line.id,version:(original_items.first { $0.sync_id == line.id }?.row_version ?? 0)+1,operation:"UPSERT")
        }
        rows.append(.init(key:"purchase_order|" + order_sync_id,version:expected_row_version+1,operation:"UPSERT"))
        return rows
    }
    private func items(_ snapshot: ReadOnlySnapshot, order: SyncEvent) -> [SyncEvent] {
        guard let oid = AndroidNumericIdentity.exact(order.payload["id"]) else { return [] }
        return snapshot.records.values.filter { $0.tableName == "purchase_item" && AndroidNumericIdentity.exact($0.payload["order_id"]) == oid }
    }
    func matches(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let order = snapshot.records["purchase_order|" + order_sync_id],
              order.rowVersion == expected_row_version, order.payload["date"]?.text == date,
              let activity = snapshot.records["purchase_activity|" + activity_sync_id],
              activity.rowVersion == activity_row_version, activity.payload["order_sync_id"]?.text == order_sync_id,
              activity.payload["purchase_type"]?.text == "TEMPORARY",
              Set(items(snapshot,order:order).map(\.syncId)) == Set(original_items.map(\.sync_id)),
              original_items.allSatisfy({ snapshot.records["purchase_item|" + $0.sync_id]?.rowVersion == $0.row_version }) else { return false }
        return lines.allSatisfy { line in
            guard let fruit = snapshot.records["fruit|" + line.fruit_sync_id],
                  fruit.rowVersion == line.fruit_row_version,
                  TXFundDataAdapter.number(fruit.payload["enabled"]) == 1,
                  let fid = AndroidNumericIdentity.exact(fruit.payload["id"]) else { return false }
            if original_items.contains(where: { $0.sync_id == line.id }) {
                return AndroidNumericIdentity.exact(snapshot.records["purchase_item|" + line.id]?.payload["fruit_id"]) == fid
            }
            return snapshot.versions["purchase_item|" + line.id] == nil
        }
    }
    private func equal(_ raw: JSONValue?, _ expected: Decimal) -> Bool {
        guard let actual = TXFundDataAdapter.number(raw) else { return false }
        return abs(actual-NSDecimalNumber(decimal:expected).doubleValue) < 0.000001
    }
    func readback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let order = snapshot.records["purchase_order|" + order_sync_id],
              order.payload["date"]?.text == date, equal(order.payload["total_cost"],total),
              order.payload["remark"]?.text == remark.trimmingCharacters(in:.whitespacesAndNewlines),
              snapshot.records["purchase_activity|" + activity_sync_id]?.rowVersion == activity_row_version,
              Set(items(snapshot,order:order).map(\.syncId)) == Set(lines.map(\.id)) else { return false }
        return lines.allSatisfy { line in
            guard let item = snapshot.records["purchase_item|" + line.id],
                  let fruit = snapshot.records["fruit|" + line.fruit_sync_id], fruit.rowVersion == line.fruit_row_version,
                  let fid = AndroidNumericIdentity.exact(fruit.payload["id"]),
                  AndroidNumericIdentity.exact(item.payload["fruit_id"]) == fid,
                  item.payload["fruit_name"]?.text == fruit.payload["name"]?.text,
                  item.payload["unit"]?.text == line.unit,
                  let q = TXPurchaseHistoryLine.decimal(line.quantity,places:3),
                  let p = TXPurchaseHistoryLine.decimal(line.unit_price,places:2),
                  let w = TXPurchaseHistoryLine.decimal(line.unit_weight_jin,places:3),
                  let c = line.value.subtotal else { return false }
            return equal(item.payload["quantity"],q) && equal(item.payload["unit_price"],p) &&
                equal(item.payload["unit_weight_jin"],w) && equal(item.payload["total_cost"],c)
        }
    }
    static func from(order: PurchaseOrderRow, snapshot: ReadOnlySnapshot) -> Self? {
        let detail = CloudPurchaseDetail(order:order,snapshot:snapshot)
        guard detail.status == .matched, let parent = snapshot.records["purchase_order|" + order.id] else { return nil }
        let acts = snapshot.records.values.filter { $0.tableName == "purchase_activity" && $0.payload["order_sync_id"]?.text == order.id }
        guard acts.count == 1, let act = acts.first, act.payload["purchase_type"]?.text == "TEMPORARY" else { return nil }
        let fruits = snapshot.records.values.filter { $0.tableName == "fruit" && TXFundDataAdapter.number($0.payload["enabled"]) == 1 }
        let lines = detail.items.compactMap { item -> Line? in
            guard let row = snapshot.records["purchase_item|" + item.id],
                  let fid = AndroidNumericIdentity.exact(row.payload["fruit_id"]),
                  let q = item.quantity, let p = item.unitPrice, let w = TXFundDataAdapter.number(row.payload["unit_weight_jin"]) else { return nil }
            let candidates = fruits.filter { AndroidNumericIdentity.exact($0.payload["id"]) == fid }
            guard candidates.count == 1, let fruit = candidates.first, fruit.payload["name"]?.text == item.name,
                  abs(q*1000-(q*1000).rounded()) < 0.00001,
                  abs(p*100-(p*100).rounded()) < 0.00001,
                  abs(w*1000-(w*1000).rounded()) < 0.00001 else { return nil }
            return Line(sync_id:row.syncId,fruit_sync_id:fruit.syncId,fruit_row_version:fruit.rowVersion,
                quantity:String(format:"%.3f",locale:Locale(identifier:"en_US_POSIX"),q),
                unit_price:String(format:"%.2f",locale:Locale(identifier:"en_US_POSIX"),p),
                unit_weight_jin:String(format:"%.3f",locale:Locale(identifier:"en_US_POSIX"),w),unit:item.unit)
        }
        guard lines.count == detail.items.count else { return nil }
        let versions = lines.compactMap { line -> Version? in
            guard let row = snapshot.records["purchase_item|" + line.id] else { return nil }
            return Version(sync_id:line.id,row_version:row.rowVersion)
        }
        let target = Self(order_sync_id:order.id,expected_row_version:parent.rowVersion,
            activity_sync_id:act.syncId,activity_row_version:act.rowVersion,original_items:versions,
            lines:lines,remark:parent.payload["remark"]?.text ?? "")
        return target.matches(snapshot,date:order.date) ? target : nil
    }
}

struct TXPurchaseItemsPanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let order: PurchaseOrderRow
    let bookID: String
    var autoStart = false
    @State private var attemptedAutoStart = false
    @State private var authorized = ""
    @State private var preservingStock = false
    @State private var editing = false
    @State private var working = false
    @State private var message = ""
    @State private var selection: TXPurchaseItemsTarget?
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var key: String { scope + "|" + order.id + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) + "|" + String(model.permissionRevision) }
    private var formal: Bool { model.selectedBook?.name.hasPrefix("iOS_TEST_") != true }
    private var eligible: Bool {
        model.selectedBookID == bookID && model.v34LocalCandidate &&
        (formal ? model.cachedV33Allows("purchase_items_v62") : model.selectedBook?.role.uppercased() == "OWNER")
    }
    private var active: Bool {
        eligible && authorized == key && !working && !model.isBusy && !model.isLedgerV33Busy &&
        !model.v33HasPending && model.errorMessage == nil
    }
    private func verify() async {
        let original = key
        authorized = ""; preservingStock = false
        guard eligible else { return }
        if formal {
            guard model.cachedV33Allows("purchase_items_v62"), key == original, !Task.isCancelled else { return }
            preservingStock = true; authorized = original; return
        }
        let independent = await model.v33Capability("purchase_items")
        guard key == original, !Task.isCancelled else { return }
        if independent { authorized = original; return }
        let inventory = await model.v33Capability("purchase_inventory_items")
        guard inventory, key == original, !Task.isCancelled else { return }
        preservingStock = true; authorized = original
    }
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            if eligible && authorized == key, let target = TXPurchaseItemsTarget.from(order:order,snapshot:model.snapshot) {
                Button(formal ? "编辑采购商品（新增／删除／更换）" : (preservingStock ? "编辑采购商品（保留盘点）" : "编辑采购商品（新增／删除／更换）")) {
                    selection = target; editing = true
                }.buttonStyle(.borderedProminent).disabled(!active)
                if preservingStock {
                    Text(model.cachedPurchaseFinanceV64("purchase_items_v62") ? "系统自动核验库存及未转账方案；保留原盘点、损耗和手工价格。已付款或后续财务关联继续保护。" : "保存前校验本日及后续库存的可售数量，原剩余、损耗和手工价格不改。存在关联营业、财务或不明确历史时不能保存。")
                        .font(.caption2).foregroundColor(.secondary)
                }
            }
            if eligible && !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
        .task(id:key) {
            await verify()
            if autoStart && !attemptedAutoStart && active,
               let target = TXPurchaseItemsTarget.from(order: order, snapshot: model.snapshot) {
                attemptedAutoStart = true
                selection = target; editing = true
            }
        }
        .onChange(of:scope) { _ in editing = false; selection = nil; message = "" }
        .sheet(isPresented:$editing) {
            if let target = selection {
                TXPurchaseItemsForm(target:target,snapshot:model.snapshot,preservingStock:preservingStock,financeLinked:model.cachedPurchaseFinanceV64("purchase_items_v62")) { edited in
                    editing = false; selection = nil
                    guard active, edited.matches(model.snapshot,date:order.date) else { message = "记录已变化，请重新核对"; return }
                    let original = scope, stockMode = preservingStock
                    working = true
                    Task {
                        let result = await model.v52SubmitPurchaseItems(edited,date:order.date,expectedScope:original,preservingStock:stockMode)
                        working = false
                        if original == scope { message = result; if result != TXLedgerV33Proposal.localSavedMessage { await verify() } }
                    }
                }
            }
        }
    }
}

struct TXPurchaseItemsForm: View {
    @Environment(\.dismiss) private var dismiss
    @State private var target: TXPurchaseItemsTarget
    @State private var fruitID = ""
    @State private var confirm = false
    let snapshot: ReadOnlySnapshot
    let preservingStock: Bool
    let financeLinked: Bool
    let directSave: Bool
    let onSave: (TXPurchaseItemsTarget) -> Void
    init(target: TXPurchaseItemsTarget,snapshot: ReadOnlySnapshot,preservingStock:Bool = false,financeLinked:Bool = false,directSave:Bool = false,onSave: @escaping (TXPurchaseItemsTarget) -> Void) {
        _target = State(initialValue:target); self.snapshot = snapshot; self.preservingStock = preservingStock; self.financeLinked = financeLinked; self.directSave = directSave; self.onSave = onSave
    }
    private var fruits: [SyncEvent] {
        snapshot.records.values.filter { $0.tableName == "fruit" && TXFundDataAdapter.number($0.payload["enabled"]) == 1 }
            .sorted { ($0.payload["name"]?.text ?? "") < ($1.payload["name"]?.text ?? "") }
    }
    private func add() {
        guard target.lines.count < 30, let f = fruits.first(where: { $0.syncId == fruitID }) else { return }
        target.lines.append(.init(sync_id:UUID().uuidString.lowercased(),fruit_sync_id:f.syncId,fruit_row_version:f.rowVersion,
            quantity:"1",unit_price:"0",unit_weight_jin:"0",unit:f.payload["default_unit"]?.text ?? "件"))
        fruitID = ""
    }
    private func replace(_ id: String, with fruitID: String) {
        guard let i = target.lines.firstIndex(where: { $0.id == id }),
              let f = fruits.first(where: { $0.syncId == fruitID }), target.lines[i].fruit_sync_id != fruitID else { return }
        target.lines[i] = .init(sync_id:UUID().uuidString.lowercased(),fruit_sync_id:f.syncId,fruit_row_version:f.rowVersion,
            quantity:"1",unit_price:"0",unit_weight_jin:"0",unit:f.payload["default_unit"]?.text ?? "件")
    }
    var body: some View {
        NavigationView {
            Form {
                ForEach($target.lines) { $line in
                    Section {
                        Picker("商品",selection:Binding(get:{line.fruit_sync_id},set:{replace(line.id,with:$0)})) {
                            ForEach(fruits,id:\.syncId) { Text($0.payload["name"]?.text ?? "").tag($0.syncId) }
                        }
                        HStack {
                            TXFastNumericField(text:$line.quantity,label:"数量")
                            TextField("单位",text:$line.unit)
                            TXFastNumericField(text:$line.unit_price,label:"单价")
                        }.frame(minHeight:32)
                        HStack {
                            Text("每件重量（斤）")
                            TXFastNumericField(text:$line.unit_weight_jin,label:"重量").frame(height:32)
                        }
                        Text("总价 " + (line.value.subtotal.map { NSDecimalNumber(decimal:$0).stringValue } ?? "待核对"))
                        Button("删除商品",role:.destructive) { let id = line.id; target.lines.removeAll { $0.id == id } }
                    }
                }
                Picker("新增商品",selection:$fruitID) {
                    Text("请选择").tag("")
                    ForEach(fruits,id:\.syncId) { Text($0.payload["name"]?.text ?? "").tag($0.syncId) }
                }
                Button("添加",action:add).disabled(fruitID.isEmpty || target.lines.count >= 30)
                TextField("备注",text:$target.remark)
                Text("采购合计 " + NSDecimalNumber(decimal:target.total).stringValue).bold()
                Text("至少保留一项商品。更换商品生成新明细身份，原明细删除；采购人、日期不变。仅独立临时采购。").font(.caption)
                if preservingStock {
                    Text("剩余库存、损耗、手工成本和零售价不修改；若盘点超过修改后的可售数量，服务器将拒绝保存。")
                        .font(.caption).foregroundColor(.secondary)
                }
                Button("保存修改") { if directSave { onSave(target) } else { confirm = true } }.disabled(!target.valid)
            }
            .navigationTitle("编辑采购商品")
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("关闭") { dismiss() } } }
            .confirmationDialog(financeLinked ? "确认保存？金额变化会使当日未转账方案失效。" : "确认保存全部商品明细？",isPresented:$confirm,titleVisibility:.visible) {
                Button("确认保存") { if target.valid { onSave(target) } }
                Button("取消",role:.cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
