import XCTest
@testable import TianXianFruit

final class TXDirectPurchaseRouteTests: XCTestCase {
    func testCloseOnlyAfterDurableLocalSaveOrVerifiedServerReadback() {
        XCTAssertTrue(TXHistorySaveOutcome.canClose(TXLedgerV33Proposal.localSavedMessage))
        XCTAssertTrue(TXHistorySaveOutcome.canClose(TXHistorySaveOutcome.verifiedServerMessage))
        for message in ["", "服务端已提交，等待原操作同步回读；本地草稿保留，不能重复提交",
                        "营业操作回执已保存；等待自然日来源与凌晨记录双路回读，禁止重复提交",
                        "身份验证未完成，未提交操作", "记录已变化，请重新核对"] {
            XCTAssertFalse(TXHistorySaveOutcome.canClose(message))
        }
    }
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
