import Foundation
import SQLite3

@main
struct PurchaseSQLiteStoreTests {
    enum TestFailure: Error { case assertion(String) }
    static func check(_ value: @autoclosure () throws -> Bool, _ name: String) throws {
        if try !value() { throw TestFailure.assertion(name) }
    }
    static func rejects(_ name: String, _ block: () throws -> Void) throws {
        do { try block() } catch { return }
        throw TestFailure.assertion(name)
    }
    static func main() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let url = root.appendingPathComponent("purchase-lab.sqlite")
        typealias Store = PurchaseSQLiteStore
        let a = Store.Scope(account: "a", book: "book")
        let b = Store.Scope(account: "a", book: "other")
        let c = Store.Scope(account: "other", book: "book")
        let request = Data([0, 255, 1, 2])
        let receipt = Data([3, 0, 4])
        func create(_ scope: Store.Scope, _ operation: String, _ order: String, _ body: String) -> Store.Intent {
            Store.Intent(scope: scope, operation: operation, order: order, action: .create,
                         expectedVersion: nil, previousBody: nil, nextBody: body)
        }
        do {
            let store = try Store(url: url)
            try store.stage(create(a, "op", "order", "first"))
            try store.stage(create(a, "op2", "order2", "second"))
            try store.stage(create(b, "op", "order", "other book"))
            try store.stage(create(c, "op", "order", "other account"))
            try check(try store.pending(a).map(\.order) == ["order", "order2"], "local order list")
            try check(try store.pending(b).count == 1 && store.pending(c).count == 1, "scope isolation")
            try check(try store.authoritative(a, order: "order") == nil, "pending excluded from confirmed")
            try rejects("duplicate operation must rollback") { try store.stage(create(a, "op", "third", "third")) }
            try check(try store.pending(a).count == 2, "no partial write")
            try rejects("same order locked") { try store.stage(create(a, "new-op", "order", "changed")) }
            try check(try store.reserve(a, operation: "op", request: request), "first reserve")
            let secondConnection = try Store(url: url)
            try check(try !secondConnection.reserve(a, operation: "op", request: Data([9])), "second worker refused")
            try check(try !store.cancelUnsent(a, operation: "op"), "reserved cancellation refused")
        }
        do {
            let store = try Store(url: url)
            let p = try store.pending(a)
            try check(p.first?.state == .reserved && p.first?.request == request, "restart restores exact request")
            try check(try store.markUnknown(a, operation: "op"), "transport uncertain")
            try check(try !store.reserve(a, operation: "op", request: Data([8])), "unknown cannot reserve")
            try check(try store.acceptVerified(a, operation: "op", receipt: receipt), "receipt accepted")
            try rejects("wrong readback must not confirm") {
                try store.confirmReadback(a, operation: "op", base: .init(version: 1, body: "wrong"))
            }
            try check(try store.authoritative(a, order: "order") == nil, "failed readback preserved base")
            try store.confirmReadback(a, operation: "op", base: .init(version: 1, body: "first"))
            try check(try store.authoritative(a, order: "order") == .init(version: 1, body: "first"), "confirmed base")
            try check(try store.pending(a).map(\.order) == ["order2"], "confirmed removed from queue")
            let edit = Store.Intent(scope: a, operation: "edit", order: "order", action: .edit,
                                    expectedVersion: 1, previousBody: "first", nextBody: "edited")
            try store.stage(edit)
            try check(try store.authoritative(a, order: "order")?.body == "first", "edit not authoritative")
            try rejects("cannot import over pending") {
                try store.importVerifiedBase(a, order: "order", base: .init(version: 2, body: "cloud"))
            }
            try check(try store.cancelUnsent(a, operation: "edit"), "cancel only unsent")
            try check(try store.authoritative(a, order: "order")?.body == "first", "cancel restores base")
            let delete = Store.Intent(scope: a, operation: "delete", order: "order", action: .delete,
                                      expectedVersion: 1, previousBody: "first", nextBody: nil)
            try store.stage(delete)
            try check(try store.reserve(a, operation: "delete", request: request), "reserve delete")
            try check(try store.acceptVerified(a, operation: "delete", receipt: receipt), "accept delete")
            try rejects("stale tombstone") { try store.confirmReadback(a, operation: "delete", base: .init(version: 1, body: nil)) }
            try store.confirmReadback(a, operation: "delete", base: .init(version: 2, body: nil))
            try check(try store.authoritative(a, order: "order") == .init(version: 2, body: nil), "tombstone version")
            try rejects("deleted identity not reused") { try store.stage(create(a, "recreate", "order", "new")) }
            try check(try store.reserve(a, operation: "op2", request: request), "reserve independent second")
            try check(try store.rejectVerified(a, operation: "op2"), "definitive rejection")
            try check(try store.pending(a).first?.nextBody == "second", "rejected input retained")
            try rejects("rejected order cannot replace") { try store.stage(create(a, "replacement", "order2", "new")) }
        }
        let foreign = root.appendingPathComponent("foreign.sqlite")
        var db: OpaquePointer?
        guard sqlite3_open(foreign.path, &db) == SQLITE_OK else { throw TestFailure.assertion("foreign open") }
        guard sqlite3_exec(db, "CREATE TABLE original_data(value TEXT); INSERT INTO original_data VALUES('untouched')", nil, nil, nil) == SQLITE_OK else {
            sqlite3_close(db); throw TestFailure.assertion("foreign schema")
        }
        sqlite3_close(db)
        try rejects("refuse unrelated database") { _ = try Store(url: foreign) }
        print("PASS Swift SQLite purchase adapter: durable local overlay, scope, restart, stale readback, cancellation, tombstone, rejection, foreign DB protection")
    }
}
