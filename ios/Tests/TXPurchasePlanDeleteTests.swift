import XCTest
@testable import TianXianFruit

final class TXPurchasePlanDeleteTests: XCTestCase {
    func testTargetRequiresUniqueCompleteSet() {
        let tables = ["purchase_order","purchase_item","purchase_activity","purchase_plan","purchase_plan_item","purchase_collaboration"]
        let rows = tables.map { TXPurchasePlanDeleteTarget.Version(table_name: $0, sync_id: $0, row_version: 2) }
        XCTAssertTrue(TXPurchasePlanDeleteTarget(order_sync_id: "purchase_order", versions: rows).valid)
        XCTAssertFalse(TXPurchasePlanDeleteTarget(order_sync_id: "wrong", versions: rows).valid)
        XCTAssertFalse(TXPurchasePlanDeleteTarget(order_sync_id: "purchase_order", versions: rows + [rows[1]]).valid)
        XCTAssertFalse(TXPurchasePlanDeleteTarget(order_sync_id: "purchase_order", versions: Array(rows.dropLast())).valid)
        XCTAssertTrue(rows[0].deleting)
        XCTAssertFalse(rows[3].deleting)
    }
}
