import Foundation
import CryptoKit

enum TXDatedRulesError: LocalizedError {
    case invalid, pending, missing, scope
    var errorDescription: String? {
        switch self {
        case .invalid: return "规则版本、日期或比例无法精确核对"
        case .pending: return "存在未确认的原规则请求，必须先核对"
        case .missing: return "尚未查到原操作；原请求已保留"
        case .scope: return "仅在线专用 V69 测试账本所有者可操作"
        }
    }
}
enum TXDatedRulesV69 {
    static func id(_ value: String) -> Int64? {
        guard let n = Int64(value), n > 0, String(n) == value else { return nil }
        return n
    }
    static func formatter() -> DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.calendar = Calendar(identifier: .gregorian)
        f.timeZone = TimeZone(secondsFromGMT: 0)
        f.dateFormat = "yyyy-MM-dd"; f.isLenient = false
        return f
    }
    static func day(_ value: String) -> Bool {
        guard value.range(of: #"^[0-9]{4}-[0-9]{2}-[0-9]{2}$"#, options: .regularExpression) != nil else { return false }
        let f = formatter()
        return f.date(from: value).map { f.string(from: $0) == value } ?? false
    }
    static func next(_ value: String) -> String? {
        guard day(value) else { return nil }
        let f = formatter()
        guard let d = f.date(from: value), let tomorrow = f.calendar.date(byAdding: .day, value: 1, to: d) else { return nil }
        let result = f.string(from: tomorrow)
        return day(result) ? result : nil
    }
    static func hash(_ value: String) -> Bool {
        value.range(of: #"^[0-9a-f]{64}$"#, options: .regularExpression) != nil
    }
    static func percent(_ value: String, input: Bool = false) -> Decimal? {
        let pattern = input ? #"^[0-9]{1,3}(\.[0-9]{1,3})?$"# : #"^[0-9]{1,3}(\.[0-9]{1,24})?$"#
        guard value.range(of: pattern, options: .regularExpression) != nil,
              let n = Decimal(string: value, locale: Locale(identifier: "en_US_POSIX")), n >= 0, n <= 100 else { return nil }
        return n
    }
    struct Person: Codable, Equatable, Identifiable {
        let partner_id: String
        let sync_id: String
        let enabled: Bool
        var id: String { partner_id }
    }
    struct Ratio: Codable, Equatable {
        let partner_id: String
        let percent: String
    }
    struct Group: Codable, Equatable {
        let effective_from: String?
        let ratios: [Ratio]
        let center_partner_id: String
        var amounts: [String: Decimal]? {
            var out: [String: Decimal] = [:]
            var prior: Int64 = 0
            for r in ratios {
                guard let n = TXDatedRulesV69.id(r.partner_id), n > prior,
                      let p = TXDatedRulesV69.percent(r.percent), out[r.partner_id] == nil else { return nil }
                prior = n; out[r.partner_id] = p
            }
            guard !out.isEmpty, out[center_partner_id] != nil,
                  out.values.reduce(Decimal.zero,+) == 100 else { return nil }
            return out
        }
        func valid(enabled: Set<String>, baseline: Bool) -> Bool {
            guard let m = amounts, Set(m.keys).isSubset(of: enabled) else { return false }
            if baseline { return effective_from == nil }
            return Set(m.keys) == enabled && effective_from.map(TXDatedRulesV69.day) == true
        }
    }
    struct Schedule: Codable, Equatable {
        let book_id: String
        let protected_through: String
        let people: [Person]
        let baseline: Group
        let versions: [Group]
        func valid(book: String) -> Bool {
            guard book_id.lowercased() == book.lowercased(), UUID(uuidString: book_id) != nil,
                  TXDatedRulesV69.day(protected_through), TXDatedRulesV69.validPeople(people),
                  !versions.isEmpty, versions.count <= 100 else { return false }
            let enabled = Set(people.filter(\.enabled).map(\.partner_id))
            guard baseline.valid(enabled: enabled, baseline: true) else { return false }
            var last = protected_through
            for g in versions {
                guard g.valid(enabled: enabled, baseline: false), let date = g.effective_from, date > last else { return false }
                last = date
            }
            return true
        }
        func group(on value: String) -> Group? {
            guard TXDatedRulesV69.day(value) else { return nil }
            return versions.last(where: { ($0.effective_from ?? "") <= value }) ?? baseline
        }
    }
    static func validPeople(_ people: [Person]) -> Bool {
        !people.isEmpty && people.count <= 200
            && people.allSatisfy({ id($0.partner_id) != nil && !$0.sync_id.isEmpty })
            && Set(people.map(\.partner_id)).count == people.count
            && Set(people.map(\.sync_id)).count == people.count
    }
    struct Scope: Codable, Equatable {
        let book_id: String
        let account: String
        let device_id: String
    }
    struct Source: Codable, Equatable {
        let status: String
        let book_id: String
        let server_day: String
        let write_enabled: Bool
        let people: [Person]
        let source_hash: String
        let protected_through: String?
        let append_protected_through: String?
        let baseline: Group?
        let schedule: Schedule?
        let digest: String?
        var boundary: String? { status == "ACTIVE_TEST" ? append_protected_through : protected_through }
        var latest: Group? { schedule?.versions.last ?? baseline }
        func group(on value: String) -> Group? {
            guard TXDatedRulesV69.day(value) else { return nil }
            return schedule?.group(on: value) ?? baseline
        }
        func valid(book: String) -> Bool {
            guard UUID(uuidString: book_id) != nil, book_id.lowercased() == book.lowercased(),
                  TXDatedRulesV69.day(server_day), TXDatedRulesV69.hash(source_hash), TXDatedRulesV69.validPeople(people),
                  let edge = boundary, TXDatedRulesV69.day(edge), edge >= server_day else { return false }
            let enabled = Set(people.filter(\.enabled).map(\.partner_id))
            if status == "NO_ACTIVE_RULES" {
                return digest == nil && schedule == nil && append_protected_through == nil
                    && baseline?.valid(enabled: enabled, baseline: true) == true
            }
            guard status == "ACTIVE_TEST", baseline == nil, protected_through == nil,
                  let s = schedule, s.valid(book: book), s.people == people,
                  let h = digest, TXDatedRulesV69.hash(h), let last = s.versions.last?.effective_from else { return false }
            return edge >= last && edge >= s.protected_through
        }
    }
    struct Request: Codable, Equatable {
        let book_id: String
        let account: String
        let device_id: String
        let operation_id: String
        let expected_source_hash: String
        let effective_from: String
        let percentages: [String: String]
        let center: String
        let expected_schedule_digest: String?
    }
    struct Pending: Codable, Equatable {
        let source: Source
        let request: Request
        static func make(source: Source, scope: Scope, date: String, percentages: [String: String], center: String) throws -> Self {
            let r = Request(book_id: scope.book_id, account: scope.account, device_id: scope.device_id,
                operation_id: UUID().uuidString.lowercased(), expected_source_hash: source.source_hash,
                effective_from: date, percentages: percentages, center: center,
                expected_schedule_digest: source.digest)
            let p = Self(source: source, request: r)
            guard p.valid(scope: scope) else { throw TXDatedRulesError.invalid }
            return p
        }
        func valid(scope: Scope) -> Bool {
            let r = request
            guard r.book_id.lowercased() == scope.book_id.lowercased(), r.account == scope.account,
                  r.device_id == scope.device_id, UUID(uuidString: r.operation_id) != nil,
                  source.valid(book: scope.book_id), source.write_enabled, source.source_hash == r.expected_source_hash,
                  source.digest == r.expected_schedule_digest, let edge = source.boundary,
                  TXDatedRulesV69.day(r.effective_from), r.effective_from > edge else { return false }
            let enabled = Set(source.people.filter(\.enabled).map(\.partner_id))
            let values = r.percentages.values.compactMap { TXDatedRulesV69.percent($0, input: true) }
            return Set(r.percentages.keys) == enabled && enabled.contains(r.center)
                && values.count == enabled.count && values.reduce(Decimal.zero,+) == 100
                && (source.digest != nil || r.center == source.latest?.center_partner_id)
        }
    }
    struct Receipt: Codable, Equatable {
        let status: String
        let operation_id: String?
        let schedule: Schedule
        let digest: String
        func matches(_ pending: Pending) -> Bool {
            let r = pending.request
            guard status == "already_committed",
                  operation_id?.lowercased() == r.operation_id.lowercased(),
                  TXDatedRulesV69.hash(digest), schedule.valid(book: r.book_id), schedule.people == pending.source.people,
                  let last = schedule.versions.last, last.effective_from == r.effective_from,
                  last.center_partner_id == r.center,
                  let actual = last.amounts, actual.count == r.percentages.count,
                  r.percentages.allSatisfy({ actual[$0.key] == TXDatedRulesV69.percent($0.value, input: true) }) else { return false }
            if let prior = pending.source.schedule {
                return schedule.baseline == prior.baseline && schedule.protected_through == prior.protected_through
                    && Array(schedule.versions.dropLast()) == prior.versions
            }
            return schedule.versions.count == 1 && schedule.baseline == pending.source.baseline
        }
    }
}

// One immutable request per account/book; no credentials stored. Unknown
// requests cannot be replaced. All calls are serialized on MainActor.
@MainActor enum TXDatedRulesV69Store {
    static func url(_ scope: TXDatedRulesV69.Scope) throws -> URL {
        let directory = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                                     appropriateFor: nil, create: true).appendingPathComponent("V69RuleRequests", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let key = SHA256.hash(data: Data((scope.account.lowercased() + "|" + scope.book_id.lowercased()).utf8))
            .map { String(format: "%02x", $0) }.joined()
        return directory.appendingPathComponent(key + ".json")
    }
    static func load(_ scope: TXDatedRulesV69.Scope) throws -> TXDatedRulesV69.Pending? {
        let path = try url(scope)
        do {
            let saved = try JSONDecoder().decode(TXDatedRulesV69.Pending.self, from: Data(contentsOf: path))
            guard saved.valid(scope: scope) else { throw TXDatedRulesError.invalid }
            return saved
        } catch let e as CocoaError where e.code == .fileReadNoSuchFile { return nil }
    }
    static func reserve(_ p: TXDatedRulesV69.Pending, scope: TXDatedRulesV69.Scope) throws {
        guard p.valid(scope: scope), try load(scope) == nil else { throw TXDatedRulesError.pending }
        try JSONEncoder().encode(p).write(to: url(scope), options: .atomic)
        guard try load(scope) == p else { throw TXDatedRulesError.invalid }
    }
    static func complete(_ p: TXDatedRulesV69.Pending, scope: TXDatedRulesV69.Scope, receipt: TXDatedRulesV69.Receipt) throws {
        guard receipt.matches(p), try load(scope) == p else { throw TXDatedRulesError.invalid }
        try FileManager.default.removeItem(at: url(scope))
    }
}
