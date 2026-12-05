import Foundation
import CryptoKit

// One immutable wire proof per original operation. Existing business outboxes
// still own the user drafts/readback. This is not a second dispatcher.
enum TXV69WorkflowKind: String, Codable, CaseIterable {
    case purchase, pending, business, daily, transfer
    var prefix: String { "/api/v1/profit-rules-v69/test/" + rawValue }
    var commitPath: String { prefix + "/commit" }
    var lookupPath: String { prefix + "/operations/lookup" }
    var ledgerFeature: String? {
        switch self {
        case .pending: return "pending_v69"
        case .daily: return "daily_v69"
        default: return nil
        }
    }
}

struct TXV69DailyPreview: Codable {
    let book_id: String
    let date: String
    let schedule_digest: String
    let source_hash: String
    let expected_cursor: Int64
    let allocations: [TXLedgerV33Allocation]
    let center_partner_id: String
    let first_generation_only: Bool
    let test_only: Bool
    // Older rule-only fixtures can still decode. The RC10 online amount
    // preview route requires this field and validates it before presentation.
    var amounts: TXV69DailyAmounts? = nil
    func sameConfirmation(_ other: Self) -> Bool {
        guard first_generation_only, test_only, other.first_generation_only, other.test_only,
              book_id.lowercased() == other.book_id.lowercased(), date == other.date,
              schedule_digest == other.schedule_digest, source_hash == other.source_hash,
              expected_cursor == other.expected_cursor, center_partner_id == other.center_partner_id,
              allocations.count == other.allocations.count, amounts == other.amounts else { return false }
        let lhs = allocations.map { $0.partner_sync_id + "|" + $0.percent }.sorted()
        let rhs = other.allocations.map { $0.partner_sync_id + "|" + $0.percent }.sorted()
        return lhs == rhs
    }
    func matches(_ p: TXLedgerV33Proposal, source: TXDatedRulesV69.Source) -> Bool {
        guard first_generation_only, test_only, p.feature == "daily", p.matchesFeature,
              book_id.lowercased() == p.body.book_id.lowercased(), date == p.body.date,
              expected_cursor == p.body.expected_cursor, expected_cursor >= 0,
              schedule_digest == source.digest, TXDatedRulesV69.hash(source_hash),
              let group = source.schedule?.group(on: date), group.center_partner_id == center_partner_id,
              let expected = group.amounts, let shown = p.body.allocations, !shown.isEmpty else { return false }
        let people = source.people.filter(\.enabled)
        var wanted: [String: Decimal] = [:]
        for person in people {
            if let amount = expected[person.partner_id] { wanted[person.sync_id] = amount }
        }
        func map(_ rows: [TXLedgerV33Allocation]) -> [String: Decimal]? {
            var out: [String: Decimal] = [:]
            for row in rows {
                guard out[row.partner_sync_id] == nil,
                      let amount = TXDatedRulesV69.percent(row.percent) else { return nil }
                out[row.partner_sync_id] = amount
            }
            return out
        }
        return !wanted.isEmpty && wanted.count == expected.count &&
            map(allocations) == wanted && map(shown) == wanted
    }
}

struct TXV69WorkflowContext {
    let scope: TXDatedRulesV69.Scope
    // nil only for query of an already persisted request.
    let source: TXDatedRulesV69.Source?
    var dailyPreview: TXV69DailyPreview? = nil
}

struct TXV69WorkflowProof: Codable, Equatable {
    struct Identity: Decodable {
        let book_id: String
        let account: String
        let device_id: String
        let date: String
        let operation_id: String?
        let draft_id: String?
    }
    struct DailyWire: Codable {
        let protocol_version: Int
        let book_id: String
        let account: String
        let operation_id: String
        let device_id: String
        let date: String
        let expected_cursor: Int64
        let expected_schedule_digest: String
        let expected_source_hash: String
    }
    struct Envelope: Decodable {
        let expected_schedule_digest: String
        let request: Identity
    }
    struct ReceiptHeader: Decodable {
        let status: String
        let operation_id: String
        let book_id: String
        let date: String?
        let feature: String?
    }
    let kind: TXV69WorkflowKind
    let scope: TXDatedRulesV69.Scope
    let operationID: String
    let original: Data
    let wire: Data
    let originalHash: String
    let wireHash: String

