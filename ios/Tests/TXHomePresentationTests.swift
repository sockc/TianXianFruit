import XCTest
@testable import TianXianFruit

final class TXHomePresentationTests: XCTestCase {
    func testPreferencesPersistByAccountAndBookAndLimitShortcuts() throws {
        let suite = "tx-home-tests-" + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let key = TXHomePreferences.key(account: "owner", book: "a")
        var prefs = TXHomePreferences()
        prefs.title = "水果经营"
        prefs.shortcuts = [.customers, .customers, .history] + TXHomeShortcut.allCases
        prefs.save(key: key, defaults: defaults)
        let loaded = TXHomePreferences.load(key: key, defaults: defaults)
        XCTAssertEqual(loaded.title, "水果经营")
        XCTAssertEqual(loaded.shortcuts.count, 8)
        XCTAssertEqual(Set(loaded.shortcuts).count, 8)
        XCTAssertEqual(Array(loaded.shortcuts.prefix(2)), [.customers, .history])
        XCTAssertEqual(TXHomePreferences.load(key: TXHomePreferences.key(account: "owner", book: "b"), defaults: defaults), TXHomePreferences())
        XCTAssertEqual(TXHomePreferences.load(key: TXHomePreferences.key(account: "other", book: "a"), defaults: defaults), TXHomePreferences())
        prefs.shortcuts = []
        prefs.save(key: key, defaults: defaults)
        XCTAssertTrue(TXHomePreferences.load(key: key, defaults: defaults).shortcuts.isEmpty)
    }

    private func sale(_ id: String, date: String, store: String, identity: String,
                      amount: Double, new: Int64?, old: Int64?) -> SyncEvent {
        var payload: [String: JSONValue] = ["date": .string(date), "store_name": .string(store),
            "store_sync_id": .string(identity), "revenue": .number(amount), "profit": .number(0)]
        if let new { payload["new_customer"] = .exactInteger(new) }
        if let old { payload["old_customer"] = .exactInteger(old) }
        return SyncEvent(tableName: "store_daily_record", syncId: id, rowVersion: 1, operation: "UPSERT", payload: payload)
    }

    func testHomeCountsTrendAndRankingRemainReadOnlyAndRespectMissingValues() throws {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([
            sale("a", date: "2026-12-03", store: "龙归", identity: "one", amount: 100, new: 5, old: 0),
            sale("b", date: "2026-12-03", store: "夏茅", identity: "two", amount: 200, new: 7, old: nil),
            sale("c", date: "2026-12-01", store: "龙归", identity: "one", amount: 350, new: 2, old: 3),
            sale("d", date: "2026-11-30", store: "潭村", identity: "three", amount: 999, new: 0, old: 0)
        ])
        let report = TXHomeReadout(snapshot: snapshot, date: try XCTUnwrap(BusinessDates.parse("2026-12-03")))
        XCTAssertEqual(report.daily.count, 2)
        XCTAssertEqual(report.newCustomers, 12)
        XCTAssertNil(report.oldCustomers)
        XCTAssertEqual(report.days.count, 7)
        XCTAssertEqual(report.trend.last!, 300)
        XCTAssertNil(report.trend[5])
        XCTAssertEqual(report.rankings.map(\.amount), [450, 200])
        XCTAssertEqual(report.rankings.map(\.name), ["龙归", "夏茅"])
        XCTAssertEqual(snapshot.records.count, 4)
    }
}
