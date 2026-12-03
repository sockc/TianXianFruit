import XCTest
@testable import TianXianFruit

final class TXPurchasePrice133Tests: XCTestCase {
    func testAutoPriceUsesLatestUniquePositivePrice() {
        let older = PurchaseLastPrice(price: 12, unit: "箱", date: "2026-12-01")
        let current = PurchaseLastPrice(price: 15.5, unit: "箱", date: "2026-12-02")
        XCTAssertEqual(PurchaseLastPricePolicy.unambiguousPrice([older, current, current]), "15.50")
        XCTAssertNil(PurchaseLastPricePolicy.unambiguousPrice([older, current,
            PurchaseLastPrice(price: 16, unit: "箱", date: current.date)]))
        XCTAssertNil(PurchaseLastPricePolicy.unambiguousPrice([]))
        XCTAssertNil(PurchaseLastPricePolicy.unambiguousPrice([.init(price: 0, unit: "箱", date: current.date)]))
        XCTAssertNil(PurchaseLastPricePolicy.unambiguousPrice([.init(price: 1.234, unit: "箱", date: current.date)]))
    }
}
