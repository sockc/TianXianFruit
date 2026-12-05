import Foundation
import CryptoKit

// Read-only evidence. Never pass this cache to the V69 write transport.
// The source endpoint does not bind its response to a ledger cursor; the
// cursor below is the local snapshot observed during retrieval, not proof
// of an atomic server snapshot.
enum TXV69ReadRules {
    struct Entry: Codable, Equatable {
        let scope: TXDatedRulesV69.Scope
        let source: TXDatedRulesV69.Source
        let fetchedAt: Date
        let observedCursor: Int64
        func valid(scope expected: TXDatedRulesV69.Scope) -> Bool {
            scope == expected && observedCursor >= 0 &&
                fetchedAt.timeIntervalSince1970.isFinite &&
                source.valid(book: scope.book_id)
        }
        func canReplace(_ old: Entry) -> Bool {
            guard valid(scope: old.scope), old.valid(scope: scope),
                  fetchedAt >= old.fetchedAt else { return false }
            guard let prior = old.source.schedule else { return true }
            guard let next = source.schedule, let previousDigest = old.source.digest,
                  let digest = source.digest, next.book_id == prior.book_id,
                  next.people == prior.people, next.baseline == prior.baseline,
                  next.protected_through == prior.protected_through,
                  next.versions.count >= prior.versions.count,
                  Array(next.versions.prefix(prior.versions.count)) == prior.versions else { return false }
            return next.versions.count == prior.versions.count ? digest == previousDigest : digest != previousDigest
        }
    }

    static func matchesPeople(_ people: [TXDatedRulesV69.Person], snapshot: ReadOnlySnapshot) -> Bool {
        guard TXDatedRulesV69.validPeople(people) else { return false }
        let rows = snapshot.records.values.filter { $0.tableName == "partner" }
        guard rows.count == people.count else { return false }
        var actual: [String: TXDatedRulesV69.Person] = [:]
        for row in rows {
            guard let id = AndroidNumericIdentity.exact(row.payload["id"]), id > 0,
                  let enabled = TXFundDataAdapter.number(row.payload["enabled"]),
                  enabled == 0 || enabled == 1, !(row.payload["name"]?.text ?? "").isEmpty,
                  actual[String(id)] == nil else { return false }
            actual[String(id)] = .init(partner_id: String(id), sync_id: row.syncId, enabled: enabled == 1)
        }
        return people.allSatisfy { actual[$0.partner_id] == $0 }
    }
    static func center(_ schedule: TXDatedRulesV69.Schedule, on date: String) -> Int64? {
        schedule.group(on: date).flatMap { TXDatedRulesV69.id($0.center_partner_id) }
    }
    static func hasCenterChange(_ schedule: TXDatedRulesV69.Schedule) -> Bool {
        schedule.versions.contains { $0.center_partner_id != schedule.baseline.center_partner_id }
    }
    static func boundaries(_ schedule: TXDatedRulesV69.Schedule, until: String) -> [(String, Int64)] {
        var old = schedule.baseline.center_partner_id
        var result: [(String, Int64)] = []
        for g in schedule.versions {
            guard let d = g.effective_from, d <= until else { break }
            if g.center_partner_id != old, let id = TXDatedRulesV69.id(g.center_partner_id) {
                result.append((d, id)); old = g.center_partner_id
            }
        }
        return result
    }

    struct Store {
        let root: URL
        static func live() throws -> Self {
            let folder = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                                     appropriateFor: nil, create: true)
            return .init(root: folder.appendingPathComponent("V69RuleReadCache", isDirectory: true))
        }
        private func hash(_ value: String) -> String {
            SHA256.hash(data: Data(value.utf8)).map { String(format: "%02x", $0) }.joined()
        }
        private func accountFolder(_ account: String) -> URL {
            root.appendingPathComponent(hash(account.lowercased()), isDirectory: true)
        }
        private func url(_ scope: TXDatedRulesV69.Scope) -> URL {
            accountFolder(scope.account).appendingPathComponent(hash(scope.book_id.lowercased()) + ".json")
        }
        func load(_ scope: TXDatedRulesV69.Scope) throws -> Entry? {
            do {
                let entry = try JSONDecoder().decode(Entry.self, from: Data(contentsOf: url(scope)))
                guard entry.valid(scope: scope) else { throw TXDatedRulesError.invalid }
                return entry
            } catch let e as CocoaError where e.code == .fileReadNoSuchFile { return nil }
        }
        func save(_ entry: Entry) throws {
            guard entry.valid(scope: entry.scope) else { throw TXDatedRulesError.invalid }
            if let old = try load(entry.scope), !entry.canReplace(old) { throw TXDatedRulesError.invalid }
            var directory = accountFolder(entry.scope.account)
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try directory.setResourceValues(values)
            try JSONEncoder().encode(entry).write(to: url(entry.scope), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            guard try load(entry.scope) == entry else { throw TXDatedRulesError.invalid }
        }
        func erase(account: String) throws {
            let directory = accountFolder(account)
            if FileManager.default.fileExists(atPath: directory.path) { try FileManager.default.removeItem(at: directory) }
        }
    }
}
