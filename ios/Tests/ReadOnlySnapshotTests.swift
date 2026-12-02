import XCTest
@testable import TianXianFruit

final class ReadOnlySnapshotTests: XCTestCase {
    private func event(_ table: String, _ id: String, _ version: Int64,
                       _ operation: String, _ fields: [String: JSONValue]) -> SyncEvent {
        SyncEvent(tableName: table, syncId: id, rowVersion: version,
                  operation: operation, payload: fields)
    }

    func testSameEventDoesNotDuplicateSales() {
        var snapshot = ReadOnlySnapshot()
        let sale = event("store_daily_record", "sale-1", 1, "UPSERT", [
            "date": .string("2026-11-18"), "store_name": .string("龙归"),
            "revenue": .number(100), "profit": .number(25)
        ])
        snapshot.apply([sale, sale])
        XCTAssertEqual(snapshot.business.count, 1)
        XCTAssertEqual(snapshot.totalRevenue, 100)
        XCTAssertEqual(snapshot.totalProfit, 25)
    }

    func testDeleteTombstonePreventsOldSalesFromReturning() {
        var snapshot = ReadOnlySnapshot()
        let sale = event("store_daily_record", "sale-1", 2, "UPSERT", [
            "date": .string("2026-11-18"), "revenue": .number(120)
        ])
        let removed = event("store_daily_record", "sale-1", 3, "DELETE", [:])
        snapshot.apply([sale, removed, sale])
        XCTAssertTrue(snapshot.business.isEmpty)
        XCTAssertEqual(snapshot.versions["store_daily_record|sale-1"], 3)
    }

    func testStoreDateSameButDistinctStableIDsAreNotMerged() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([
            event("store_daily_record", "a", 1, "UPSERT", [
                "date": .string("2026-11-18"), "store_name": .string("龙归"), "revenue": .number(80)
            ]),
            event("store_daily_record", "b", 1, "UPSERT", [
                "date": .string("2026-11-18"), "store_name": .string("夏茅"), "revenue": .number(90)
            ])
        ])
        XCTAssertEqual(snapshot.business.count, 2)
        XCTAssertEqual(snapshot.totalRevenue, 170)
    }

    func testDeletedNumericFlagIsRespected() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([event("purchase_order", "p1", 1, "UPSERT", [
            "date": .string("2026-11-18"), "total_cost": .number(500),
            "deleted": .number(1)
        ])])
        XCTAssertTrue(snapshot.purchases.isEmpty)
    }

    func testUnknownTablesDoNotInflateBusinessTotals() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([event("cash_settlement", "s1", 1, "UPSERT", [
            "date": .string("2026-11-18"), "revenue": .number(2000)
        ])])
        XCTAssertEqual(snapshot.totalRevenue, 0)
        XCTAssertEqual(snapshot.totalProfit, 0)
    }
    func testCalendarUsesSharedPurchasesAndActualRecordedProfit() throws {
        let key = "2026-11-18"
        let month = try XCTUnwrap(BusinessDates.parse(key))
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([
            SyncEvent(tableName: "store_daily_record", syncId: "a", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(key), "store_name": .string("A"), "revenue": .number(400),
                                "expense": .number(0), "opening_stock_value": .number(0), "stock_left_value": .number(0)]),
            SyncEvent(tableName: "store_daily_record", syncId: "b", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(key), "store_name": .string("B"), "revenue": .number(200),
                                "expense": .number(0), "opening_stock_value": .number(0), "stock_left_value": .number(0)]),
            SyncEvent(tableName: "purchase_order", syncId: "p", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(key), "total_cost": .number(300), "buyer_id": .number(1)])
        ])
        let metrics = Set(TXStatsMetric.allCases)
        let all = TXStatsCalendarPolicy.days(snapshot, month: month, location: "", partnerSyncID: "", metrics: metrics)
        let day = try XCTUnwrap(all.first { $0.date == key })
        XCTAssertEqual(day.amounts[.revenue], 600)
        XCTAssertEqual(day.amounts[.purchase], 300)
        XCTAssertEqual(day.amounts[.profit], 300)
        XCTAssertTrue(all.first { $0.date == "2026-11-17" }?.amounts.isEmpty == true)
        let onlyA = try XCTUnwrap(TXStatsCalendarPolicy.days(snapshot, month: month, location: "A", partnerSyncID: "", metrics: metrics).first { $0.date == key })
        XCTAssertEqual(onlyA.amounts[.revenue], 400)
        XCTAssertEqual(onlyA.amounts[.purchase], 300)
        XCTAssertNil(onlyA.amounts[.profit])
        let unknown = try XCTUnwrap(TXStatsCalendarPolicy.days(snapshot, month: month, location: "", partnerSyncID: "unknown", metrics: metrics).first { $0.date == key })
        XCTAssertTrue(unknown.amounts.isEmpty)
    }

    func testCalendarPartnerUsesVerifiedReceiptIdentityAndSavedProfit() throws {
        let day = "2026-11-18"
        let month = try XCTUnwrap(BusinessDates.parse(day))
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([
            SyncEvent(tableName: "partner", syncId: "person", rowVersion: 1, operation: "UPSERT",
                      payload: ["id": .number(1), "name": .string("A")]),
            SyncEvent(tableName: "store_daily_record", syncId: "sale", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(day), "revenue": .number(400),
                                "wechat_income": .number(200), "alipay_income": .number(200), "cash_income": .number(0),
                                "wechat_collector_id": .number(1), "alipay_collector_id": .number(2)]),
            SyncEvent(tableName: "purchase_order", syncId: "p", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(day), "buyer_id": .number(1), "total_cost": .number(300)]),
            SyncEvent(tableName: "profit_distribution", syncId: "share", rowVersion: 1, operation: "UPSERT",
                      payload: ["date": .string(day), "partner_id": .number(1), "allocated_profit": .number(33)])
        ])
        func result(_ snapshot: ReadOnlySnapshot) -> TXStatsCalendarPolicy.Day? {
            TXStatsCalendarPolicy.days(snapshot, month: month, location: "", partnerSyncID: "person",
                metrics: Set(TXStatsMetric.allCases)).first { $0.date == day }
        }
        let first = try XCTUnwrap(result(snapshot))
        XCTAssertEqual(first.amounts[.revenue], 200)
        XCTAssertEqual(first.amounts[.purchase], 300)
        XCTAssertEqual(first.amounts[.profit], 33)
        snapshot.apply([SyncEvent(tableName: "store_daily_record", syncId: "sale", rowVersion: 2, operation: "UPSERT",
                      payload: ["date": .string(day), "revenue": .number(400), "wechat_income": .number(200)])])
        XCTAssertNil(result(snapshot)?.amounts[.revenue])
        XCTAssertEqual(result(snapshot)?.amounts[.profit], 33)
    }

}
