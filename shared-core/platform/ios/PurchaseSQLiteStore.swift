import Foundation
import SQLite3

/// Isolated purchase journal adapter. No networking, no official ledger access.
/// A journal row is both the durable local overlay and its sync task.
final class PurchaseSQLiteStore {
    struct Scope: Equatable {
        let account: String
        let book: String
    }
    enum Action: String { case create = "CREATE", edit = "EDIT", delete = "DELETE" }
    enum State: String {
        case queued = "QUEUED", reserved = "RESERVED", unknown = "UNKNOWN"
        case accepted = "ACCEPTED", confirmed = "CONFIRMED", rejected = "REJECTED", cancelled = "CANCELLED"
    }
    struct Intent {
        let scope: Scope
        let operation: String
        let order: String
        let action: Action
        let expectedVersion: Int64?
        let previousBody: String?
        let nextBody: String?
    }
    struct Pending {
        let operation: String
        let order: String
        let action: Action
        let state: State
        let expectedVersion: Int64?
        let previousBody: String?
        let nextBody: String?
        let request: Data?
        let receipt: Data?
    }
    struct Base: Equatable {
        let version: Int64
        let body: String?
    }
    enum Failure: Error { case sql(String), invalid, stale, locked, foreignDatabase, corrupt }
    private enum Arg {
        case text(String), number(Int64), null
    }
    private var db: OpaquePointer?
    private let lock = NSLock()
    private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
    private static let applicationID: Int64 = 1415073844

    init(url: URL) throws {
        guard url.isFileURL else { throw Failure.invalid }
        let result = sqlite3_open_v2(url.path, &db, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil)
        guard result == SQLITE_OK else {
            if db != nil { sqlite3_close(db) }
            db = nil
            throw Failure.sql("open failed")
        }
        do {
            sqlite3_busy_timeout(db, 5000)
            try exec("PRAGMA foreign_keys=ON; PRAGMA synchronous=FULL")
            try transaction {
                let app = try scalar("PRAGMA application_id")
                let version = try scalar("PRAGMA user_version")
                if app == 0 && version == 0 {
                    guard try scalar("SELECT COUNT(*) FROM sqlite_master WHERE name NOT LIKE 'sqlite_%'") == 0
                    else { throw Failure.foreignDatabase }
                    try exec(Self.schema)
                    try exec("PRAGMA application_id=1415073844; PRAGMA user_version=1")
                } else {
                    guard app == Self.applicationID && version == 1 else { throw Failure.foreignDatabase }
                }
            }
        } catch {
            sqlite3_close(db)
            db = nil
            throw error
        }
    }
    deinit { if db != nil { sqlite3_close(db) } }

