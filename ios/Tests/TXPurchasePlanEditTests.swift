import XCTest
@testable import TianXianFruit

final class TXPurchasePlanEditTests: XCTestCase {
    func testExactSetAndAmounts() {
        let tables = ["purchase_order","purchase_item","purchase_activity","purchase_plan","purchase_plan_item","purchase_collaboration"]
        let versions = tables.map { TXPurchasePlanDeleteTarget.Version(table_name:$0,sync_id:$0,row_version:2) }
        let line = TXPurchasePlanEditTarget.Line(sync_id:"purchase_item",expected_row_version:2,
            collaboration_sync_id:"purchase_collaboration",quantity:"3.125",unit_price:"20.10",unit_weight_jin:"2",unit:"件")
        var t = TXPurchasePlanEditTarget(order_sync_id:"purchase_order",versions:versions,remark:"修正",lines:[line])
        XCTAssertTrue(t.valid)
        XCTAssertEqual(t.total,Decimal(string:"62.81")!)
        XCTAssertEqual(t.changedVersions.count,3)
        t.lines.append(line)
        XCTAssertFalse(t.valid)
        t.lines = [line]
        t.lines[0].unit_price = "20.101"
        XCTAssertFalse(t.valid)
    }
}
