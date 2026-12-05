import XCTest
@testable import TianXianFruit

final class TXSavedDailyReadTests: XCTestCase {
    private let date = "2026-11-25"
    private let parentID: Int64 = 43_866_149_000_000_001
    private func event(_ table: String, _ id: String, _ fields: [String: JSONValue],
                       date: String? = nil, version: Int64 = 1, operation: String = "UPSERT") -> SyncEvent {
        var body = fields
        body["date"] = .string(date ?? self.date)
        return SyncEvent(tableName: table, syncId: id, rowVersion: version, operation: operation, payload: body)
    }
    private func parent(_ id: String = "daily") -> SyncEvent {
        event("daily_cash_settlement", id, [
            "id": .exactInteger(parentID), "revenue": .number(100), "purchase_cost": .number(40),
            "expense": .number(5), "profit": .number(55), "status": .number(2)])
    }
    private func transfer(parent: Int64? = nil, date: String? = nil, kind: String = "DAILY") -> SyncEvent {
        event("settlement_transfer", "transfer", [
            "settlement_id": .exactInteger(parent ?? parentID),
            "from_partner_id": .number(1), "to_partner_id": .number(2),
            "from_partner_name": .string("甲"), "to_partner_name": .string("乙"),
            "amount": .number(30), "settled_amount": .number(10), "settlement_kind": .string(kind)
        ], date: date)
    }

    func testSavedDailyWinsWithoutProfitDistributionOrCurrentRules() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([parent(), transfer(), event("settlement_partner", "fund", [
            "settlement_id": .exactInteger(parentID), "partner_id": .number(2),
            "partner_name": .string("旧名"), "profit_share": .number(55), "balance": .number(30)
        ])])
        let result = TXSavedDailyReadPolicy.inspect(snapshot, date: date)
        XCTAssertEqual(result.mode, .saved)
        XCTAssertTrue(result.allocations.isEmpty)
        XCTAssertEqual(result.funds.count, 1)
        XCTAssertEqual(result.linkedTransferIDs, Set(["transfer"]))
        XCTAssertEqual(TXSavedDailyReadPolicy.amount(result.parents[0], "profit"), "55")
        XCTAssertEqual(TXSavedDailyReadPolicy.amount(result.transfers[0], "settled_amount"), "10")
        XCTAssertEqual(TXSavedDailyReadPolicy.recordedStatus(result.parents[0]), "部分结算（原始状态）")
    }

    func testMissingMoneyIsNotZeroAndNoTransfersDoesNotInferPaid() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([event("daily_cash_settlement", "daily", [
            "id": .exactInteger(parentID), "profit": .number(0), "expense": .null
        ])])
        let result = TXSavedDailyReadPolicy.inspect(snapshot, date: date)
        XCTAssertEqual(result.mode, .saved)
        XCTAssertNotNil(result.note)
        XCTAssertEqual(TXSavedDailyReadPolicy.amount(result.parents[0], "profit"), "0")
        XCTAssertEqual(TXSavedDailyReadPolicy.amount(result.parents[0], "expense"), "待核对")
        XCTAssertEqual(TXSavedDailyReadPolicy.amount(result.parents[0], "revenue"), "待核对")
        XCTAssertEqual(TXSavedDailyReadPolicy.recordedStatus(result.parents[0]), "原始状态待核对")
        XCTAssertTrue(result.linkedTransferIDs.isEmpty)
    }

    func testOrphanDuplicateWrongParentAndCrossDateAreReviewNotPreview() {
        for rows in [
            [transfer()],
            [parent(), parent("duplicate"), transfer()],
            [parent(), transfer(parent: parentID + 1)],
            [parent(), transfer(date: "2026-11-26")]
        ] {
            var snapshot = ReadOnlySnapshot()
            snapshot.apply(rows)
            let result = TXSavedDailyReadPolicy.inspect(snapshot, date: date)
            XCTAssertEqual(result.mode, .review)
            XCTAssertTrue(result.linkedTransferIDs.isEmpty)
        }
    }

    func testStandaloneCutoffDoesNotCreateDailyOrInferStatus() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([transfer(parent: 0, kind: "CUTOFF")])
        XCTAssertEqual(TXSavedDailyReadPolicy.inspect(snapshot, date: date).mode, .preview)
        snapshot.apply([parent()])
        let saved = TXSavedDailyReadPolicy.inspect(snapshot, date: date)
        XCTAssertEqual(saved.mode, .saved)
        XCTAssertTrue(saved.transfers.isEmpty)
        XCTAssertEqual(TXSavedDailyReadPolicy.recordedStatus(saved.parents[0]), "部分结算（原始状态）")
    }

    func testDeletedParentIsNotResurrectedFromOldReplay() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([parent(), event("daily_cash_settlement", "daily", [:], version: 2, operation: "DELETE"), parent()])
        XCTAssertEqual(TXSavedDailyReadPolicy.inspect(snapshot, date: date).mode, .preview)
    }
}
