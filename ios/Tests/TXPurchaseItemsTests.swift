import XCTest
@testable import TianXianFruit

final class TXPurchaseItemsTests: XCTestCase {
    func testReplacementChanges() {
        let line = TXPurchaseItemsTarget.Line(sync_id:"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
            fruit_sync_id:"fruit",fruit_row_version:3,quantity:"2",unit_price:"10",unit_weight_jin:"0",unit:"件")
        var t = TXPurchaseItemsTarget(order_sync_id:"order",expected_row_version:3,
            activity_sync_id:"activity",activity_row_version:2,original_items:[.init(sync_id:"old",row_version:4)],
            lines:[line],remark:"")
        XCTAssertTrue(t.valid)
        XCTAssertEqual(t.total,Decimal(20))
        XCTAssertEqual(t.expectedChanges.count,3)
        XCTAssertTrue(t.expectedChanges.contains { $0.key == "purchase_item|old" && $0.operation == "DELETE" && $0.version == 5 })
        t.lines = []
        XCTAssertFalse(t.valid)
    }
}
