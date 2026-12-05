import XCTest
@testable import TianXianFruit

final class TXFundDataAdapterTests: XCTestCase {
    private func event(_ table: String, _ key: String,
                       _ payload: [String: JSONValue]) -> SyncEvent {
        SyncEvent(tableName: table, syncId: key, rowVersion: 1,
                  operation: "UPSERT", payload: payload)
    }

    private func source() -> ReadOnlySnapshot {
        var s = ReadOnlySnapshot()
        s.apply([
            event("partner", "a", ["id": .number(1), "name": .string("甲"), "enabled": .number(1)]),
            event("partner", "b", ["id": .number(2), "name": .string("乙"), "enabled": .number(1)]),
            event("profit_rule", "r1", ["id": .number(1), "partner_id": .number(1),
                                       "percent": .number(50), "is_settlement_center": .number(1)]),
            event("profit_rule", "r2", ["id": .number(2), "partner_id": .number(2),
                                       "percent": .number(50), "is_settlement_center": .number(0)]),
            event("purchase_order", "p", ["date": .string("2026-11-01"),
                "buyer_id": .number(1), "buyer_name": .string("甲"), "total_cost": .number(40)]),
            event("store_daily_record", "s", ["date": .string("2026-11-01"),
                "revenue": .number(100), "expense": .number(0),
                "opening_stock_value": .number(0), "stock_left_value": .number(0),
                "wechat_income": .number(100), "wechat_collector_id": .number(2),
                "wechat_collector_name": .string("乙"),
                "alipay_income": .number(0), "cash_income": .number(0),
                "receipt_splits_json": .string("[]")])
        ])
        return s
    }

    func testUnsettledBusinessDayAndFullHistory() {
        let r = TXFundDataAdapter.evaluate(source(), until: "2026-11-25")
        XCTAssertNil(r.blocker)
        XCTAssertEqual(r.rows.first(where: { $0.id == "a" })?.balance, 70)
        XCTAssertEqual(r.rows.first(where: { $0.id == "b" })?.balance, -70)
        XCTAssertEqual(r.rows.first(where: { $0.id == "a" })?.isCenter, true)
    }

    func testLegacyMissingCenterMarkerMatchesExplicitZero() {
        var s = source()
        let before = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        s.apply([SyncEvent(tableName: "profit_rule", syncId: "r2", rowVersion: 2, operation: "UPSERT",
            payload: ["id": .number(2), "partner_id": .number(2), "percent": .number(50)])])
        let after = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNil(after.blocker)
        XCTAssertEqual(before.rows.map(\.balance), after.rows.map(\.balance))
        XCTAssertEqual(before.rows.map(\.isCenter), after.rows.map(\.isCenter))
        XCTAssertEqual(TXFundDataAdapter.settlementCenterMarker(nil), 0)
        XCTAssertEqual(TXFundDataAdapter.settlementCenterMarker(.string("1")), 1)
        for marker: JSONValue in [.null, .string(""), .number(2), .number(0.5)] {
            XCTAssertNil(TXFundDataAdapter.settlementCenterMarker(marker))
        }
    }

    func testMissingAllCenterMarkersUsesExistingRuleOrder() {
        var s = source()
        s.apply([
            SyncEvent(tableName: "profit_rule", syncId: "r1", rowVersion: 2, operation: "UPSERT",
                      payload: ["id": .number(1), "partner_id": .number(1), "percent": .number(50)]),
            SyncEvent(tableName: "profit_rule", syncId: "r2", rowVersion: 2, operation: "UPSERT",
                      payload: ["id": .number(2), "partner_id": .number(2), "percent": .number(50)])
        ])
        let result = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNil(result.blocker)
        XCTAssertEqual(result.rows.first(where: { $0.isCenter })?.id, "a")
        XCTAssertEqual(result.rows.first(where: { $0.id == "a" })?.balance, 70)
    }

