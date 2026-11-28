import XCTest
@testable import TianXianFruit

final class TXBusinessHistoryTests: XCTestCase {
    func testRevenueProfitAndIdentityValidation() {
        let row = TXBusinessHistoryCollector(partner_sync_id: "p", wechat: "120", alipay: "10", cash: "5")
        var t = TXBusinessHistoryTarget(record_sync_id: "sale", expected_row_version: 3,
            action: "edit", collectors: [row], expense: "0", opening: "20", closing: "10", start: "16:00", end: "23:59")
        XCTAssertTrue(t.valid)
        XCTAssertEqual(t.revenue, Decimal(135))
        XCTAssertEqual(t.profit, Decimal(125))
        t.collectors.append(row)
        XCTAssertFalse(t.valid)
        t.collectors = [row]
        t.end = "16:00"
        XCTAssertFalse(t.valid)
    }
}
