import XCTest
@testable import TianXianFruit

final class TXDatedRulesV69Tests: XCTestCase {
    let book = "11111111-2222-3333-4444-555555555555"
    let one = "43866149000000001", two = "43866149000000002"
    func group(_ date: String?, _ a: String = "60", _ b: String = "40", _ center: String? = nil) -> TXDatedRulesV69.Group {
        .init(effective_from: date, ratios: [.init(partner_id: one, percent: a), .init(partner_id: two, percent: b)], center_partner_id: center ?? one)
    }
    var people: [TXDatedRulesV69.Person] {
        [.init(partner_id: one, sync_id: "a", enabled: true), .init(partner_id: two, sync_id: "b", enabled: true)]
    }
    var scope: TXDatedRulesV69.Scope { .init(book_id: book, account: "test", device_id: "test-device-001") }
    func source(active: Bool = false) -> TXDatedRulesV69.Source {
        .init(status: active ? "ACTIVE_TEST" : "NO_ACTIVE_RULES", book_id: book, server_day: "2026-12-05", write_enabled: true,
            people: people, source_hash: String(repeating: "a", count: 64), protected_through: active ? nil : "2026-12-05",
            append_protected_through: active ? "2026-12-06" : nil, baseline: active ? nil : group(nil),
            schedule: active ? .init(book_id: book, protected_through: "2026-12-05", people: people, baseline: group(nil), versions: [group("2026-12-06")]) : nil,
            digest: active ? String(repeating: "b", count: 64) : nil)
    }
    func testExactIdentityAndDates() {
        XCTAssertNotEqual(TXDatedRulesV69.id(one), TXDatedRulesV69.id(two))
        XCTAssertNil(TXDatedRulesV69.id("0"+one))
        XCTAssertNil(TXDatedRulesV69.id("9223372036854775808"))
        XCTAssertFalse(TXDatedRulesV69.day("2026-02-29"))
        XCTAssertTrue(TXDatedRulesV69.day("2028-02-29"))
        XCTAssertEqual(TXDatedRulesV69.next("2026-12-31"), "2027-01-01")
    }
    func testScheduleSelectionAndScope() {
        let s = TXDatedRulesV69.Schedule(book_id: book, protected_through: "2026-12-05", people: people,
            baseline: group(nil), versions: [group("2026-12-06","70","30"),group("2026-12-10","50","50",two)])
        XCTAssertTrue(s.valid(book: book))
        XCTAssertFalse(s.valid(book: UUID().uuidString))
        XCTAssertEqual(s.group(on: "2026-12-05")?.amounts?[one], 60)
        XCTAssertEqual(s.group(on: "2026-12-09")?.amounts?[one], 70)
        XCTAssertEqual(s.group(on: "2026-12-10")?.center_partner_id, two)
    }
    func testInvalidGroupAndFirstCenterRejected() {
        XCTAssertNil(group(nil,"60","30").amounts)
        XCTAssertThrowsError(try TXDatedRulesV69.Pending.make(source: source(), scope: scope, date: "2026-12-06", percentages: [one:"70",two:"30"], center: two))
        XCTAssertThrowsError(try TXDatedRulesV69.Pending.make(source: source(), scope: scope, date: "2026-12-05", percentages: [one:"70",two:"30"], center: one))
        XCTAssertThrowsError(try TXDatedRulesV69.Pending.make(source: source(), scope: scope, date: "2026-12-06", percentages: [one:"70.0001",two:"29.9999"], center: one))
    }
    func testReadCacheRoundTripAndScopeIsolation() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let store = TXV69ReadRules.Store(root: folder)
        let e = TXV69ReadRules.Entry(scope: scope, source: source(active: true),
            fetchedAt: Date(timeIntervalSince1970: 100), observedCursor: 20)
        XCTAssertNil(try store.load(scope))
        try store.save(e)
        XCTAssertEqual(try store.load(scope), e)
        let other = TXDatedRulesV69.Scope(book_id: book, account: "other", device_id: scope.device_id)
        XCTAssertNil(try store.load(other))
        let rollback = TXV69ReadRules.Entry(scope: scope, source: source(),
            fetchedAt: Date(timeIntervalSince1970: 101), observedCursor: 20)
        XCTAssertFalse(rollback.canReplace(e))
        XCTAssertThrowsError(try store.save(rollback))
        XCTAssertEqual(try store.load(scope), e)
        try store.erase(account: scope.account)
        XCTAssertNil(try store.load(scope))
    }

    func testReadCacheAcceptsOnlyImmutableSchedulePrefix() {
        let oldSource = source(active: true)
        let prior = oldSource.schedule!
        let old = TXV69ReadRules.Entry(scope: scope, source: oldSource, fetchedAt: Date(timeIntervalSince1970: 100), observedCursor: 20)
        func replacement(_ versions: [TXDatedRulesV69.Group], digest: String) -> TXV69ReadRules.Entry {
            let schedule = TXDatedRulesV69.Schedule(book_id: book, protected_through: prior.protected_through,
                people: prior.people, baseline: prior.baseline, versions: versions)
            let s = TXDatedRulesV69.Source(status: "ACTIVE_TEST", book_id: book, server_day: "2026-12-05", write_enabled: false,
                people: prior.people, source_hash: oldSource.source_hash, protected_through: nil,
                append_protected_through: "2026-12-10", baseline: nil, schedule: schedule, digest: digest)
            return .init(scope: scope, source: s, fetchedAt: Date(timeIntervalSince1970: 101), observedCursor: 20)
        }
        let newDigest = String(repeating: "d", count: 64)
        XCTAssertTrue(replacement(prior.versions + [group("2026-12-10","70","30",two)], digest: newDigest).canReplace(old))
        XCTAssertFalse(replacement([group("2026-12-06","30","70")], digest: newDigest).canReplace(old))
        XCTAssertFalse(replacement(prior.versions, digest: newDigest).canReplace(old))
    }

    func testRequestOmissionAndReceiptPrefix() throws {
        let first = try TXDatedRulesV69.Pending.make(source: source(), scope: scope, date: "2026-12-06", percentages: [one:"70",two:"30"], center: one)
        let raw = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(first.request)) as? [String: Any])
        XCTAssertNil(raw["expected_schedule_digest"])
        let p = try TXDatedRulesV69.Pending.make(source: source(active: true), scope: scope, date: "2026-12-07", percentages: [one:"70",two:"30"], center: two)
        let s = TXDatedRulesV69.Schedule(book_id: book, protected_through: "2026-12-05", people: people, baseline: group(nil),
            versions: [group("2026-12-06"),group("2026-12-07","70","30",two)])
        let r = TXDatedRulesV69.Receipt(status: "already_committed", operation_id: p.request.operation_id, schedule: s, digest: String(repeating:"c",count:64))
        XCTAssertTrue(r.matches(p))
        let wrong = TXDatedRulesV69.Receipt(status: "already_committed", operation_id: UUID().uuidString, schedule: s, digest: r.digest)
        XCTAssertFalse(wrong.matches(p))
        let changed = TXDatedRulesV69.Schedule(book_id: book, protected_through: s.protected_through, people: people,
            baseline: group(nil), versions: [group("2026-12-06","50","50"),s.versions[1]])
        XCTAssertFalse(TXDatedRulesV69.Receipt(status:r.status,operation_id:r.operation_id,schedule:changed,digest:r.digest).matches(p))
    }
}
