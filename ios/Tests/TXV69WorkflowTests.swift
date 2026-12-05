import XCTest
@testable import TianXianFruit

final class TXV69WorkflowTests: XCTestCase {
    let book = "11111111-2222-3333-4444-555555555555"
    let operation = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
    var scope: TXDatedRulesV69.Scope { .init(book_id: book, account: "test", device_id: "test-device-001") }
    func source(digest: String = String(repeating: "a", count: 64), enabled: Bool = true) -> TXDatedRulesV69.Source {
        let people: [TXDatedRulesV69.Person] = [.init(partner_id: "43866149000000001", sync_id: "partner", enabled: true)]
        let ratios: [TXDatedRulesV69.Ratio] = [.init(partner_id: people[0].partner_id, percent: "100")]
        let baseline = TXDatedRulesV69.Group(effective_from: nil, ratios: ratios, center_partner_id: people[0].partner_id)
        let epoch = TXDatedRulesV69.Group(effective_from: "2026-12-06", ratios: ratios, center_partner_id: people[0].partner_id)
        return .init(status: "ACTIVE_TEST", book_id: book, server_day: "2026-12-07", write_enabled: enabled,
            people: people, source_hash: String(repeating: "b", count: 64), protected_through: nil,
            append_protected_through: "2026-12-07", baseline: nil,
            schedule: .init(book_id: book, protected_through: "2026-12-05", people: people,
                            baseline: baseline, versions: [epoch]), digest: digest)
    }
    func body(_ kind: TXV69WorkflowKind, day: String = "2026-12-07", account: String = "test", marker: Int64 = 43866149000000001) -> Data {
        let key = kind == .purchase ? "draft_id" : "operation_id"
        return Data(("{\"\(key)\":\"\(operation)\",\"book_id\":\"\(book)\",\"account\":\"\(account)\",\"device_id\":\"test-device-001\",\"date\":\"\(day)\",\"exact\":\(marker)}").utf8)
    }
    func testExactNestedBytesAndIdentity() throws {
        for kind in TXV69WorkflowKind.allCases where kind != .daily {
            let raw = body(kind)
            let proof = try TXV69WorkflowProof.make(kind: kind, original: raw, context: .init(scope: scope, source: source()))
            XCTAssertTrue(proof.valid())
            XCTAssertTrue(String(decoding: proof.wire, as: UTF8.self).contains(String(decoding: raw, as: UTF8.self)))
            XCTAssertTrue(String(decoding: proof.wire, as: UTF8.self).contains("43866149000000001"))
            XCTAssertThrowsError(try TXV69WorkflowProof.make(kind: kind, original: body(kind, account: "other"),
                context: .init(scope: scope, source: source())))
        }
    }
    func testNoFutureProtectedOrClosedWrite() {
        for date in ["2026-12-05", "2026-12-08", "2026-02-29"] {
            XCTAssertThrowsError(try TXV69WorkflowProof.make(kind: .purchase, original: body(.purchase, day: date),
                context: .init(scope: scope, source: source())))
        }
        XCTAssertThrowsError(try TXV69WorkflowProof.make(kind: .purchase, original: body(.purchase),
            context: .init(scope: scope, source: source(enabled: false))))
    }
    @MainActor func testJournalNeverRebindsOriginalDigestOrBytes() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let journal = TXV69WorkflowJournal(directory: folder)
        let raw = body(.purchase)
        let p = try TXV69WorkflowProof.make(kind: .purchase, original: raw, context: .init(scope: scope, source: source()))
        XCTAssertNil(try journal.load(kind: .purchase, original: raw, scope: scope))
        try journal.reserve(p)
        XCTAssertEqual(try TXV69WorkflowJournal(directory: folder).load(kind: .purchase, original: raw, scope: scope), p)
        let next = try TXV69WorkflowProof.make(kind: .purchase, original: raw,
            context: .init(scope: scope, source: source(digest: String(repeating: "c", count: 64))))
        XCTAssertThrowsError(try journal.reserve(next))
        XCTAssertThrowsError(try journal.load(kind: .purchase, original: body(.purchase, marker: 43866149000000002), scope: scope))
        XCTAssertEqual(try journal.load(kind: .purchase, original: raw, scope: scope), p)
    }
    func testReceiptHeaderExactLookupAndFeature() throws {
        let p = try TXV69WorkflowProof.make(kind: .pending, original: body(.pending), context: .init(scope: scope, source: source()))
        func receipt(status: String, feature: String, id: String = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee") -> Data {
            Data(("{\"status\":\"\(status)\",\"feature\":\"\(feature)\",\"operation_id\":\"\(id)\",\"book_id\":\"\(book)\",\"date\":\"2026-12-07\"}").utf8)
        }
        XCTAssertTrue(p.accepts(receipt(status: "already_committed", feature: "pending_v69"), lookup: true))
        XCTAssertFalse(p.accepts(receipt(status: "committed", feature: "pending_v69"), lookup: true))
        XCTAssertFalse(p.accepts(receipt(status: "already_committed", feature: "purchase_pending_v63"), lookup: true))
        XCTAssertFalse(p.accepts(receipt(status: "already_committed", feature: "pending_v69", id: UUID().uuidString), lookup: true))
    }
    func testDailyPreviewMustMatchExactDateAndRatios() throws {
        let b = TXLedgerV33Body(protocol_version: 1, book_id: book, account: scope.account,
            operation_id: operation, device_id: scope.device_id, date: "2026-12-07",
            expected_cursor: 23, lines: nil, allocations: [.init(partner_sync_id: "partner", percent: "100")])
        let proposal = TXLedgerV33Proposal(feature: "daily", body: b, stockDrafts: [], priceDrafts: [])
        let s = source()
        let preview = TXV69DailyPreview(book_id: book, date: b.date, schedule_digest: s.digest!,
            source_hash: s.source_hash, expected_cursor: 23, allocations: b.allocations!,
            center_partner_id: s.people[0].partner_id, first_generation_only: true, test_only: true)
        XCTAssertTrue(preview.matches(proposal, source: s))
        let p = try TXV69WorkflowProof.make(kind: .daily, original: TXV69WorkflowProof.encode(b),
            context: .init(scope: scope, source: s, dailyPreview: preview), daily: proposal)
        XCTAssertTrue(p.valid())
        let wire = try JSONDecoder().decode(TXV69WorkflowProof.DailyWire.self, from: p.wire)
        XCTAssertEqual(wire.expected_cursor, 23)
        XCTAssertFalse(String(decoding: p.wire, as: UTF8.self).contains("allocations"))
        let wrong = TXV69DailyPreview(book_id: book, date: b.date, schedule_digest: s.digest!,
            source_hash: s.source_hash, expected_cursor: 24, allocations: b.allocations!,
            center_partner_id: s.people[0].partner_id, first_generation_only: true, test_only: true)
        XCTAssertFalse(wrong.matches(proposal, source: s))
        XCTAssertTrue(preview.sameConfirmation(preview))
        XCTAssertFalse(preview.sameConfirmation(wrong))
        let changedCenter = TXV69DailyPreview(book_id: book, date: b.date, schedule_digest: s.digest!,
            source_hash: s.source_hash, expected_cursor: 23, allocations: b.allocations!,
            center_partner_id: "43866149000000002", first_generation_only: true, test_only: true)
        XCTAssertFalse(preview.sameConfirmation(changedCenter))
        let changedSource = TXV69DailyPreview(book_id: book, date: b.date, schedule_digest: s.digest!,
            source_hash: String(repeating: "d", count: 64), expected_cursor: 23, allocations: b.allocations!,
            center_partner_id: s.people[0].partner_id, first_generation_only: true, test_only: true)
        XCTAssertFalse(preview.sameConfirmation(changedSource))
    }
}