    static func sha(_ bytes: Data) -> String {
        SHA256.hash(data: bytes).map { String(format: "%02x", $0) }.joined()
    }
    static func encode<T: Encodable>(_ value: T) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(value)
    }
    static func identity(_ original: Data, kind: TXV69WorkflowKind,
                         scope: TXDatedRulesV69.Scope) throws -> (Identity, String) {
        let i = try JSONDecoder().decode(Identity.self, from: original)
        guard UUID(uuidString: scope.book_id) != nil, i.book_id.lowercased() == scope.book_id.lowercased(),
              i.account == scope.account, i.device_id == scope.device_id,
              TXDatedRulesV69.day(i.date), !scope.account.isEmpty, (8...64).contains(scope.device_id.count),
              let id = (kind == .purchase ? i.draft_id : i.operation_id),
              let uuid = UUID(uuidString: id),
              (kind == .purchase ? i.operation_id == nil : i.draft_id == nil) else {
            throw TXDatedRulesError.scope
        }
        return (i, uuid.uuidString.lowercased())
    }
    static func make(kind: TXV69WorkflowKind, original: Data, context: TXV69WorkflowContext,
                     daily: TXLedgerV33Proposal? = nil) throws -> Self {
        let (i, id) = try identity(original, kind: kind, scope: context.scope)
        guard let source = context.source, source.valid(book: context.scope.book_id),
              source.status == "ACTIVE_TEST", source.write_enabled, let digest = source.digest,
              let schedule = source.schedule, let first = schedule.versions.first?.effective_from,
              i.date > schedule.protected_through, i.date >= first, i.date <= source.server_day else {
            throw TXDatedRulesError.invalid
        }
        let wire: Data
        if kind == .daily {
            guard let p = daily, let preview = context.dailyPreview,
                  preview.matches(p, source: source),
                  try encode(p.body) == original else { throw TXDatedRulesError.invalid }
            let b = p.body
            wire = try encode(DailyWire(protocol_version: b.protocol_version, book_id: b.book_id,
                account: b.account, operation_id: b.operation_id, device_id: b.device_id,
                date: b.date, expected_cursor: b.expected_cursor, expected_schedule_digest: digest,
                expected_source_hash: preview.source_hash))
        } else {
            // Do not decode/re-encode the nested payload through Double/Any.
            // This preserves the exact Int64 Android IDs and original bytes.
            var wrapped = Data(("{\"expected_schedule_digest\":\"" + digest + "\",\"request\":").utf8)
            wrapped.append(original)
            wrapped.append(Data("}".utf8))
            wire = wrapped
        }
        let value = Self(kind: kind, scope: context.scope, operationID: id, original: original,
                         wire: wire, originalHash: sha(original), wireHash: sha(wire))
        guard value.valid() else { throw TXDatedRulesError.invalid }
        return value
    }
    func valid() -> Bool {
        guard let (i, id) = try? Self.identity(original, kind: kind, scope: scope),
              id == operationID, Self.sha(original) == originalHash,
              Self.sha(wire) == wireHash else { return false }
        if kind == .daily {
            guard let d = try? JSONDecoder().decode(DailyWire.self, from: wire),
                  d.protocol_version == 1, d.book_id == i.book_id, d.account == i.account,
                  d.operation_id == i.operation_id, d.device_id == i.device_id, d.date == i.date,
                  TXDatedRulesV69.hash(d.expected_schedule_digest), TXDatedRulesV69.hash(d.expected_source_hash),
                  let originalBody = try? JSONDecoder().decode(TXLedgerV33Body.self, from: original),
                  d.expected_cursor == originalBody.expected_cursor else { return false }
            return true
        }
        guard let decoded = try? JSONDecoder().decode(Envelope.self, from: wire),
              TXDatedRulesV69.hash(decoded.expected_schedule_digest) else { return false }
        var expected = Data(("{\"expected_schedule_digest\":\"" + decoded.expected_schedule_digest + "\",\"request\":").utf8)
        expected.append(original); expected.append(Data("}".utf8))
        return expected == wire
    }
    func accepts(_ response: Data, lookup: Bool) -> Bool {
        guard valid(), let r = try? JSONDecoder().decode(ReceiptHeader.self, from: response),
              (lookup ? r.status == "already_committed" : ["committed", "already_committed"].contains(r.status)),
              r.operation_id.lowercased() == operationID,
              r.book_id.lowercased() == scope.book_id.lowercased(),
              r.feature == kind.ledgerFeature else { return false }
        if let date = r.date {
            return (try? Self.identity(original, kind: kind, scope: scope).0.date) == date
        }
        return kind != .daily && kind != .pending
    }
}

@MainActor struct TXV69WorkflowJournal {
    let directory: URL
    static func live() throws -> Self {
        let root = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                              appropriateFor: nil, create: true)
        return .init(directory: root.appendingPathComponent("V69WorkflowProofs", isDirectory: true))
    }
    private func path(kind: TXV69WorkflowKind, scope: TXDatedRulesV69.Scope, id: String) throws -> URL {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let key = TXV69WorkflowProof.sha(Data((scope.account.lowercased() + "|" + scope.book_id.lowercased() + "|" + kind.rawValue + "|" + id).utf8))
        return directory.appendingPathComponent(key + ".json")
    }
    func load(kind: TXV69WorkflowKind, original: Data, scope: TXDatedRulesV69.Scope) throws -> TXV69WorkflowProof? {
        let (_, id) = try TXV69WorkflowProof.identity(original, kind: kind, scope: scope)
        let url = try path(kind: kind, scope: scope, id: id)
        do {
            let p = try JSONDecoder().decode(TXV69WorkflowProof.self, from: Data(contentsOf: url))
            guard p.valid(), p.scope == scope, p.kind == kind, p.operationID == id, p.original == original else {
                throw TXDatedRulesError.invalid
            }
            return p
        } catch let e as CocoaError where e.code == .fileReadNoSuchFile { return nil }
    }
    func reserve(_ p: TXV69WorkflowProof) throws {
        guard p.valid(), try load(kind: p.kind, original: p.original, scope: p.scope) == nil else {
            throw TXDatedRulesError.pending
        }
        let url = try path(kind: p.kind, scope: p.scope, id: p.operationID)
        try TXV69WorkflowProof.encode(p).write(to: url, options: .atomic)
        guard try load(kind: p.kind, original: p.original, scope: p.scope) == p else {
            throw TXDatedRulesError.invalid
        }
    }
    // Keep proof even after readback. A later retry can never silently bind
    // the same operation ID to a new schedule. No credentials in this file.
}
