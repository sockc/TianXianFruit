import XCTest
@testable import TianXianFruit

final class TXPurchaseHistoryTests: XCTestCase {
    func testNumericPrecisionAndTotal() {
        var line = TXPurchaseHistoryLine(sync_id: "item", expected_row_version: 3,
            quantity: "2.125", unit_price: "3.50", unit_weight_jin: "1.5", unit: "件")
        XCTAssertTrue(line.valid)
        XCTAssertEqual(line.subtotal, Decimal(string: "7.44"))
        line.unit_price = "3.501"
        XCTAssertFalse(line.valid)
        line.unit_price = "3.50"; line.quantity = "0"
        XCTAssertFalse(line.valid)
    }
    func testDuplicateAndMissingVersionsRejected() {
        let line = TXPurchaseHistoryLine(sync_id: "item", expected_row_version: 3,
            quantity: "2", unit_price: "3", unit_weight_jin: "0", unit: "件")
        var target = TXPurchaseHistoryTarget(order_sync_id: "order", expected_row_version: 2,
            activity_sync_id: "activity", activity_row_version: 1, action: "edit",
            buyer_sync_id: "partner", remark: "", lines: [line])
        XCTAssertTrue(target.valid)
        target.lines.append(line)
        XCTAssertFalse(target.valid)
    }
}