    private static let schema = """
    CREATE TABLE purchase_base (
      account TEXT NOT NULL, book TEXT NOT NULL, order_id TEXT NOT NULL,
      version INTEGER NOT NULL CHECK(version>0), body TEXT,
      PRIMARY KEY(account,book,order_id)
    );
    CREATE TABLE purchase_intent (
      account TEXT NOT NULL, book TEXT NOT NULL, operation TEXT NOT NULL, order_id TEXT NOT NULL,
      action TEXT NOT NULL CHECK(action IN ('CREATE','EDIT','DELETE')),
      expected_version INTEGER, previous_body TEXT, next_body TEXT,
      state TEXT NOT NULL CHECK(state IN ('QUEUED','RESERVED','UNKNOWN','ACCEPTED','CONFIRMED','REJECTED','CANCELLED')),
      request TEXT, receipt TEXT,
      PRIMARY KEY(account,book,operation),
      CHECK((action='CREATE' AND expected_version IS NULL AND previous_body IS NULL AND next_body IS NOT NULL)
         OR (action='EDIT' AND expected_version IS NOT NULL AND expected_version>0 AND previous_body IS NOT NULL AND next_body IS NOT NULL)
         OR (action='DELETE' AND expected_version IS NOT NULL AND expected_version>0 AND previous_body IS NOT NULL AND next_body IS NULL)),
      CHECK(state IN ('QUEUED','CANCELLED') OR request IS NOT NULL),
      CHECK(state NOT IN ('ACCEPTED','CONFIRMED') OR receipt IS NOT NULL)
    );
    CREATE UNIQUE INDEX purchase_unresolved ON purchase_intent(account,book,order_id)
      WHERE state NOT IN ('CONFIRMED','CANCELLED');
    CREATE TRIGGER protect_intent BEFORE UPDATE ON purchase_intent
    WHEN NEW.account IS NOT OLD.account OR NEW.book IS NOT OLD.book
      OR NEW.operation IS NOT OLD.operation OR NEW.order_id IS NOT OLD.order_id
      OR NEW.action IS NOT OLD.action OR NEW.expected_version IS NOT OLD.expected_version
      OR NEW.previous_body IS NOT OLD.previous_body OR NEW.next_body IS NOT OLD.next_body
      OR (OLD.request IS NOT NULL AND NEW.request IS NOT OLD.request)
      OR (OLD.receipt IS NOT NULL AND NEW.receipt IS NOT OLD.receipt)
    BEGIN SELECT RAISE(ABORT,'immutable intent'); END;
    CREATE TRIGGER protect_state BEFORE UPDATE OF state ON purchase_intent
    WHEN NEW.state<>OLD.state AND NOT (
      (OLD.state='QUEUED' AND NEW.state IN ('RESERVED','CANCELLED')) OR
      (OLD.state='RESERVED' AND NEW.state IN ('UNKNOWN','ACCEPTED','REJECTED')) OR
      (OLD.state='UNKNOWN' AND NEW.state IN ('ACCEPTED','REJECTED')) OR
      (OLD.state='ACCEPTED' AND NEW.state='CONFIRMED'))
    BEGIN SELECT RAISE(ABORT,'invalid state transition'); END;
    """

