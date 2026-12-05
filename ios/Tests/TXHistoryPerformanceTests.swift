import XCTest
@testable import TianXianFruit

final class TXHistoryPerformanceTests: XCTestCase {
    func testLastBookSelectionIsAccountScopedAndCannotRestoreUnavailableBook() throws {
        let name = "history-book-tests-" + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let first = CloudBook(id: "a", name: "A", role: "OWNER", deleted: false, purged: false)
        let second = CloudBook(id: "b", name: "B", role: "OWNER", deleted: false, purged: false)
        TXLastBookPreference.save("b", account: "owner-a", defaults: defaults)
        XCTAssertEqual(TXLastBookPreference.load(account: "owner-a", defaults: defaults), "b")
        XCTAssertNil(TXLastBookPreference.load(account: "owner-b", defaults: defaults))
        XCTAssertEqual(TXLastBookPreference.choose(books: [first, second], preferred: "b"), "b")
        XCTAssertEqual(TXLastBookPreference.choose(books: [first], preferred: "b"), "a")
        XCTAssertNil(TXLastBookPreference.choose(books: [], preferred: "b"))
        let deleted = CloudBook(id: "b", name: "B", role: "OWNER", deleted: true, purged: false)
        XCTAssertEqual(TXLastBookPreference.choose(books: [first, deleted], preferred: "b"), "a")
    }

    func testActivityIndexNeverGuessesAnAmbiguousOrder() {
        func activity(_ id: String, _ order: String, _ kind: String) -> SyncEvent {
            SyncEvent(tableName: "purchase_activity", syncId: id, rowVersion: 1,
                operation: "UPSERT", payload: ["order_sync_id": .string(order), "purchase_type": .string(kind)])
        }
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([activity("activity-a", "a", "TEMPORARY"),
                        activity("activity-b", "b", "PLANNED"),
                        activity("activity-c", "c", "TEMPORARY"),
                        activity("activity-d", "c", "PLANNED"),
                        activity("activity-e", "d", "")])
        let index = CloudPurchaseDetail.Index(snapshot: snapshot)
        XCTAssertEqual(TXDirectPurchaseRoute.classify(index.purchaseActivityTypes(orderID: "a")), .temporary)
        XCTAssertEqual(TXDirectPurchaseRoute.classify(index.purchaseActivityTypes(orderID: "b")), .planned)
        for id in ["c", "d", "missing"] {
            XCTAssertNil(TXDirectPurchaseRoute.classify(index.purchaseActivityTypes(orderID: id)))
        }
    }

    func testSharedPurchaseIndexPreservesIdentityAndAmountChecks() throws {
        let order = SyncEvent(tableName: "purchase_order", syncId: "order-a", rowVersion: 1,
            operation: "UPSERT", payload: ["id": .exactInteger(17), "date": .string("2026-12-03"),
                "buyer_name": .string("A"), "total_cost": .number(80)])
        let item = SyncEvent(tableName: "purchase_item", syncId: "item-a", rowVersion: 1,
            operation: "UPSERT", payload: ["order_id": .exactInteger(17), "fruit_name": .string("红提"),
                "quantity": .number(2), "unit": .string("箱"), "unit_price": .number(40), "total_cost": .number(80)])
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([order, item])
        let row = try XCTUnwrap(PurchaseOrderRow(order))
        let detail = CloudPurchaseDetail(order: row, snapshot: snapshot, index: .init(snapshot: snapshot))
        XCTAssertEqual(detail.status, .matched)
        XCTAssertEqual(detail.items.map(\.id), ["item-a"])
        XCTAssertEqual(detail.itemTotal, 80)
        let duplicate = SyncEvent(tableName: "purchase_order", syncId: "order-b", rowVersion: 1,
            operation: "UPSERT", payload: order.payload)
        snapshot.apply([duplicate])
        let ambiguous = CloudPurchaseDetail(order: row, snapshot: snapshot, index: .init(snapshot: snapshot))
        XCTAssertEqual(ambiguous.status, .ambiguous)
        XCTAssertTrue(ambiguous.items.isEmpty)
    }
}
