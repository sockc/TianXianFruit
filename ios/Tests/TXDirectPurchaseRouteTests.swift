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
    func testSimpleHistoryPreferenceRespectsDependenciesAndAuthorization() {
        let date = "2026-11-25"
        var snapshot = ReadOnlySnapshot()
        XCTAssertTrue(TXDirectPurchaseRoute.preferSimpleHistory(date: date, snapshot: snapshot, financeProofAllowed: false))
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .temporary, history: true, items: true, plan: false, preferHistory: true), .history)
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .temporary, history: false, items: true, plan: false, preferHistory: true), .items)
        snapshot.apply([SyncEvent(tableName: "daily_cash_settlement", syncId: "d", rowVersion: 1,
            operation: "UPSERT", payload: ["date": .string(date)])])
        XCTAssertFalse(TXDirectPurchaseRoute.preferSimpleHistory(date: date, snapshot: snapshot, financeProofAllowed: false))
        XCTAssertTrue(TXDirectPurchaseRoute.preferSimpleHistory(date: date, snapshot: snapshot, financeProofAllowed: true))
        XCTAssertEqual(TXDirectPurchaseRoute.editor(kind: .planned, history: true, items: true, plan: true, preferHistory: true), .planned)
    }
    func testBusinessEditorPrefersAuthorizedLinkedReceiptCorrection() {
        XCTAssertEqual(TXFormalBusinessWorkspaceMode.initial([.unified,.linked], billReservation: false, receiptEditable: false), .linked)
        XCTAssertEqual(TXFormalBusinessWorkspaceMode.initial([.unified,.linked], billReservation: false, receiptEditable: true), .unified)
        XCTAssertEqual(TXFormalBusinessWorkspaceMode.initial([.linked], billReservation: false), .linked)
        XCTAssertEqual(TXFormalBusinessWorkspaceMode.initial([.unified,.linked,.bill], billReservation: true, receiptEditable: false), .bill)
        XCTAssertEqual(TXFormalBusinessWorkspaceMode.initial([.unified,.linked,.counts], billReservation: false, preferred: .counts, receiptEditable: false), .counts)
        XCTAssertNil(TXFormalBusinessWorkspaceMode.initial([.linked], billReservation: true))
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
