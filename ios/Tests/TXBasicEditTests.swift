import XCTest
@testable import TianXianFruit

final class TXBasicEditTests: XCTestCase {
    func testOnlyLifecycleOrIdentityChangesRequireExtraConfirmation() {
        let row = SyncEvent(tableName: "fruit", syncId: "a", rowVersion: 2,
            operation: "UPSERT", payload: ["name": .string("红提"), "enabled": .number(1)])
        let regular = TXBasicEdit(table: "fruit", sync_id: "a", expected_row_version: 2,
            name: "青提", default_unit: "件", enabled: 1)
        XCTAssertFalse(regular.requiresExplicitConfirmation(original: row))
        var disabled = regular; disabled.enabled = 0
        XCTAssertTrue(disabled.requiresExplicitConfirmation(original: row))
        let person = TXBasicEdit(table: "partner", sync_id: "p", expected_row_version: 1, name: "新姓名")
        XCTAssertTrue(person.requiresExplicitConfirmation(original: row))
        var store = TXBasicEdit(table: "store", sync_id: "s", expected_row_version: 1, name: "位置")
        XCTAssertFalse(store.requiresExplicitConfirmation(original: row))
        store.enabled = 0
        XCTAssertTrue(store.requiresExplicitConfirmation(original: row))
    }

    func testProductEditAndReadback() {
        let p = TXBasicEdit(table: "fruit", sync_id: "a", expected_row_version: 2, name: "红提", default_unit: "件", enabled: 0)
        XCTAssertTrue(p.valid)
        XCTAssertTrue(p.matches(SyncEvent(tableName: "fruit", syncId: "a", rowVersion: 3, operation: "UPSERT", payload: ["name": .string("红提"), "default_unit": .string("件"), "enabled": .number(0)])))
        XCTAssertFalse(TXBasicEdit(table: "fruit", sync_id: "a", expected_row_version: 2, name: "总价", default_unit: "件", enabled: 0).valid)
    }
    func testStoreStatusIsExplicitAndReadbackChecked() {
        let edit = TXBasicEdit(table: "store", sync_id: "s", expected_row_version: 2, name: "南村", enabled: 0, address: "", latitude: "", longitude: "", default_start_time: "16:00", default_end_time: "24:00")
        XCTAssertTrue(edit.valid)
        var payload: [String: JSONValue] = ["name": .string("南村"), "enabled": .number(0), "address": .string(""), "latitude": .null, "longitude": .null, "default_start_time": .string("16:00"), "default_end_time": .string("24:00")]
        XCTAssertTrue(edit.matches(SyncEvent(tableName: "store", syncId: "s", rowVersion: 3, operation: "UPSERT", payload: payload)))
        payload["enabled"] = .number(1)
        XCTAssertFalse(edit.matches(SyncEvent(tableName: "store", syncId: "s", rowVersion: 3, operation: "UPSERT", payload: payload)))
        var invalid = edit; invalid.enabled = 2; XCTAssertFalse(invalid.valid)
    }
    func testStoreCoordinatesAndTime() {
        var p = TXBasicEdit(table: "store", sync_id: "s", expected_row_version: 2, name: "南村", address: "", latitude: "23.1", longitude: "113.2", default_start_time: "16:00", default_end_time: "24:00")
        XCTAssertTrue(p.valid)
        p.default_end_time = "02:00"; XCTAssertFalse(p.valid)
        p.default_end_time = "24:00"; p.latitude = ""; XCTAssertFalse(p.valid)
        p.longitude = ""; XCTAssertTrue(p.valid)
    }
}
