import Foundation

/// V64 uses the legacy purchase target plus an explicit finance proof.
/// This proof is never sent to the old routes.
struct TXPurchaseFinanceV64Proof: Codable, Equatable {
    struct Version: Codable, Equatable {
        let table_name: String
        let sync_id: String
        let row_version: Int64
        let deleted: Bool
        var key: String { table_name + "|" + sync_id }
    }
    static let tables: Set<String> = ["profit_distribution", "daily_cash_settlement", "settlement_partner", "settlement_transfer"]
    static let features: Set<String> = ["purchase_plan_edit", "purchase_plan_delete", "purchase_history", "purchase_items_v62"]
    let versions: [Version]
    var valid: Bool {
        versions.count <= 500 && Set(versions.map(\.key)).count == versions.count &&
        versions.allSatisfy { Self.tables.contains($0.table_name) && !$0.sync_id.isEmpty &&
            $0.sync_id.count <= 80 && $0.row_version > 0 && $0.row_version < Int64.max }
    }
    func matches(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, versions.allSatisfy({ v in
            snapshot.versions[v.key] == v.row_version &&
                (v.deleted ? snapshot.records[v.key] == nil :
                    snapshot.records[v.key]?.payload["date"]?.text == date)
        }) else { return false }
        let live = snapshot.records.values.filter { Self.tables.contains($0.tableName) && $0.payload["date"]?.text == date }
        return Set(live.map(\.logicalKey)) == Set(versions.filter { !$0.deleted }.map(\.key))
    }
    func receiptMatches(_ changes: [TXLedgerV33Receipt.Change], invalidate: Bool) -> Bool {
        guard valid else { return false }
        let actual = changes.filter { Self.tables.contains($0.table_name) }
        let expected = invalidate ? versions.filter { !$0.deleted } : []
        return actual.count == expected.count && expected.allSatisfy { v in
            actual.contains { $0.key == v.key && $0.row_version == v.row_version + 1 && $0.operation == "DELETE" }
        }
    }
    func readback(_ snapshot: ReadOnlySnapshot, invalidate: Bool) -> Bool {
        valid && versions.allSatisfy { v in
            let deleted = v.deleted || invalidate
            return snapshot.versions[v.key] == v.row_version + (invalidate && !v.deleted ? 1 : 0) &&
                (deleted ? snapshot.records[v.key] == nil : snapshot.records[v.key]?.rowVersion == v.row_version)
        }
    }
    static func endpoint(_ feature: String) -> String? {
        switch feature {
        case "purchase_plan_edit": return "purchase/plan-edit"
        case "purchase_plan_delete": return "purchase/plan-delete"
        case "purchase_history": return "purchase/history"
        case "purchase_items_v62": return "purchase/items"
        default: return nil
        }
    }
}

struct TXPurchaseFinanceV64Preview: Decodable {
    let order_sync_id: String?
    let purchase_plan_edit: TXPurchasePlanEditTarget?
    let purchase_plan_delete: TXPurchasePlanDeleteTarget?
    let finance_proof: TXPurchaseFinanceV64Proof
    var orderID: String? { order_sync_id ?? purchase_plan_edit?.order_sync_id ?? purchase_plan_delete?.order_sync_id }
}