    private func error() -> Failure { .sql(db.map { String(cString: sqlite3_errmsg($0)) } ?? "closed") }
    private func exec(_ sql: String) throws {
        guard sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK else { throw error() }
    }
    private func transaction<T>(_ block: () throws -> T) throws -> T {
        try exec("BEGIN IMMEDIATE")
        do {
            let result = try block()
            try exec("COMMIT")
            return result
        } catch {
            try? exec("ROLLBACK")
            throw error
        }
    }
    private func locked<T>(_ block: () throws -> T) rethrows -> T {
        lock.lock(); defer { lock.unlock() }
        return try block()
    }
    private func statement<T>(_ sql: String, _ args: [Arg], _ block: (OpaquePointer) throws -> T) throws -> T {
        var raw: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &raw, nil) == SQLITE_OK, let stmt = raw else { throw error() }
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_bind_parameter_count(stmt) == Int32(args.count) else { throw Failure.invalid }
        for (i, arg) in args.enumerated() {
            let index = Int32(i + 1)
            let code: Int32
            switch arg {
            case .text(let value):
                guard !value.utf8.contains(0) else { throw Failure.invalid }
                code = sqlite3_bind_text(stmt, index, value, -1, transient)
            case .number(let value): code = sqlite3_bind_int64(stmt, index, value)
            case .null: code = sqlite3_bind_null(stmt, index)
            }
            guard code == SQLITE_OK else { throw error() }
        }
        return try block(stmt)
    }
    private func write(_ sql: String, _ args: [Arg]) throws -> Int {
        try statement(sql, args) { stmt in
            guard sqlite3_step(stmt) == SQLITE_DONE else { throw error() }
            return Int(sqlite3_changes(db))
        }
    }
    private func rows<T>(_ sql: String, _ args: [Arg], _ read: (OpaquePointer) throws -> T) throws -> [T] {
        try statement(sql, args) { stmt in
            var result: [T] = []
            while true {
                switch sqlite3_step(stmt) {
                case SQLITE_ROW: result.append(try read(stmt))
                case SQLITE_DONE: return result
                default: throw error()
                }
            }
        }
    }
    private func scalar(_ sql: String) throws -> Int64 {
        guard let value = try rows(sql, [], { sqlite3_column_int64($0, 0) }).first else { throw Failure.corrupt }
        return value
    }
    private func text(_ stmt: OpaquePointer, _ col: Int32) -> String? {
        guard let p = sqlite3_column_text(stmt, col) else { return nil }
        return String(cString: p)
    }
    private func number(_ stmt: OpaquePointer, _ col: Int32) -> Int64? {
        sqlite3_column_type(stmt, col) == SQLITE_NULL ? nil : sqlite3_column_int64(stmt, col)
    }
    private func args(_ scope: Scope) throws -> [Arg] {
        guard !scope.account.isEmpty, !scope.book.isEmpty else { throw Failure.invalid }
        return [.text(scope.account), .text(scope.book)]
    }
    private func optional(_ value: String?) -> Arg { value.map(Arg.text) ?? .null }
    private func optional(_ value: Int64?) -> Arg { value.map(Arg.number) ?? .null }
    private func baseUnlocked(_ scope: Scope, _ order: String) throws -> Base? {
        try rows("SELECT version,body FROM purchase_base WHERE account=? AND book=? AND order_id=?",
                 args(scope) + [.text(order)]) { Base(version: sqlite3_column_int64($0, 0), body: text($0, 1)) }.first
    }
    private func activeUnlocked(_ scope: Scope, _ order: String) throws -> Bool {
        !(try rows("SELECT 1 FROM purchase_intent WHERE account=? AND book=? AND order_id=? AND state NOT IN ('CONFIRMED','CANCELLED')",
                   args(scope) + [.text(order)]) { _ in true }).isEmpty
    }
    private func decode(_ stmt: OpaquePointer) throws -> Pending {
        guard let op = text(stmt, 0), let order = text(stmt, 1),
              let a = text(stmt, 2).flatMap(Action.init(rawValue:)),
              let state = text(stmt, 3).flatMap(State.init(rawValue:)) else { throw Failure.corrupt }
        func bytes(_ col: Int32) throws -> Data? {
            guard let value = text(stmt, col) else { return nil }
            guard let data = Data(base64Encoded: value), !data.isEmpty else { throw Failure.corrupt }
            return data
        }
        return Pending(operation: op, order: order, action: a, state: state, expectedVersion: number(stmt, 4),
                       previousBody: text(stmt, 5), nextBody: text(stmt, 6), request: try bytes(7), receipt: try bytes(8))
    }
    private static let fields = "operation,order_id,action,state,expected_version,previous_body,next_body,request,receipt"
    private func pendingUnlocked(_ scope: Scope, _ operation: String) throws -> Pending? {
        try rows("SELECT " + Self.fields + " FROM purchase_intent WHERE account=? AND book=? AND operation=?",
                 args(scope) + [.text(operation)], decode).first
    }
    func pending(_ scope: Scope) throws -> [Pending] {
        try locked {
            try rows("SELECT " + Self.fields + " FROM purchase_intent WHERE account=? AND book=? AND state NOT IN ('CONFIRMED','CANCELLED') ORDER BY rowid",
                     args(scope), decode)
        }
    }
    func authoritative(_ scope: Scope, order: String) throws -> Base? {
        try locked { try baseUnlocked(scope, order) }
    }
    private func setBase(_ scope: Scope, order: String, base: Base) throws {
        _ = try write("INSERT INTO purchase_base VALUES(?,?,?,?,?) ON CONFLICT(account,book,order_id) DO UPDATE SET version=excluded.version,body=excluded.body",
                      args(scope) + [.text(order), .number(base.version), optional(base.body)])
    }
    /// Only for an already verified, normalized cloud snapshot. Never seed over pending input.
    func importVerifiedBase(_ scope: Scope, order: String, base: Base) throws {
        try locked { try transaction {
            guard !order.isEmpty, base.version > 0, base.body != "" else { throw Failure.invalid }
            guard try !activeUnlocked(scope, order) else { throw Failure.locked }
            if let old = try baseUnlocked(scope, order) {
                guard base.version >= old.version else { throw Failure.stale }
                if old.version == base.version {
                    guard old == base else { throw Failure.stale }
                    return
                }
            }
            try setBase(scope, order: order, base: base)
        } }
    }
    /// Caller must have passed shared PurchaseIntentPolicy against trusted evidence.
    /// This adapter independently enforces shape and exact base; no network or gate bypass.
    func stage(_ intent: Intent) throws {
        try locked { try transaction {
            guard !intent.operation.isEmpty, !intent.order.isEmpty else { throw Failure.invalid }
            guard try !activeUnlocked(intent.scope, intent.order) else { throw Failure.locked }
            let base = try baseUnlocked(intent.scope, intent.order)
            switch intent.action {
            case .create:
                guard base == nil, intent.expectedVersion == nil, intent.previousBody == nil,
                      let next = intent.nextBody, !next.isEmpty else { throw Failure.stale }
            case .edit, .delete:
                guard let base, let old = base.body, base.version == intent.expectedVersion,
                      old == intent.previousBody else { throw Failure.stale }
                if intent.action == .edit {
                    guard let next = intent.nextBody, !next.isEmpty else { throw Failure.invalid }
                } else { guard intent.nextBody == nil else { throw Failure.invalid } }
            }
            _ = try write("INSERT INTO purchase_intent(account,book,operation,order_id,action,expected_version,previous_body,next_body,state) VALUES(?,?,?,?,?,?,?,?,'QUEUED')",
                          args(intent.scope) + [.text(intent.operation), .text(intent.order), .text(intent.action.rawValue),
                                               optional(intent.expectedVersion), optional(intent.previousBody), optional(intent.nextBody)])
        } }
    }
    /// Returns true only to the worker that durably acquired the first reservation.
    /// After restart use pending.request for original lookup, never send a new POST.
    func reserve(_ scope: Scope, operation: String, request: Data) throws -> Bool {
        guard !request.isEmpty else { throw Failure.invalid }
        return try locked { try transaction {
            try write("UPDATE purchase_intent SET state='RESERVED',request=? WHERE account=? AND book=? AND operation=? AND state='QUEUED'",
                      [.text(request.base64EncodedString())] + args(scope) + [.text(operation)]) == 1
        } }
    }
    func markUnknown(_ scope: Scope, operation: String) throws -> Bool {
        try locked { try transaction {
            try write("UPDATE purchase_intent SET state='UNKNOWN' WHERE account=? AND book=? AND operation=? AND state='RESERVED'",
                      args(scope) + [.text(operation)]) == 1
        } }
    }
    /// The caller must prove the receipt belongs to the original request and scope.
    func acceptVerified(_ scope: Scope, operation: String, receipt: Data) throws -> Bool {
        guard !receipt.isEmpty else { throw Failure.invalid }
        return try locked { try transaction {
            try write("UPDATE purchase_intent SET state='ACCEPTED',receipt=? WHERE account=? AND book=? AND operation=? AND state IN ('RESERVED','UNKNOWN')",
                      [.text(receipt.base64EncodedString())] + args(scope) + [.text(operation)]) == 1
        } }
    }
    /// Only an authenticated, definitive rejection of the original operation, not arbitrary HTTP 409.
    func rejectVerified(_ scope: Scope, operation: String) throws -> Bool {
        try locked { try transaction {
            try write("UPDATE purchase_intent SET state='REJECTED' WHERE account=? AND book=? AND operation=? AND state IN ('RESERVED','UNKNOWN')",
                      args(scope) + [.text(operation)]) == 1
        } }
    }
    func cancelUnsent(_ scope: Scope, operation: String) throws -> Bool {
        try locked { try transaction {
            try write("UPDATE purchase_intent SET state='CANCELLED' WHERE account=? AND book=? AND operation=? AND state='QUEUED'",
                      args(scope) + [.text(operation)]) == 1
        } }
    }
    /// Exact normalized readback and state transition commit together. Tombstones retain version.
    /// Production normalization/receipt verification is not implemented by this isolated adapter.
    func confirmReadback(_ scope: Scope, operation: String, base: Base) throws {
        try locked { try transaction {
            guard let task = try pendingUnlocked(scope, operation), task.state == .accepted,
                  base.version > (task.expectedVersion ?? 0), base.body == task.nextBody else { throw Failure.stale }
            let old = try baseUnlocked(scope, task.order)
            if task.action == .create {
                guard old == nil else { throw Failure.stale }
            } else {
                guard old?.version == task.expectedVersion, old?.body == task.previousBody else { throw Failure.stale }
            }
            try setBase(scope, order: task.order, base: base)
            guard try write("UPDATE purchase_intent SET state='CONFIRMED' WHERE account=? AND book=? AND operation=? AND state='ACCEPTED'",
                            args(scope) + [.text(operation)]) == 1 else { throw Failure.locked }
        } }
    }
}