    func testPartialAndFullyRegisteredCutoff() {
        var s = source()
        s.apply([
            event("settlement_transfer", "t", [
                "date": .string("2026-11-02"), "settlement_id": .number(0),
                "settlement_kind": .string("CUTOFF_CENTER"), "amount": .number(70),
                "settled_amount": .number(20), "from_partner_id": .number(2),
                "to_partner_id": .number(1), "from_partner_name": .string("乙"),
                "to_partner_name": .string("甲"), "focus_partner_id": .number(2)
            ])
        ])
        let r = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNil(r.blocker)
        XCTAssertEqual(r.rows.first(where: { $0.id == "b" })?.balance, -50)
        s.apply([event("settlement_transfer", "t2", [
            "date": .string("2026-11-03"), "settlement_id": .number(0),
            "settlement_kind": .string("CUTOFF_CENTER"), "amount": .number(50),
            "settled_amount": .number(50), "from_partner_id": .number(2),
            "to_partner_id": .number(1), "from_partner_name": .string("乙"),
            "to_partner_name": .string("甲"), "focus_partner_id": .number(2)
        ])])
        let cleared = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNil(cleared.blocker)
        XCTAssertTrue(cleared.rows.allSatisfy { $0.balance == 0 })
        let before = TXFundDataAdapter.evaluate(s, until: "2026-11-02")
        XCTAssertEqual(before.rows.first(where: { $0.id == "b" })?.balance, -50)
    }

    func testNumericIdentityCollisionAndMissingMoneyBlock() {
        var s = source()
        s.apply([event("partner", "collision", ["id": .number(2), "name": .string("丙"),
                                                 "enabled": .number(1)])])
        let r = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNotNil(r.blocker)
        XCTAssertTrue(r.rows.isEmpty)
        XCTAssertNil(TXFundDataAdapter.number(.null))
        XCTAssertNil(TXFundDataAdapter.number(.string("invalid")))
    }

    func testReceiptBackedAliasRetainsHistoricalBalance() {
        var s = source()
        let before = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        s.apply([SyncEvent(tableName: "partner", syncId: "a", rowVersion: 2, operation: "UPSERT",
            payload: ["id": .number(1), "name": .string("甲新"), "enabled": .number(1),
                TXHistoricalPartnerNames.field: .array([.string("甲"), .string("甲新")])])])
        let after = TXFundDataAdapter.evaluate(s, until: "2026-11-25")
        XCTAssertNil(after.blocker)
        XCTAssertEqual(before.rows.map(\.balance), after.rows.map(\.balance))
        XCTAssertEqual(after.rows.first(where: { $0.id == "a" })?.name, "甲新")
        s.apply([event("partner", "another", ["id": .number(3), "name": .string("甲"), "enabled": .number(1)])])
        XCTAssertNotNil(TXFundDataAdapter.evaluate(s, until: "2026-11-25").blocker)
    }

    private func dated(_ epochs: [(String, String, String, String)]) -> TXDatedRulesV69.Schedule {
        func group(_ date: String?, _ a: String, _ b: String, _ center: String) -> TXDatedRulesV69.Group {
            .init(effective_from: date, ratios: [.init(partner_id: "1", percent: a),
                .init(partner_id: "2", percent: b)], center_partner_id: center)
        }
        return .init(book_id: "11111111-2222-3333-4444-555555555555", protected_through: "2026-10-31",
            people: [.init(partner_id: "1", sync_id: "a", enabled: true), .init(partner_id: "2", sync_id: "b", enabled: true)],
            baseline: group(nil, "50", "50", "1"), versions: epochs.map { group($0.0, $0.1, $0.2, $0.3) })
    }

