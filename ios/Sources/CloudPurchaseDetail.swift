import Foundation

/// Read-only purchase relationship shared by history and inventory. Android
/// collaboration creates an explicit pair of sync IDs from the plan item ID.
/// Never guess the parent of a collaborative item from a stale numeric ID.
enum TXPurchaseParentIdentity {
    static func collaborationParent(_ item: SyncEvent) -> String? {
        let prefix = "collab-item-"
        guard item.tableName == "purchase_item", item.syncId.hasPrefix(prefix) else { return nil }
        return "collab-order-" + String(item.syncId.dropFirst(prefix.count))
    }
}

/// Cloud-only readback. Numeric Android IDs are not cross-device identities
/// unless the server has exactly one active parent with that ID.
struct CloudPurchaseDetail {
    enum Status: Equatable { case matched, amountDiffers, incomplete, ambiguous }
    struct Item: Identifiable {
        let id: String
        let name: String
        let quantity: Double?
        let unit: String
        let unitPrice: Double?
        let subtotal: Double?
    }

    let status: Status
    let items: [Item]
    let orderTotal: Double
    let itemTotal: Double?
    let difference: Double?
    let note: String

    /// Read-only lookup for a whole history list. Build once, rather than
    /// scanning every ledger event twice for every visible order.
    struct Index {
        fileprivate var parents: [Int64: [SyncEvent]] = [:]
        fileprivate var children: [Int64: [SyncEvent]] = [:]
        fileprivate var explicitChildren: [String: [SyncEvent]] = [:]
        private var activityTypes: [String: [String]] = [:]

        /// Presentation only. Duplicate or malformed activities remain
        /// ambiguous; the actual edit/delete still checks the live snapshot.
        func purchaseActivityTypes(orderID: String) -> [String] {
            activityTypes[orderID] ?? []
        }

        init(snapshot: ReadOnlySnapshot) {
            for event in snapshot.records.values {
                if event.tableName == "purchase_order",
                   let id = AndroidNumericIdentity.exact(event.payload["id"]) {
                    parents[id, default: []].append(event)
                } else if event.tableName == "purchase_activity", !event.isDeletion,
                          let orderID = event.payload["order_sync_id"]?.text {
                    activityTypes[orderID, default: []].append(event.payload["purchase_type"]?.text ?? "")
                } else if event.tableName == "purchase_item" {
                    if let parent = TXPurchaseParentIdentity.collaborationParent(event) {
                        explicitChildren[parent, default: []].append(event)
                    } else if let id = AndroidNumericIdentity.exact(event.payload["order_id"]) {
                        children[id, default: []].append(event)
                    }
                }
            }
        }
    }

    init(order: PurchaseOrderRow, snapshot: ReadOnlySnapshot) {
        self.init(order: order, snapshot: snapshot, index: Index(snapshot: snapshot))
    }

    init(order: PurchaseOrderRow, snapshot: ReadOnlySnapshot, index: Index) {
        orderTotal = order.totalCost
        guard let source = snapshot.records["purchase_order|" + order.id] else {
            status = .ambiguous; items = []; itemTotal = nil; difference = nil
            note = "云端父订单已消失，无法安全归属商品"
            return
        }
        let explicit = index.explicitChildren[order.id] ?? []
        let parentID = AndroidNumericIdentity.exact(source.payload["id"])
        let parents = parentID.flatMap { index.parents[$0] } ?? []
        let numericUnique = parents.count == 1 && parents[0].syncId == order.id
        // The explicit collaboration pair is authoritative for its own line,
        // not permission to attach any ambiguous numeric-only children.
        guard numericUnique || !explicit.isEmpty else {
            status = .ambiguous; items = []; itemTotal = nil; difference = nil
            note = parentID == nil ? "云端父订单缺少有效数字 ID，无法安全归属商品" :
                "云端父订单数字 ID 不唯一，不展示可能错挂的商品"
            return
        }
        let numeric = numericUnique ? (parentID.flatMap { index.children[$0] } ?? []) : []
        let children = (explicit + numeric).sorted { $0.syncId < $1.syncId }
        items = children.map { event in
            let name = event.payload["fruit_name"]?.text ?? ""
            return Item(
                id: event.syncId, name: name.isEmpty ? "未命名商品" : name,
                quantity: Self.nonnegative(event.payload["quantity"]),
                unit: event.payload["unit"]?.text ?? "",
                unitPrice: Self.nonnegative(event.payload["unit_price"]),
                subtotal: Self.nonnegative(event.payload["total_cost"]))
        }
        guard !items.isEmpty else {
            status = .incomplete; itemTotal = nil; difference = nil
            note = "云端只有采购订单，暂未读取到商品明细；不能把空明细判断为零采购"
            return
        }
        guard let expected = Self.cents(Self.nonnegative(source.payload["total_cost"])),
              items.allSatisfy({ Self.cents($0.subtotal) != nil }) else {
            status = .incomplete; itemTotal = nil; difference = nil
            note = "采购订单或商品金额字段缺失，无法进行金额核对"
            return
        }
        let actual = items.reduce(Int64(0)) { $0 + (Self.cents($1.subtotal) ?? 0) }
        itemTotal = Double(actual) / 100
        difference = Double(expected - actual) / 100
        if expected == actual {
            status = .matched
            note = "云端订单金额与已读取商品明细合计一致；不代表 Android 已完成本机同步"
        } else {
            status = .amountDiffers
            note = "云端订单金额与当前商品明细有差额，请在 Android 完成同步后刷新核对"
        }
    }

    private static func nonnegative(_ raw: JSONValue?) -> Double? {
        guard let raw else { return nil }
        let value: Double
        switch raw {
        case .exactInteger(let identity): value = Double(identity)
        case .number(let number): value = number
        case .string(let text):
            guard let parsed = Double(text) else { return nil }
            value = parsed
        default: return nil
        }
        return value.isFinite && value >= 0 ? value : nil
    }

    private static func cents(_ amount: Double?) -> Int64? {
        guard let amount, amount >= 0, amount < 100_000_000_000 else { return nil }
        return Int64((amount * 100).rounded())
    }
}