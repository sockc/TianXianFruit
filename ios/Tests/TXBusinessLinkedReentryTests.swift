import XCTest
@testable import TianXianFruit

final class TXBusinessLinkedReentryTests: XCTestCase {
    func testRawDeductionExactlyOnce() {
        var row = TXBusinessLinkedReentryTarget.Source(partner_sync_id:"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
            partner_name:"甲",natural_revision:4,previous_revision:2,following_revision:3,
            previous:["10","0","0"],following:["20","0","0"],wechat:"90",alipay:"0",cash:"0",
            deduct_wechat:true,deduct_alipay:true,deduct_cash:true)
        XCTAssertEqual(row.adjusted, [Decimal(100),0,0])
        row.deduct_wechat = false
        XCTAssertEqual(row.adjusted,[Decimal(110),0,0])
        row.wechat = "1.001"
        XCTAssertNil(row.adjusted)
    }
}
