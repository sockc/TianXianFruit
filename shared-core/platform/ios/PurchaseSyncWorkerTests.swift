import Foundation

@MainActor
final class MockPurchaseTransport: PurchaseSyncTransport {
    typealias Store = PurchaseSQLiteStore
    enum Fault: Error { case offline, conflict }
    var prepared = 0, sent = 0, lookedUp = 0, read = 0
    var offline = false, timeout = false, missing = false, stale = false, wrongScope = false
    var switchScope: (() -> Void)?
    private var committed: [String: Data] = [:]
    func prepare(scope: Store.Scope, task: Store.Pending) async throws -> Data {
        prepared += 1
        if offline { throw Fault.offline }
        return Data(("original:" + task.operation).utf8)
    }
    func submitOriginal(scope: Store.Scope, task: Store.Pending, request: Data) async throws -> PurchaseSyncReceipt {
        sent += 1
        guard committed[task.operation] == nil else { throw Fault.conflict }
        committed[task.operation] = request
        switchScope?()
        if timeout { throw Fault.offline }
        return result(scope, task, request)
    }
    func lookupOriginal(scope: Store.Scope, task: Store.Pending, request: Data) async throws -> PurchaseSyncReceipt? {
        lookedUp += 1
        guard !missing, committed[task.operation] == request else { return nil }
        return result(scope, task, request)
    }
    private func result(_ scope: Store.Scope, _ task: Store.Pending, _ request: Data) -> PurchaseSyncReceipt {
        PurchaseSyncReceipt(scope: wrongScope ? .init(account: "wrong", book: scope.book) : scope,
                            operation: task.operation, request: request, bytes: Data("receipt".utf8))
    }
    func readVerified(scope: Store.Scope, task: Store.Pending, request: Data, receipt: Data) async throws -> PurchaseSyncReadback? {
        read += 1
        return .init(scope: scope, operation: task.operation, order: task.order, request: request, receipt: receipt,
                     base: .init(version: (task.expectedVersion ?? 0) + 1, body: stale ? "wrong" : task.nextBody))
    }
}

@main
struct PurchaseSyncWorkerTests {
    enum Failure: Error { case assertion(String) }
    static func check(_ value: Bool, _ name: String) throws {
        if !value { throw Failure.assertion(name) }
    }
    @MainActor
    static func main() async throws {
        typealias Store = PurchaseSQLiteStore
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let url = root.appendingPathComponent("sync.sqlite")
        let scope = Store.Scope(account: "a", book: "b")
        var active = true
        let transport = MockPurchaseTransport()
        let store = try Store(url: url)
        func stage(_ op: String) throws {
            try store.stage(.init(scope: scope, operation: op, order: op, action: .create,
                                  expectedVersion: nil, previousBody: nil, nextBody: "body:" + op))
        }
        let worker = PurchaseSyncWorker(store: store, transport: transport, scope: scope, scopeIsCurrent: { active })
        try stage("one")
        transport.offline = true
        var report = try await worker.runOnce()
        try check(report.first?.outcome == .retained && transport.sent == 0, "offline prepare retains")
        try check(try store.pending(scope).first?.state == .queued, "offline still queued")
        transport.offline = false; transport.timeout = true
        report = try await worker.runOnce()
        try check(report.first?.outcome == .waitingForOriginal && transport.sent == 1, "commit then timeout")
        try check(try store.pending(scope).first?.state == .unknown, "unknown persisted")
        let reopened = try Store(url: url)
        let recovered = PurchaseSyncWorker(store: reopened, transport: transport, scope: scope, scopeIsCurrent: { active })
        transport.missing = true
        report = try await recovered.runOnce()
        try check(report.first?.outcome == .waitingForOriginal && transport.sent == 1, "404 never resubmits")
        transport.missing = false; transport.wrongScope = true
        report = try await recovered.runOnce()
        try check(report.first?.outcome == .waitingForOriginal && transport.read == 0, "mismatched receipt")
        transport.wrongScope = false; transport.stale = true
        report = try await recovered.runOnce()
        try check(report.first?.outcome == .waitingForReadback && transport.sent == 1, "wrong readback retained")
        try check(try reopened.pending(scope).first?.state == .accepted, "receipt durable")
        transport.stale = false
        report = try await recovered.runOnce()
        try check(report.first?.outcome == .confirmed && transport.sent == 1, "readback confirms without new post")
        try check(try reopened.authoritative(scope, order: "one")?.body == "body:one", "authoritative promotion")
        try stage("two"); try stage("three")
        transport.timeout = false
        transport.switchScope = { active = false }
        report = try await worker.runOnce()
        try check(report.first?.outcome == .scopeChanged && report.count == 1, "scope switch stops pass")
        try check(try store.pending(scope).map(\.state) == [.reserved, .queued], "original reservation survives switch")
        transport.switchScope = nil; active = true
        report = try await recovered.runOnce()
        try check(report.count == 2 && report.allSatisfy { $0.outcome == .confirmed }, "resume and independent order")
        try check(transport.sent == 3, "one submission per operation")
        try stage("four"); try stage("five")
        transport.timeout = true
        _ = try await recovered.runOnce(limit: 1)
        transport.missing = true; transport.timeout = false
        _ = try await recovered.runOnce(limit: 1)
        try check(try store.authoritative(scope, order: "five")?.body == "body:five", "bounded pass does not starve later orders")
        try check(try store.pending(scope).first?.operation == "four", "unresolved preserved")
        print("PASS purchase worker: offline, timeout, restart, 404, wrong receipt, wrong readback, scope change, independent order, bounded fairness")
    }
}
