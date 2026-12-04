import XCTest
@testable import TianXianFruit

final class PurchaseCloudDetailTests: XCTestCase {
    private func event(_ table: String, _ id: String,
                       _ payload: [String: JSONValue]) -> SyncEvent {
        SyncEvent(tableName: table, syncId: id, rowVersion: 1,
                  operation: "UPSERT", payload: payload)
    }
    private func makeSnapshot(_ children: [SyncEvent],
                              otherOrders: [SyncEvent] = []) -> (PurchaseOrderRow, ReadOnlySnapshot) {
        let order = event("purchase_order", "order-A", [
            "id": .number(800), "date": .string("2026-11-20"),
            "buyer_name": .string("测试采购人"), "total_cost": .number(240)
        ])
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([order] + otherOrders + children)
        return (PurchaseOrderRow(order)!, snapshot)
    }
    func testThreeItemsFromAndroidReconcileByServerParentID() {
        let children = [
            event("purchase_item", "line-1", [
                "order_id": .number(800), "fruit_name": .string("红提"),
                "quantity": .number(20), "unit": .string("斤"),
                "unit_price": .number(3.5), "total_cost": .number(70)
            ]),
            event("purchase_item", "line-2", [
                "order_id": .number(800), "fruit_name": .string("苹果"),
                "quantity": .number(30), "unit": .string("斤"),
                "unit_price": .number(4), "total_cost": .number(120)
            ]),
            event("purchase_item", "line-3", [
                "order_id": .number(800), "fruit_name": .string("香蕉"),
                "quantity": .number(25), "unit": .string("斤"),
                "unit_price": .number(2), "total_cost": .number(50)
            ])
        ]
        let (order, snapshot) = makeSnapshot(children)
        let result = CloudPurchaseDetail(order: order, snapshot: snapshot)
        XCTAssertEqual(result.status, .matched)
        XCTAssertEqual(result.items.count, 3)
        XCTAssertEqual(result.itemTotal, 240)
        XCTAssertEqual(result.difference, 0)
    }
    func testPartialChildSyncCannotClaimSuccess() {
        let child = event("purchase_item", "line-1", [
            "order_id": .number(800), "total_cost": .number(70)
        ])
        let (order, snapshot) = makeSnapshot([child])
        let result = CloudPurchaseDetail(order: order, snapshot: snapshot)
        XCTAssertEqual(result.status, .amountDiffers)
        XCTAssertEqual(result.difference, 170)
    }
    func testWrongParentDoesNotAttachItem() {
        let child = event("purchase_item", "foreign", [
            "order_id": .number(801), "total_cost": .number(240)
        ])
        let (order, snapshot) = makeSnapshot([child])
        XCTAssertEqual(CloudPurchaseDetail(order: order, snapshot: snapshot).status, .incomplete)
    }
    func testMissingPriceOrTombstoneStaysIncomplete() {
        let child = event("purchase_item", "line-1", [
            "order_id": .number(800), "fruit_name": .string("红提")
        ])
        let (order, original) = makeSnapshot([child])
        XCTAssertEqual(CloudPurchaseDetail(order: order, snapshot: original).status, .incomplete)
        var snapshot = original
        snapshot.apply([SyncEvent(tableName: "purchase_item",
            syncId: "line-1", rowVersion: 2, operation: "DELETE", payload: [:])])
        XCTAssertEqual(CloudPurchaseDetail(order: order, snapshot: snapshot).status, .incomplete)
    }
    func testDuplicateParentIDMustNotAttributeItems() {
        let duplicate = event("purchase_order", "order-B", [
            "id": .number(800), "date": .string("2026-11-20"),
            "buyer_name": .string("其他采购人"), "total_cost": .number(240)
        ])
        let child = event("purchase_item", "line-1", [
            "order_id": .number(800), "total_cost": .number(240)
        ])
        let (order, snapshot) = makeSnapshot([child], otherOrders: [duplicate])
        let result = CloudPurchaseDetail(order: order, snapshot: snapshot)
        XCTAssertEqual(result.status, .ambiguous)
        XCTAssertTrue(result.items.isEmpty)
    }
    func testCollaborativePairWithoutNumericParentID() throws {
        let parent = event("purchase_order", "collab-order-plan", [
            "date": .string("2026-11-20"), "total_cost": .number(240)
        ])
        let child = event("purchase_item", "collab-item-plan", [
            "order_id": .number(800), "total_cost": .number(240)
        ])
        let (ordinary, snapshot) = makeSnapshot([child], otherOrders: [parent])
        let detail = CloudPurchaseDetail(order: try XCTUnwrap(PurchaseOrderRow(parent)), snapshot: snapshot)
        XCTAssertEqual(detail.status, .matched)
        XCTAssertEqual(detail.items.map(\.id), ["collab-item-plan"])
        XCTAssertEqual(CloudPurchaseDetail(order: ordinary, snapshot: snapshot).status, .incomplete)
    }

    func testCollaborativeOrphanDoesNotAttachToOrdinaryOrder() {
        let child = event("purchase_item", "collab-item-missing", [
            "order_id": .number(800), "total_cost": .number(240)
        ])
        let (order, snapshot) = makeSnapshot([child])
        let detail = CloudPurchaseDetail(order: order, snapshot: snapshot)
        XCTAssertEqual(detail.status, .incomplete)
        XCTAssertTrue(detail.items.isEmpty)
    }

    func testExactLargeStringParentID() throws {
        let parent = event("purchase_order", "large", [
            "id": .string("9007199254740993"), "date": .string("2026-11-20"),
            "total_cost": .number(240)
        ])
        let child = event("purchase_item", "large-line", [
            "order_id": .exactInteger(9007199254740993), "total_cost": .number(240)
        ])
        let (_, snapshot) = makeSnapshot([child], otherOrders: [parent])
        let result = CloudPurchaseDetail(order: try XCTUnwrap(PurchaseOrderRow(parent)), snapshot: snapshot)
        XCTAssertEqual(result.status, .matched)
        XCTAssertEqual(result.items.map(\.id), ["large-line"])
    }
    func testLegacyZeroFractionStringUsesExactInt64Identity() throws {
        let parent = event("purchase_order", "legacy", [
            "id": .string("9007199254740993.0"), "date": .string("2026-11-20"),
            "total_cost": .number(240)
        ])
        let child = event("purchase_item", "legacy-line", [
            "order_id": .string("9007199254740993.00"), "total_cost": .number(240)
        ])
        let (_, snapshot) = makeSnapshot([child], otherOrders: [parent])
        let result = CloudPurchaseDetail(order: try XCTUnwrap(PurchaseOrderRow(parent)), snapshot: snapshot)
        XCTAssertEqual(result.status, .matched)
        XCTAssertEqual(result.items.map(\.id), ["legacy-line"])
    }

    func testLegacyIdentityNeverRoundsOrAcceptsMalformedValues() {
        XCTAssertEqual(AndroidNumericIdentity.exact(.string("9223372036854775807.0")), Int64.max)
        for text in ["0.0", "1.01", "1.", ".0", "1.0.0", "1e2", "+1", " 1", "9223372036854775808.0"] {
            XCTAssertNil(AndroidNumericIdentity.exact(.string(text)), text)
        }
        XCTAssertNil(AndroidNumericIdentity.exact(.number(9007199254740992)))
    }
}
