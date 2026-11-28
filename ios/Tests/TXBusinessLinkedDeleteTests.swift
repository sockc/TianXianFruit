import XCTest
@testable import TianXianFruit

final class TXBusinessLinkedDeleteTests: XCTestCase {
    func testClearedNaturalAndMorningReadback() {
        let person = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", store = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
        let day = "2026-11-25", next = "2026-11-26"
        let source = TXBusinessLinkedDeleteTarget.Source(partner_sync_id: person, natural_revision: 3, previous_revision: 0, following_revision: 2)
        let t = TXBusinessLinkedDeleteTarget(record_sync_id: "sale", expected_row_version: 5,
            store_sync_id: store, expected_customer_cursor: 9, sources: [source])
        XCTAssertTrue(t.valid)
        var snapshot = CustomerReadSnapshot()
        var payload: [String: JSONValue] = ["date": .string(day), "partner_sync_id": .string(person), "store_sync_id": .string(store)]
        for channel in ["wechat","alipay","cash"] {
            payload[channel] = .number(0); payload["deduct_" + channel] = .bool(true); payload["saved_" + channel] = .null
        }
        snapshot.apply([.init(kind: "NATURAL", key: day + "|" + person, revision: 4, payload: payload),
                        .init(kind: "OVERNIGHT", key: next + "|" + person, revision: 2,
                              payload: ["date": .string(next), "partner_sync_id": .string(person)])])
        XCTAssertTrue(t.sourceMatches(snapshot, date: day, cleared: true))
        payload["saved_cash"] = .number(0)
        snapshot.apply([.init(kind: "NATURAL", key: day + "|" + person, revision: 4, payload: payload)])
        XCTAssertFalse(t.sourceMatches(snapshot, date: day, cleared: true))
    }
}
