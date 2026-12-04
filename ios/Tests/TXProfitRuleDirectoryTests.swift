import XCTest
@testable import TianXianFruit

final class TXProfitRuleDirectoryTests: XCTestCase {
    func testReadoutPreservesRulesAndFlagsDuplicates() {
        var s = ReadOnlySnapshot()
        s.apply([
            .init(tableName: "partner", syncId: "p", rowVersion: 1, operation: "UPSERT", payload: ["id": .number(1), "name": .string("甲"), "enabled": .number(1)]),
            .init(tableName: "profit_rule", syncId: "r", rowVersion: 1, operation: "UPSERT", payload: ["partner_id": .number(1), "percent": .number(60), "is_settlement_center": .number(1)]),
            .init(tableName: "profit_rule", syncId: "r2", rowVersion: 1, operation: "UPSERT", payload: ["partner_id": .number(1), "percent": .number(40)])
        ])
        let result = TXProfitRuleReadout.inspect(s)
        XCTAssertEqual(result.rows.count, 1)
        XCTAssertEqual(result.total, 60)
        XCTAssertTrue(result.rows[0].centerFlag)
        XCTAssertEqual(s.records.count, 3)
        XCTAssertFalse(result.warnings.isEmpty)
    }
    func testLegacyRuleReadoutShowsExactAndroidDefaultWithoutMutatingRows() {
        var s = ReadOnlySnapshot()
        s.apply([
            .init(tableName: "partner", syncId: "p1", rowVersion: 1, operation: "UPSERT", payload: ["id": .number(1), "name": .string("甲"), "enabled": .number(1)]),
            .init(tableName: "partner", syncId: "p2", rowVersion: 1, operation: "UPSERT", payload: ["id": .number(2), "name": .string("乙"), "enabled": .number(1)]),
            .init(tableName: "profit_rule", syncId: "r1", rowVersion: 1, operation: "UPSERT", payload: ["id": .exactInteger(43866149000000002), "partner_id": .number(1), "percent": .number(60)]),
            .init(tableName: "profit_rule", syncId: "r2", rowVersion: 1, operation: "UPSERT", payload: ["id": .exactInteger(43866149000000001), "partner_id": .number(2), "percent": .number(40)])
        ])
        let report = TXProfitRuleReadout.inspect(s)
        XCTAssertEqual(report.effectiveCenterID, "r2")
        XCTAssertFalse(report.centerIsExplicit)
        XCTAssertTrue(report.warnings.isEmpty)
        XCTAssertNil(s.records["profit_rule|r2"]?.payload["is_settlement_center"])
        let proposal = TXProfitRuleReadout.confirmationRows(s)
        XCTAssertEqual(proposal?.count, 2)
        XCTAssertEqual(proposal?.first(where: { $0.center })?.id, "r2")
        XCTAssertEqual(proposal?.first(where: { $0.id == "r1" })?.percent, "60.000")
        XCTAssertEqual(proposal?.first(where: { $0.id == "r2" })?.expected_row_version, 1)
        var missing = s
        missing.apply([.init(tableName: "partner", syncId: "p3", rowVersion: 1, operation: "UPSERT", payload: ["id": .number(3), "name": .string("丙"), "enabled": .number(1)])])
        XCTAssertNil(TXProfitRuleReadout.confirmationRows(missing))
        s.apply([.init(tableName: "profit_rule", syncId: "r1", rowVersion: 2, operation: "UPSERT", payload: ["id": .exactInteger(43866149000000002), "partner_id": .number(1), "percent": .number(60), "is_settlement_center": .number(1)])])
        XCTAssertEqual(TXProfitRuleReadout.inspect(s).effectiveCenterID, "r1")
        XCTAssertTrue(TXProfitRuleReadout.inspect(s).centerIsExplicit)
        XCTAssertNil(TXProfitRuleReadout.confirmationRows(s))
        s.apply([.init(tableName: "profit_rule", syncId: "r1", rowVersion: 3, operation: "UPSERT", payload: ["id": .exactInteger(43866149000000002), "partner_id": .number(1), "percent": .number(60), "is_settlement_center": .null])])
        XCTAssertNil(TXProfitRuleReadout.inspect(s).effectiveCenterID)
        XCTAssertFalse(TXProfitRuleReadout.inspect(s).warnings.isEmpty)
        XCTAssertNil(TXProfitRuleReadout.confirmationRows(s))
    }
    func testPartnerProposalIsRenameOnly() {
        var p = TXBasicEdit(table: "partner", sync_id: "p", expected_row_version: 3, name: "甲新")
        XCTAssertTrue(p.valid)
        p.enabled = 0
        XCTAssertFalse(p.valid)
        XCTAssertFalse(TXBasicEdit(table: "partner", sync_id: UUID().uuidString, expected_row_version: 0, name: "新").valid)
    }
}