    func testDatedFallbackMultipleEpochsAndNoLegacyFallback() {
        var s = source()
        s.apply([event("store_daily_record", "s2", ["date": .string("2026-11-02"),
            "revenue": .number(100), "expense": .number(0), "opening_stock_value": .number(0),
            "stock_left_value": .number(0), "wechat_income": .number(100),
            "wechat_collector_id": .number(2), "wechat_collector_name": .string("乙"),
            "alipay_income": .number(0), "cash_income": .number(0), "receipt_splits_json": .string("[]")])])
        let schedule = dated([("2026-11-01","70","30","1"), ("2026-11-02","20","80","1")])
        let first = TXFundDataAdapter.evaluate(s, until: "2026-11-01", datedSchedule: schedule, datedRequired: true)
        let second = TXFundDataAdapter.evaluate(s, until: "2026-11-02", datedSchedule: schedule, datedRequired: true)
        XCTAssertNil(first.blocker); XCTAssertNil(second.blocker)
        XCTAssertEqual(first.rows.first(where: { $0.id == "b" })?.balance, -82)
        XCTAssertEqual(second.rows.first(where: { $0.id == "b" })?.balance, -102)
        XCTAssertNotNil(TXFundDataAdapter.evaluate(s, until: "2026-11-02", datedRequired: true).blocker)
    }

    func testDatedHistorySavedRatiosOverrideFallback() {
        var s = source()
        s.apply([
            event("profit_distribution", "a", ["id": .number(11), "date": .string("2026-11-01"),
                "partner_id": .number(1), "partner_name": .string("甲"), "ratio": .number(0.5), "allocated_profit": .number(30)]),
            event("profit_distribution", "b", ["id": .number(12), "date": .string("2026-11-01"),
                "partner_id": .number(2), "partner_name": .string("乙"), "ratio": .number(0.5), "allocated_profit": .number(30)])
        ])
        let r = TXFundDataAdapter.evaluate(s, until: "2026-11-01", datedSchedule: dated([("2026-11-01","70","30","1")]))
        XCTAssertNil(r.blocker)
        XCTAssertEqual(r.rows.first(where: { $0.id == "b" })?.balance, -70)
    }

    func testDatedZeroCarryBoundaryEvenWithoutBusinessAndRejectOpenBalance() {
        var s = source()
        let schedule = dated([("2026-11-01","50","50","1"), ("2026-11-03","60","40","2")])
        XCTAssertNotNil(TXFundDataAdapter.evaluate(s, until: "2026-11-03", datedSchedule: schedule).blocker)
        s.apply([
            event("daily_cash_settlement", "d", ["id": .number(10), "date": .string("2026-11-01"), "status": .number(1)]),
            event("settlement_partner", "da", ["settlement_id": .number(10), "date": .string("2026-11-01"),
                "partner_id": .number(1), "partner_name": .string("甲"), "balance": .number(70)]),
            event("settlement_partner", "db", ["settlement_id": .number(10), "date": .string("2026-11-01"),
                "partner_id": .number(2), "partner_name": .string("乙"), "balance": .number(-70)])
        ])
        let prior = TXFundDataAdapter.evaluate(s, until: "2026-11-02", datedSchedule: schedule)
        let after = TXFundDataAdapter.evaluate(s, until: "2026-11-03", datedSchedule: schedule)
        XCTAssertNil(prior.blocker); XCTAssertNil(after.blocker)
        XCTAssertEqual(prior.rows.first(where: { $0.isCenter })?.id, "a")
        XCTAssertEqual(after.rows.first(where: { $0.isCenter })?.id, "b")
        XCTAssertTrue(after.rows.allSatisfy { $0.balance == 0 })
        s.apply([event("settlement_transfer", "loose", ["date": .string("2026-11-03"), "settlement_id": .number(0),
            "settlement_kind": .string("CUTOFF_CENTER"), "amount": .number(10), "settled_amount": .number(0)])])
        XCTAssertNotNil(TXFundDataAdapter.evaluate(s, until: "2026-11-03", datedSchedule: schedule).blocker)
    }

    func testMissingPurchaseIdentityBlocksRatherThanGuesses() {
        var s = source()
        s.apply([event("purchase_order", "bad", ["date": .string("2026-11-02"),
            "buyer_name": .string("甲"), "total_cost": .number(10)])])
        XCTAssertNotNil(TXFundDataAdapter.evaluate(s, until: "2026-11-25").blocker)
    }
}
