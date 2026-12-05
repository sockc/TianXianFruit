import XCTest
@testable import TianXianFruit

final class TXDirectPurchaseRouteTests: XCTestCase {
    func testExactActivityKind() {
        XCTAssertEqual(TXDirectPurchaseRoute.classify(["TEMPORARY"]), .temporary)
        XCTAssertEqual(TXDirectPurchaseRoute.classify(["PLANNED"]), .planned)
        for ambiguous in [[], ["TEMPORARY", "PLANNED"], ["PLANNED", "PLANNED"], [""]] {
            XCTAssertNil(TXDirectPurchaseRoute.classify(ambiguous))
        }
    }
    func testDirectEditorKeepsPlanProtocolAndPermission() {
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .temporary, history: true, items: true, plan: true), .items)
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .temporary, history: true, items: false, plan: false), .history)
        XCTAssertNil(TXDirectPurchaseRoute.editor(kind: .temporary, history: false, items: false, plan: true))
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .planned, history: true, items: true, plan: true), .planned)
        XCTAssertNil(TXDirectPurchaseRoute.editor(kind: .planned, history: true, items: true, plan: false))
        XCTAssertNil(TXDirectPurchaseRoute.editor(kind: nil, history: true, items: true, plan: true))
    }
}
