import XCTest
@testable import TianXianFruit

final class TXPurchaseFinanceV64Tests: XCTestCase {
    let date = "2026-12-02"
    private var proof: TXPurchaseFinanceV64Proof {
        .init(versions: [
            .init(table_name: "profit_distribution", sync_id: "dist", row_version: 3, deleted: false),
            .init(table_name: "settlement_transfer", sync_id: "old", row_version: 4, deleted: true)
        ])
    }
    private func event(_ table: String, _ id: String, _ version: Int64, _ operation: String = "UPSERT") -> SyncEvent {
        .init(tableName: table, syncId: id, rowVersion: version, operation: operation, payload: ["date": .string(date)])
    }

    func testProofRequiresExactVersionsAndNoExtraLiveFinance() {
        var snapshot = ReadOnlySnapshot()
        snapshot.apply([event("profit_distribution","dist",3), event("settlement_transfer","old",4,"DELETE")])
        XCTAssertTrue(proof.matches(snapshot, date: date))
        XCTAssertTrue(proof.readback(snapshot, invalidate: false))
        snapshot.apply([event("profit_distribution","extra",1)])
        XCTAssertFalse(proof.matches(snapshot, date: date))
        snapshot.apply([event("profit_distribution","dist",4,"DELETE")])
        XCTAssertTrue(proof.readback(snapshot, invalidate: true))
        XCTAssertFalse(proof.readback(snapshot, invalidate: false))
    }

    func testReceiptCannotOmitUnexpectedlyDeleteOrReplaceFinance() {
        let deleted = TXLedgerV33Receipt.Change(table_name: "profit_distribution", sync_id: "dist", row_version: 4, operation: "DELETE")
        XCTAssertTrue(proof.receiptMatches([deleted], invalidate: true))
        XCTAssertFalse(proof.receiptMatches([], invalidate: true))
        XCTAssertFalse(proof.receiptMatches([deleted], invalidate: false))
        XCTAssertFalse(proof.receiptMatches([deleted, deleted], invalidate: true))
        XCTAssertFalse(proof.receiptMatches([.init(table_name:"profit_distribution",sync_id:"dist",row_version:4,operation:"UPSERT")],invalidate:true))
        XCTAssertFalse(proof.receiptMatches([.init(table_name:"profit_distribution",sync_id:"dist",row_version:5,operation:"DELETE")],invalidate:true))
    }

    func testImmutableProposalAndReceiptMarker() throws {
        var body = TXLedgerV33Body(protocol_version: 1, book_id: UUID().uuidString.lowercased(),
            account: "owner", operation_id: UUID().uuidString.lowercased(), device_id: "test",
            date: date, expected_cursor: 10, lines: nil, allocations: nil)
        body.purchase_history = .init(order_sync_id: "order", expected_row_version: 3,
            activity_sync_id: "activity", activity_row_version: 3, action: "edit", buyer_sync_id: "buyer",
            remark: "", lines: [.init(sync_id: "item", expected_row_version: 3, quantity: "20",
                unit_price: "14", unit_weight_jin: "1", unit: "件")])
        body.finance_proof = proof
        let p = TXLedgerV33Proposal(feature: "purchase_history", body: body, stockDrafts: [], priceDrafts: [], financeInvalidates: true)
        XCTAssertTrue(p.matchesFeature)
        let encoded = try JSONEncoder().encode(p)
        let restored = try JSONDecoder().decode(TXLedgerV33Proposal.self, from: encoded)
        XCTAssertTrue(restored.matchesFeature)
        XCTAssertEqual(restored.body.finance_proof, proof)
        XCTAssertEqual(restored.financeInvalidates, true)
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(body)) as? [String: Any])
        XCTAssertNil(json["financeInvalidates"])
        var receipt = TXLedgerV33Receipt(status: "committed", feature: "purchase_history",
            book_id: body.book_id, operation_id: body.operation_id, date: date, sync_cursor: 15,
            changes: [
                .init(table_name:"purchase_order",sync_id:"order",row_version:4,operation:"UPSERT"),
                .init(table_name:"purchase_item",sync_id:"item",row_version:4,operation:"UPSERT"),
                .init(table_name:"profit_distribution",sync_id:"dist",row_version:4,operation:"DELETE")
            ], request_hash: String(repeating:"a",count:64))
        XCTAssertFalse(receipt.matches(p))
        receipt.purchase_finance_v64 = true
        XCTAssertTrue(receipt.matches(p))
        XCTAssertFalse(receipt.matches(.init(feature:"purchase_history",body:body,stockDrafts:[],priceDrafts:[],financeInvalidates:false)))
        var legacy = body
        legacy.finance_proof = nil
        XCTAssertFalse(receipt.matches(.init(feature:"purchase_history",body:legacy,stockDrafts:[],priceDrafts:[])))
    }
}
