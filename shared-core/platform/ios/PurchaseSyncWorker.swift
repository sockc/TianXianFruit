import Foundation

/// The production bridge must implement these operations using the existing
/// capability checks, exact original proposal and PurchaseAtomicReadbackPolicy.
/// This file has no URLSession, account credentials or production endpoint.
@MainActor
protocol PurchaseSyncTransport {
    func prepare(scope: PurchaseSQLiteStore.Scope, task: PurchaseSQLiteStore.Pending) async throws -> Data
    func submitOriginal(scope: PurchaseSQLiteStore.Scope, task: PurchaseSQLiteStore.Pending, request: Data) async throws -> PurchaseSyncReceipt
    func lookupOriginal(scope: PurchaseSQLiteStore.Scope, task: PurchaseSQLiteStore.Pending, request: Data) async throws -> PurchaseSyncReceipt?
    func readVerified(scope: PurchaseSQLiteStore.Scope, task: PurchaseSQLiteStore.Pending, request: Data, receipt: Data) async throws -> PurchaseSyncReadback?
}

/// These are outputs of an authenticated protocol verifier, NOT raw HTTP bodies.
/// Binding all fields here provides a second guard before modifying SQLite.
struct PurchaseSyncReceipt {
    let scope: PurchaseSQLiteStore.Scope
    let operation: String
    let request: Data
    let bytes: Data
}
struct PurchaseSyncReadback {
    let scope: PurchaseSQLiteStore.Scope
    let operation: String
    let order: String
    let request: Data
    let receipt: Data
    let base: PurchaseSQLiteStore.Base
}

@MainActor
final class PurchaseSyncWorker {
    typealias Store = PurchaseSQLiteStore
    enum Outcome: Equatable {
        case confirmed, waitingForOriginal, waitingForReadback, retained, rejected, scopeChanged
    }
    struct Report {
        let operation: String
        let outcome: Outcome
    }
    private let store: Store
    private let transport: any PurchaseSyncTransport
    private let scope: Store.Scope
    private let scopeIsCurrent: @MainActor () -> Bool
    private var running = false
    private var lastVisited: String?

    init(store: Store, transport: any PurchaseSyncTransport, scope: Store.Scope,
         scopeIsCurrent: @escaping @MainActor () -> Bool) {
        self.store = store; self.transport = transport; self.scope = scope
        self.scopeIsCurrent = scopeIsCurrent
    }

    /// One bounded pass. UI calls this separately from synchronous local save.
    /// No busy loop, sleep, implicit retry or automatic conflict resolution.
    func runOnce(limit: Int = 30) async throws -> [Report] {
        guard !running, scopeIsCurrent(), !Task.isCancelled, limit > 0 else { return [] }
        running = true
        defer { running = false }
        let candidates = try store.pending(scope).filter { $0.state != .rejected }
        let offset = lastVisited.flatMap { id in candidates.firstIndex { $0.operation == id } }.map { $0 + 1 } ?? 0
        let work = (Array(candidates.dropFirst(offset)) + Array(candidates.prefix(offset))).prefix(limit)
        var reports: [Report] = []
        for task in work {
            guard scopeIsCurrent(), !Task.isCancelled else { break }
            lastVisited = task.operation
            let outcome: Outcome
            do { outcome = try await process(task) }
            catch { outcome = scopeIsCurrent() && !Task.isCancelled ? .retained : .scopeChanged }
            reports.append(Report(operation: task.operation, outcome: outcome))
            if outcome == .scopeChanged { break }
        }
        return reports
    }

    private func active() -> Bool { scopeIsCurrent() && !Task.isCancelled }

    private func receiptMatches(_ result: PurchaseSyncReceipt, _ task: Store.Pending, _ request: Data) -> Bool {
        result.scope == scope && result.operation == task.operation &&
            result.request == request && !result.bytes.isEmpty
    }

    private func process(_ task: Store.Pending) async throws -> Outcome {
        guard active() else { return .scopeChanged }
        switch task.state {
        case .queued:
            // Prepare must verify live capability, master identities, original
            // version and financial evidence; failure leaves the task queued.
            let request = try await transport.prepare(scope: scope, task: task)
            guard active() else { return .scopeChanged }
            guard !request.isEmpty,
                  try store.reserve(scope, operation: task.operation, request: request)
            else { return .retained }
            // Reservation precedes the ONLY permitted first submission.
            // If process dies here, the next run looks up the original.
            guard active() else { return .scopeChanged }
            let result: PurchaseSyncReceipt
            do {
                result = try await transport.submitOriginal(scope: scope, task: task, request: request)
            } catch {
                // Any exception (including HTTP 409) has unknown outcome until
                // original-operation evidence proves otherwise.
                _ = try store.markUnknown(scope, operation: task.operation)
                return active() ? .waitingForOriginal : .scopeChanged
            }
            guard active() else { return .scopeChanged }
            guard receiptMatches(result, task, request) else {
                _ = try store.markUnknown(scope, operation: task.operation)
                return .waitingForOriginal
            }
            guard try store.acceptVerified(scope, operation: task.operation, receipt: result.bytes)
            else { return .retained }
            return try await verify(task, request: request, receipt: result.bytes)
        case .reserved, .unknown:
            guard let request = task.request else { return .retained }
            guard let result = try await transport.lookupOriginal(scope: scope, task: task, request: request)
            else { return active() ? .waitingForOriginal : .scopeChanged }
            guard active() else { return .scopeChanged }
            guard receiptMatches(result, task, request) else { return .waitingForOriginal }
            guard try store.acceptVerified(scope, operation: task.operation, receipt: result.bytes)
            else { return .retained }
            return try await verify(task, request: request, receipt: result.bytes)
        case .accepted:
            guard let request = task.request, let receipt = task.receipt else { return .retained }
            return try await verify(task, request: request, receipt: receipt)
        case .rejected:
            return .rejected
        case .confirmed, .cancelled:
            return .retained
        }
    }

    private func verify(_ task: Store.Pending, request: Data, receipt: Data) async throws -> Outcome {
        guard active() else { return .scopeChanged }
        guard let result = try await transport.readVerified(scope: scope, task: task, request: request, receipt: receipt)
        else { return active() ? .waitingForReadback : .scopeChanged }
        guard active() else { return .scopeChanged }
        guard result.scope == scope, result.operation == task.operation, result.order == task.order,
              result.request == request, result.receipt == receipt,
              result.base.body == task.nextBody, result.base.version > (task.expectedVersion ?? 0)
        else { return .waitingForReadback }
        try store.confirmReadback(scope, operation: task.operation, base: result.base)
        return .confirmed
    }
}
