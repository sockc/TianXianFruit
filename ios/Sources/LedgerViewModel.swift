import Foundation
import SwiftUI

/// Saved only after /auth/me and /books succeed for this exact account.
/// No password and no business write permission is stored here.
private struct VerifiedProfile: Codable {
    let account: Account
    let books: [CloudBook]
}

@MainActor
final class LedgerViewModel: ObservableObject {
    // Presentation-only date. Never used as an implicit cloud-write date.
    @Published var workDate = Date()
    // UI-only navigation guard while the inline purchase editor owns unsaved input.
    @Published var inlinePurchaseEditing = false
    @Published var inlineBusinessEditing = false
    var inlineLedgerEditing: Bool { inlinePurchaseEditing || inlineBusinessEditing }
    @Published private(set) var account: Account?
    @Published private(set) var books: [CloudBook] = []
    @Published private(set) var selectedBookID: String?
    @Published private(set) var snapshot = ReadOnlySnapshot()
    // A successful empty incremental pull changes the last-sync time, not
    // the inventory source. Full replacements always invalidate the view.
    @Published private(set) var ledgerContentRevision: UInt64 = 0
    @Published private(set) var isBusy = false
    @Published private(set) var errorMessage: String?
    @Published private(set) var lastSyncAt: Date?
    @Published private(set) var currentCursor: Int64 = 0
    @Published private(set) var isUsingCachedAuthorization = false
    @Published private(set) var cacheAvailable = true
    @Published private(set) var businessCommitCapabilities: BusinessCommitCapabilities?
    @Published private(set) var businessCommitError: String?
    @Published private(set) var isBusinessCommitBusy = false
    @Published private(set) var purchaseCommitCapabilities: PurchaseCommitCapabilities?
    @Published private(set) var purchaseCommitError: String?
    @Published private(set) var isPurchaseCommitBusy = false
    @Published private(set) var settlementCommitCapabilities: TXSettlementCommitCapabilities?
    @Published private(set) var settlementCommitError: String?
    @Published private(set) var isSettlementCommitBusy = false
    @Published private(set) var isLedgerV33Busy = false
    @Published private(set) var customerSnapshot = CustomerReadSnapshot()
    @Published private(set) var customerCursor: Int64 = 0
    @Published private(set) var customerSyncedAt: Date?
    @Published private(set) var customerError: String?
    @Published private(set) var isCustomerBusy = false
    @Published private(set) var customerAPIAvailable = false
    @Published private(set) var customerOvernightCovered = false
    @Published private(set) var weatherOverview: WeatherForecastResponse?
    @Published private(set) var selectedWeatherStoreID = ""
    @Published private(set) var weatherCheckedAt: Date?
    @Published private(set) var weatherError: String?
    @Published private(set) var weatherBusy = false

    // The date-rule cache is presentation only, isolated from the write journal.
    @Published private(set) var v69ReadEntry: TXV69ReadRules.Entry?
    @Published private(set) var v69ReadError: String?
    @Published private(set) var v69ReadFresh = false
    private var v69ReadRequest: UUID?
    private let api = CloudAPI()
    private var cache: LocalLedgerCache?
    private var accessToken: String?
    private var restoring = false
    @Published private(set) var sessionVerificationPending = false
    @Published private(set) var startupLoading = false
    @Published private(set) var localWriteSyncBusy = false
    @Published private(set) var purchaseBackgroundRefresh = false
    @Published private(set) var localWriteSyncIssue: String?
    @Published private(set) var localWriteSyncRevision = 0
    @Published private(set) var localInventorySyncRevision = 0
    @Published private(set) var localPendingCount = 0
    private var localWriteWorkerID: UUID?
    // Memory-only presentation permissions; live write checks remain mandatory.
    @Published private(set) var permissionRevision = 0
    @Published private(set) var businessV2Permission: TXBusinessV2Capabilities?
    @Published private(set) var billV3Permission: TXBillV3Capabilities?
    @Published private(set) var historyBillPermission: TXHistoryBillV4Capabilities?
    @Published private(set) var ledgerPermission: TXLedgerV33Capabilities?
    private var permissionEpoch = UUID()
    private var permissionRefreshID: UUID?
    private var recordEligibility: [String: Bool] = [:]

    private func clearSessionPermissions() {
        permissionEpoch = UUID()
        permissionRefreshID = nil
        businessV2Permission = nil; billV3Permission = nil
        historyBillPermission = nil; ledgerPermission = nil
        businessCommitCapabilities = nil; purchaseCommitCapabilities = nil
        settlementCommitCapabilities = nil
        recordEligibility.removeAll()
        permissionRevision += 1
    }
    // The local editor may accept input before live authorization is ready.
    // The queue still requires live capability before any cloud write.
    var businessV2LocalEntryAllowed: Bool {
        guard let book = selectedBook, PurchaseWorkspaceDraftPolicy.authorized(book: book, account: account) else { return false }
        return businessV2Permission?.allows(book: book) ?? true
    }

    var businessV2PresentationAllowed: Bool {
        guard let book = selectedBook, account != nil, accessToken != nil, !isUsingCachedAuthorization else { return false }
        return businessV2Permission?.allows(book: book) == true
    }
    /// Refresh only on the explicit new-entry action if presentation cached
    /// V2 authorization is missing. Never route a network failure to V1.
    func refreshBusinessV2ForEntry() async throws -> Bool {
        guard let token = accessToken, let book = selectedBook,
              let username = account?.username, !isUsingCachedAuthorization else {
            throw BusinessAtomicError.scope
        }
        let epoch = permissionEpoch
        let caps = try await api.businessV2Capabilities(token: token, bookID: book.id)
        guard permissionEpoch == epoch, accessToken == token, selectedBookID == book.id,
              account?.username == username, !isUsingCachedAuthorization else {
            throw BusinessAtomicError.scope
        }
        businessV2Permission = caps
        permissionRevision += 1
        return caps.allows(book: book)
    }

    var billV3PresentationAllowed: Bool {
        guard let book = selectedBook, account != nil, accessToken != nil, !isUsingCachedAuthorization,
              book.name.hasPrefix("iOS_TEST_") else { return false }
        return billV3Permission?.allows(book: book) == true
    }
    func cachedHistoryBillAuthorization(bookID: String) -> TXHistoryBillV4Capabilities? {
        guard let book = selectedBook, book.id == bookID, account != nil, accessToken != nil,
              !isUsingCachedAuthorization, let cap = historyBillPermission, cap.allows(book: book) else { return nil }
        return cap
    }

    init() {
        do { cache = try LocalLedgerCache() }
        catch {
            cacheAvailable = false
            errorMessage = error.localizedDescription
        }
        // Previously verified identity is available before the first render.
        // It is not a grant to perform a cloud write.
        if let token = SecureStore.read("access-token"), !token.isEmpty {
            accessToken = token
            sessionVerificationPending = true
            if let profile = cachedProfile() {
                account = profile.account
                books = profile.books.filter(\.isAvailable)
                isUsingCachedAuthorization = true
                restorePreferredBook(for: profile.account)
            } else {
                startupLoading = true
            }
        }
    }

    var selectedBook: CloudBook? { books.first(where: { $0.id == selectedBookID }) }

    var selectedWeatherLocation: WeatherLocation? {
        snapshot.weatherLocations.first { $0.id == selectedWeatherStoreID }
    }

    var weatherRisks: [WeatherBusinessRisk] {
        guard let overview = weatherOverview else { return [] }
        return WeatherWeekPolicy.risks(overview.daily, today: BusinessDates.key(Date()))
    }

    var weatherHeadline: String? { WeatherWeekPolicy.headline(weatherRisks) }

    func chooseWeatherLocation(_ storeID: String) {
        guard snapshot.weatherLocations.contains(where: { $0.id == storeID }) else { return }
        if selectedWeatherStoreID == storeID { return }
        selectedWeatherStoreID = storeID
        weatherOverview = nil
        weatherCheckedAt = nil
        weatherError = nil
        Task { await refreshWeather() }
    }

    /// Forecasts are intentionally ephemeral: NEVER persisted in SQLite,
    /// and NEVER pushed to the production server.
    func refreshWeather(force: Bool = false) async {
        guard !weatherBusy, let token = accessToken,
              let book = selectedBookID,
              let location = selectedWeatherLocation else { return }
        if !force, let at = weatherCheckedAt,
           weatherOverview != nil, Date().timeIntervalSince(at) < 30 * 60 { return }
        weatherBusy = true
        weatherError = nil
        defer { weatherBusy = false }
        do {
            let response = try await api.weatherForecast(
                token: token, bookID: book,
                latitude: location.latitude, longitude: location.longitude,
                date: BusinessDates.key(Date()))
            guard self.accessToken == token, self.selectedBookID == book,
                  self.selectedWeatherStoreID == location.id else { return }
            guard !response.daily.isEmpty else {
                throw CloudAPIError(status: 0, message: "天气服务暂未提供未来7日预报")
            }
            weatherOverview = response
            weatherCheckedAt = Date()
        } catch {
            weatherError = error.localizedDescription
        }
    }


    /// V1.0.27 server only accepts business commits to iOS_TEST_ books.
    /// The server is authoritative; this client guard prevents misleading UI.
    var businessTestBookAllowed: Bool {
        TXTestBookAccess.isCandidate(selectedBook, account: account,
                                      offline: isUsingCachedAuthorization)
    }

    /// Only a live server capability for THIS selected book enables writes.
    var businessCloudBookAllowed: Bool {
        guard let book = selectedBook, !isUsingCachedAuthorization,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: account),
              let caps = businessCommitCapabilities else { return false }
        return caps.allows(book: book)
    }

    /// Check every implemented test-write capability when the book changes.
    /// Real POSTs still revalidate online server permission and immutable outbox.
    func refreshAllTestWriteCapabilities() async {
        guard let token = accessToken, let book = selectedBookID, let username = account?.username,
              !isUsingCachedAuthorization, permissionRefreshID == nil else { return }
        let epoch = permissionEpoch, request = UUID()
        permissionRefreshID = request
        defer { if permissionRefreshID == request { permissionRefreshID = nil } }
        func sameScope() -> Bool {
            permissionEpoch == epoch && accessToken == token && selectedBookID == book &&
                account?.username == username && !isUsingCachedAuthorization
        }
        let v2 = try? await api.businessV2Capabilities(token: token, bookID: book)
        guard sameScope() else { return }
        let v33 = try? await api.v33Capabilities(token: token, bookID: book)
        guard sameScope() else { return }
        let v4 = try? await api.historyBillV4Capabilities(token: token, bookID: book)
        guard sameScope() else { return }
        var v3: TXBillV3Capabilities?
        if selectedBook?.name.hasPrefix("iOS_TEST_") == true {
            v3 = try? await api.billV3Capabilities(token: token, bookID: book)
        }
        guard sameScope() else { return }
        businessV2Permission = v2; ledgerPermission = v33
        historyBillPermission = v4; billV3Permission = v3
        recordEligibility.removeAll()
        await refreshBusinessCommitCapabilities()
        guard sameScope() else { return }
        await refreshPurchaseCommitCapabilities()
        guard sameScope() else { return }
        await refreshSettlementCapabilities()
        guard sameScope() else { return }
        permissionRevision += 1
        requestLocalWriteSync()
    }

    private func businessV2Scope(_ scope: TXBusinessV2EditorScope, token: String) -> Bool {
        scope.permits(account, selectedBook) && accessToken == token && !isUsingCachedAuthorization
    }

    func checkBusinessV2(_ scope: TXBusinessV2EditorScope) async throws -> Bool {
        guard let token = accessToken, businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        let caps = try await api.businessV2Capabilities(token: token, bookID: scope.book)
        guard businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        guard let book = selectedBook else { throw BusinessAtomicError.scope }
        return caps.allows(book: book)
    }

    private func freshBusinessV2(_ scope: TXBusinessV2EditorScope, token: String, forceFull: Bool = true) async throws {
        guard businessV2Scope(scope, token: token), !isBusy, !isCustomerBusy else { throw BusinessAtomicError.scope }
        let before = lastSyncAt
        let customerBefore = customerSyncedAt
        await refresh(forceFull: forceFull)
        guard businessV2Scope(scope, token: token), errorMessage == nil, let last = lastSyncAt,
              before == nil || last > before! else { throw BusinessAtomicError.cloudConflict }
        await refreshCustomer(forceFull: forceFull)
        guard businessV2Scope(scope, token: token), customerError == nil, customerAPIAvailable,
              customerOvernightCovered, let latest = customerSyncedAt,
              customerBefore == nil || latest > customerBefore! else { throw BusinessAtomicError.cloudConflict }
    }

    private func historyBillV4Scope(_ immutable:TXHistoryBillV4Prepared,token:String) -> Bool {
        immutable.permits(account,selectedBook) && accessToken == token && !isUsingCachedAuthorization
    }
    func historyBillV4Authorization(bookID:String) async throws -> TXHistoryBillV4Capabilities? {
        guard let token = accessToken,let book = selectedBook,let user = account,
              book.id == bookID,book.isAvailable,!isUsingCachedAuthorization else { return nil }
        let caps = try await api.historyBillV4Capabilities(token:token,bookID:bookID)
        guard accessToken == token,selectedBookID == bookID,account?.username == user.username,
              !isUsingCachedAuthorization,let current = selectedBook,caps.allows(book:current) else { return nil }
        return caps
    }
    private func checkLegacyHistoryJobs(book:CloudBook,account:Account,recordID:String) throws {
        let store = try TestDraftStore()
        guard !(try store.businessEditJobs(account:account.username,book:book.id)).contains(where:{
            $0.original.syncId == recordID && $0.state != .complete
        }), !(try store.businessJobs(account:account.username,book:book.id)).contains(where:{
            $0.syncID == recordID && $0.state != .complete
        }) else { throw BusinessAtomicError.locked }
    }
    func submitHistoryBillV4(_ immutable:TXHistoryBillV4Prepared,batch:TXBillBatchPreview) async throws {
        let r = immutable.request
        guard !isBusinessCommitBusy,!isPurchaseCommitBusy,!isSettlementCommitBusy,!isLedgerV33Busy,!v33HasPending,
              let token = accessToken,historyBillV4Scope(immutable,token:token) else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        let outbox = try TXHistoryBillV4Outbox()
        guard try outbox.load(bookID:r.book_id,recordID:r.record_sync_id) == nil else { throw BusinessAtomicError.locked }
        try await freshBusinessV2(immutable.scope,token:token)
        let caps = try await api.historyBillV4Capabilities(token:token,bookID:r.book_id)
        guard historyBillV4Scope(immutable,token:token),let book = selectedBook,let user = account,
              caps.allows(book:book),!isBusy,!isCustomerBusy,!v33HasPending,
              customerCursor == r.bill.expected_customer_cursor,
              let sale = snapshot.records["store_daily_record|"+r.record_sync_id],
              BusinessCorrectionEntryPolicy.historyBillEligible(book:book,record:sale,events:Array(snapshot.records.values),cachedAuthorization:false),
              let op = UUID(uuidString:r.operation_id)
        else { throw BusinessAtomicError.cloudConflict }
        try checkLegacyHistoryJobs(book:book,account:user,recordID:r.record_sync_id)
        let plan = try TXHistoryBillPlan.prepare(record:sale,records:Array(snapshot.records.values),
            events:Array(customerSnapshot.events.values),partner:r.bill.partner_sync_id,batch:batch,
            channels:Set(r.bill.channels),cursor:customerCursor)
        let rebuilt = try TXHistoryBillV4Prepared.prepare(plan:plan,account:user,book:book,operationID:op,capabilities:caps)
        guard rebuilt == immutable,try outbox.load(bookID:r.book_id,recordID:r.record_sync_id) == nil else {
            throw BusinessAtomicError.cloudConflict
        }
        try outbox.reserve(immutable)
        let receipt = try await api.historyBillV4Commit(token:token,immutable:immutable,book:book,account:user,capabilities:caps)
        try await verifyHistoryBillV4(immutable,receipt:receipt,token:token)
    }
    func recoverHistoryBillV4(_ immutable:TXHistoryBillV4Prepared) async throws {
        let r = immutable.request
        guard !isBusinessCommitBusy,!isPurchaseCommitBusy,!isSettlementCommitBusy,!isLedgerV33Busy,
              let token = accessToken,historyBillV4Scope(immutable,token:token),let book = selectedBook,let user = account,
              try TXHistoryBillV4Outbox().load(bookID:r.book_id,recordID:r.record_sync_id) == immutable
        else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        guard let receipt = try await api.historyBillV4Operation(token:token,immutable:immutable,book:book,account:user) else {
            throw BusinessAtomicError.missingResult
        }
        try await verifyHistoryBillV4(immutable,receipt:receipt,token:token)
    }
    private func verifyHistoryBillV4(_ immutable:TXHistoryBillV4Prepared,receipt:TXHistoryBillV4Receipt,token:String) async throws {
        // Keep both-stream verification exact. Prefer incremental pulls; only
        // fetch complete streams if the original receipt is not yet verified.
        try await freshBusinessV2(immutable.scope,token:token,forceFull:false)
        guard historyBillV4Scope(immutable,token:token) else { throw BusinessAtomicError.scope }
        if !receipt.verified(immutable,records:Array(snapshot.records.values),events:Array(customerSnapshot.events.values),
                ledgerCursor:currentCursor,customerCursor:customerCursor) {
            try await freshBusinessV2(immutable.scope,token:token,forceFull:true)
        }
        guard historyBillV4Scope(immutable,token:token),
              receipt.verified(immutable,records:Array(snapshot.records.values),events:Array(customerSnapshot.events.values),
                ledgerCursor:currentCursor,customerCursor:customerCursor) else { throw BusinessAtomicError.readback }
    }

    private func billV3Scope(_ scope: TXBusinessV2EditorScope, token: String) -> Bool {
        businessV2Scope(scope, token: token) && selectedBook?.name.hasPrefix("iOS_TEST_") == true
    }

    func checkBillV3(_ scope: TXBusinessV2EditorScope) async throws -> Bool {
        guard let token = accessToken, billV3Scope(scope, token: token) else { return false }
        let caps = try await api.billV3Capabilities(token: token, bookID: scope.book)
        guard billV3Scope(scope, token: token), let book = selectedBook else { return false }
        return caps.allows(book: book)
    }

    func submitBillV3(_ immutable: TXBillV3Prepared, plan: TXBillLocalPlan) async throws {
        let scope = immutable.base.scope
        guard !isBusinessCommitBusy, !isPurchaseCommitBusy, !isSettlementCommitBusy, !isLedgerV33Busy, !v33HasPending,
              let token = accessToken, billV3Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        let outbox = try TXBillV3Outbox()
        guard try outbox.load(scope) == nil, try TXBusinessV2Outbox().load(scope) == nil,
              try TXBillPlanStore.load(scope) == plan,
              try TXBusinessV2DraftStore.load(scope) == plan.original else { throw BusinessAtomicError.locked }
        try await freshBusinessV2(scope, token: token)
        let caps = try await api.billV3Capabilities(token: token, bookID: scope.book)
        guard billV3Scope(scope, token: token), let book = selectedBook, let user = account,
              caps.allows(book: book), !isBusy, !isCustomerBusy, !v33HasPending else { throw BusinessAtomicError.unavailable }
        guard !(try BusinessLocalDraftStore.loadChecked(account: scope.account, bookID: scope.book))
            .contains(where: { $0.date == scope.date && $0.storeID == scope.storeID }),
              try TXBillPlanStore.load(scope) == plan,
              try TXBusinessV2DraftStore.load(scope) == plan.original,
              try TXBusinessV2Outbox().load(scope) == nil,
              try outbox.load(scope) == nil else { throw BusinessAtomicError.locked }
        let rebuilt = try TXBillV3Prepared.prepare(plan: plan, scope: scope, account: user, book: book,
            records: Array(snapshot.records.values), events: Array(customerSnapshot.events.values), cursor: customerCursor)
        guard rebuilt == immutable else { throw BusinessAtomicError.cloudConflict }
        // Reserve before the one network write. Never place proposed amounts
        // in ordinary V1/V2 drafts; no fallbacks or automatic retransmission.
        try outbox.reserve(immutable)
        let receipt = try await api.billV3Commit(token: token, immutable: immutable,
            book: book, account: user, capabilities: caps)
        try await verifyBillV3(immutable, receipt: receipt, token: token)
    }

    func recoverBillV3(_ immutable: TXBillV3Prepared) async throws {
        let scope = immutable.base.scope
        guard !isBusinessCommitBusy, !isPurchaseCommitBusy, !isSettlementCommitBusy, !isLedgerV33Busy,
              let token = accessToken, billV3Scope(scope, token: token), let book = selectedBook, let user = account,
              try TXBillV3Outbox().load(scope) == immutable else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        // Recovery remains available if the server stops admitting new writes.
        guard let receipt = try await api.billV3Operation(token: token, immutable: immutable, book: book, account: user) else {
            throw BusinessAtomicError.missingResult
        }
        try await verifyBillV3(immutable, receipt: receipt, token: token)
    }

    private func verifyBillV3(_ immutable: TXBillV3Prepared, receipt: TXBillV3Receipt, token: String) async throws {
        try await freshBusinessV2(immutable.base.scope, token: token)
        guard billV3Scope(immutable.base.scope, token: token),
              receipt.verified(immutable, records: Array(snapshot.records.values),
                events: Array(customerSnapshot.events.values), ledgerCursor: currentCursor, customerCursor: customerCursor)
        else { throw BusinessAtomicError.readback }
    }

    func submitBusinessV2(_ immutable: TXBusinessV2Immutable, draft: TXBusinessV2LocalDraft) async throws {
        try await submitBusinessV2Checked(immutable, draft: draft, forceFull: true)
    }

    // Ordinary queued drafts already use a verified committed cache. Still
    // pull both streams again and rebuild the exact request before the POST.
    // The explicit bill/interactive path continues to require a full replay.
    private func submitBusinessV2Checked(_ immutable: TXBusinessV2Immutable,
                                         draft: TXBusinessV2LocalDraft, forceFull: Bool,
                                         queuedIntent: TXBusinessV2QueuedIntent? = nil) async throws {
        let scope = immutable.scope
        guard !isBusinessCommitBusy, !isPurchaseCommitBusy, !isSettlementCommitBusy, !isLedgerV33Busy,
              let token = accessToken, businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        try TXBillPlanStore.requireNoPlan(scope)
        guard try TXBillV3Outbox().load(scope) == nil else { throw BusinessAtomicError.locked }
        let outbox = try TXBusinessV2Outbox()
        guard try outbox.load(scope) == nil else { throw BusinessAtomicError.locked }
        try await freshBusinessV2(scope, token: token, forceFull: forceFull)
        let caps = try await api.businessV2Capabilities(token: token, bookID: scope.book)
        guard businessV2Scope(scope, token: token), let book = selectedBook, let user = account,
              caps.allows(book: book),
              !isBusy, !isCustomerBusy else { throw BusinessAtomicError.unavailable }
        guard !(try BusinessLocalDraftStore.loadChecked(account: scope.account, bookID: scope.book))
            .contains(where: { $0.date == scope.date && $0.storeID == scope.storeID }) else { throw BusinessAtomicError.locked }
        try TXBillPlanStore.requireNoPlan(scope)
        guard try TXBillV3Outbox().load(scope) == nil else { throw BusinessAtomicError.locked }
        let rebuilt = try TXBusinessV2DraftPolicy.prepare(draft, scope: scope, account: user, book: book,
            records: Array(snapshot.records.values), events: Array(customerSnapshot.events.values))
        guard rebuilt == immutable.prepared else { throw BusinessAtomicError.cloudConflict }
        let verifiedLedgerCursor = currentCursor, verifiedCustomerCursor = customerCursor
        let verifiedRevision = ledgerContentRevision
        // Persist exact request before the only POST. Any failure is query-only.
        let dated = try await v69WorkflowContext(token: token, lookup: false)
        guard businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        if let queuedIntent {
            guard !isBusy, !isCustomerBusy, errorMessage == nil, customerError == nil,
                  currentCursor == verifiedLedgerCursor, customerCursor == verifiedCustomerCursor,
                  ledgerContentRevision == verifiedRevision, customerOvernightCovered,
                  try outbox.queued(scope) == queuedIntent else { throw BusinessAtomicError.cloudConflict }
            try outbox.reserveQueued(immutable, intent: queuedIntent)
        } else {
            try TXBusinessV2DraftStore.save(draft, scope: scope)
            try outbox.reserve(immutable)
        }
        let receipt = try await api.businessV2Commit(token: token, immutable: immutable,
            book: book, account: user, capabilities: caps, dated: dated)
        try await verifyBusinessV2(immutable, receipt: receipt, token: token)
    }

    func recoverBusinessV2(_ immutable: TXBusinessV2Immutable) async throws {
        guard !isBusinessCommitBusy, let token = accessToken,
              businessV2Scope(immutable.scope, token: token),
              try TXBusinessV2Outbox().load(immutable.scope) == immutable else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        let dated = try await v69WorkflowContext(token: token, lookup: true)
        guard businessV2Scope(immutable.scope, token: token) else { throw BusinessAtomicError.scope }
        guard let receipt = try await api.businessV2Operation(token: token, immutable: immutable, dated: dated) else {
            throw BusinessAtomicError.missingResult
        }
        try await verifyBusinessV2(immutable, receipt: receipt, token: token)
    }

    private func verifyBusinessV2(_ immutable: TXBusinessV2Immutable, receipt: TXBusinessV2Receipt,
                                  token: String) async throws {
        try await freshBusinessV2(immutable.scope, token: token, forceFull: false)
        if !TXBusinessV2Readback.verified(immutable, receipt: receipt,
            records: Array(snapshot.records.values), events: Array(customerSnapshot.events.values),
            ledgerCursor: currentCursor) {
            try await freshBusinessV2(immutable.scope, token: token)
        }
        guard TXBusinessV2Readback.verified(immutable, receipt: receipt,
            records: Array(snapshot.records.values), events: Array(customerSnapshot.events.values),
            ledgerCursor: currentCursor) else { throw BusinessAtomicError.readback }
    }

    func refreshBusinessCommitCapabilities() async {
        let epoch = permissionEpoch
        businessCommitCapabilities = nil
        businessCommitError = nil
        guard let user = account, let token = accessToken,
              let book = selectedBookID, !isUsingCachedAuthorization else {
            businessCommitError = "账号尚未通过在线授权，正式营业上传不可用"
            return
        }
        do {
            let caps = try await api.businessCapabilities(token: token, bookID: book)
            guard self.permissionEpoch == epoch, self.account?.username == user.username,
                  self.accessToken == token, self.selectedBookID == book else { return }
            guard let selected = selectedBook else { return }
            if caps.allows(book: selected) {
                businessCommitCapabilities = caps
            } else {
                businessCommitError = "此账本尚未获得服务端营业写入授权；本机草稿不受影响"
            }
        } catch {
            guard self.permissionEpoch == epoch, self.account?.username == user.username, self.accessToken == token, self.selectedBookID == book else { return }
            businessCommitError = "服务器未提供正式营业事务能力；本机草稿不受影响"
        }
    }

    func commitBusiness(_ proposal: BusinessCommitProposal)
        async throws -> BusinessCommitReceipt {
        guard !isBusinessCommitBusy, !isBusy,
              let user = account, let book = selectedBook, let token = accessToken,
              !isUsingCachedAuthorization,
              user.username.lowercased() == proposal.account.lowercased(),
              book.id == proposal.bookID,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: user)
        else { throw BusinessAtomicError.scope }
        try TXBusinessV2Outbox.requireV1Free(book: book, account: user.username,
            date: proposal.date, storeID: proposal.storeSyncID)
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        // Never use cached capability to authorize a transaction.
        let caps = try await api.businessCapabilities(token: token, bookID: book.id)
        guard caps.allows(book: book), self.accessToken == token,
              self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw BusinessAtomicError.unavailable
        }
        let receipt = try await api.businessCommit(token: token, proposal: proposal)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw BusinessAtomicError.scope
        }
        return receipt
    }

    func findBusinessCommit(_ proposal: BusinessCommitProposal)
        async throws -> BusinessCommitReceipt? {
        guard !isBusinessCommitBusy, let user = account,
              let book = selectedBook, let token = accessToken,
              !isUsingCachedAuthorization,
              user.username.lowercased() == proposal.account.lowercased(),
              book.id == proposal.bookID else { throw BusinessAtomicError.scope }
        isBusinessCommitBusy = true
        defer { isBusinessCommitBusy = false }
        let result = try await api.businessOperation(token: token, proposal: proposal)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw BusinessAtomicError.scope
        }
        return result
    }

    /// Capability checked online for the current test ledger and rechecked per POST.
    func refreshSettlementCapabilities() async {
        let epoch = permissionEpoch
        settlementCommitCapabilities = nil
        settlementCommitError = nil
        guard let user = account, let token = accessToken,
              let book = selectedBook, !isUsingCachedAuthorization,
              TXFormalLedgerAccess.localCandidate(book, account: user, offline: false)
        else {
            settlementCommitError = "离线授权及只读成员禁止结算"
            return
        }
        do {
            let capabilities = try await api.settlementCapabilities(
                token: token, bookID: book.id)
            guard self.permissionEpoch == epoch, self.account?.username == user.username,
                  self.accessToken == token, self.selectedBookID == book.id else { return }
            if capabilities.allows(book: book) { settlementCommitCapabilities = capabilities }
            else { settlementCommitError = "此账本尚未获得服务端结算权限" }
        } catch {
            guard self.permissionEpoch == epoch, self.account?.username == user.username, self.accessToken == token, self.selectedBookID == book.id else { return }
            settlementCommitError = "无法确认服务端结算原子事务能力"
        }
    }

    func commitSettlement(_ prepared: TXSettlementLocalPreparation)
        async throws -> TXSettlementCommitReceipt {
        guard !isSettlementCommitBusy, !isBusy, !isLedgerV33Busy, !v33HasPending,
              !isBusinessCommitBusy, !isPurchaseCommitBusy,
              let user = account, let book = selectedBook, let token = accessToken,
              !isUsingCachedAuthorization,
              TXFormalLedgerAccess.localCandidate(book, account: user, offline: false),
              user.username.lowercased() == prepared.account.lowercased(),
              book.id.lowercased() == prepared.bookID.lowercased()
        else { throw TXSettlementAtomicError.scope }
        isSettlementCommitBusy = true
        defer { isSettlementCommitBusy = false }
        // Never rely only on a cached capability or an old test-book selection.
        let capabilities = try await api.settlementCapabilities(
            token: token, bookID: book.id)
        guard capabilities.allows(book: book), self.accessToken == token,
              self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw TXSettlementAtomicError.unavailable
        }
        let dated = try await v69WorkflowContext(token: token, lookup: false)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else { throw TXSettlementAtomicError.scope }
        let receipt = try await api.settlementCommit(token: token, prepared: prepared, dated: dated)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw TXSettlementAtomicError.scope
        }
        return receipt
    }

    func findSettlementOperation(_ prepared: TXSettlementLocalPreparation)
        async throws -> TXSettlementCommitReceipt? {
        guard !isSettlementCommitBusy, !isUsingCachedAuthorization,
              let user = account, let book = selectedBook, let token = accessToken,
              TXFormalLedgerAccess.localCandidate(book, account: user, offline: false),
              user.username.lowercased() == prepared.account.lowercased(),
              book.id.lowercased() == prepared.bookID.lowercased()
        else { throw TXSettlementAtomicError.scope }
        isSettlementCommitBusy = true
        defer { isSettlementCommitBusy = false }
        let dated = try await v69WorkflowContext(token: token, lookup: true)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else { throw TXSettlementAtomicError.scope }
        let receipt = try await api.settlementOperation(token: token, prepared: prepared, dated: dated)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == user.username else {
            throw TXSettlementAtomicError.scope
        }
        return receipt
    }

    /// Never infer production-write capability from an Android/older server.
    /// Missing routes, offline access, or cached authorization all mean off.
    func refreshPurchaseCommitCapabilities(preservePresentation: Bool = false) async {
        let epoch = permissionEpoch
        if !preservePresentation { purchaseCommitCapabilities = nil; purchaseCommitError = nil }
        guard let account, let token = accessToken,
              let book = selectedBookID,
              !isUsingCachedAuthorization else { return }
        do {
            let caps = try await api.purchaseCapabilities(token: token, bookID: book)
            guard self.permissionEpoch == epoch, self.account?.username == account.username,
                  self.accessToken == token,
                  self.selectedBookID == book else { return }
            guard let selected = selectedBook, !isUsingCachedAuthorization else { return }
            purchaseCommitError = nil
            if caps.eligible(book: selected) {
                purchaseCommitCapabilities = caps
            } else {
                purchaseCommitCapabilities = nil
                purchaseCommitError = "此账本尚未获得服务端采购写入授权；本机草稿不受影响"
            }
        } catch {
            guard self.permissionEpoch == epoch, self.account?.username == account.username, self.accessToken == token, self.selectedBookID == book else { return }
            purchaseCommitCapabilities = nil
            purchaseCommitError = "采购云端写入未启用；本机录入仍可使用"
        }
    }

    /// Call only after the SQLite immutable outbox is durably reserved.
    /// The HTTP request contains the existing account-scoped device ID.
    func commitPurchase(_ proposal: PurchaseCommitProposal)
        async throws -> PurchaseCommitReceipt {
        guard !isPurchaseCommitBusy, !isBusy,
              let account, let book = selectedBook,
              let token = accessToken,
              !isUsingCachedAuthorization,
              account.username.lowercased() == proposal.account.lowercased(),
              book.id == proposal.bookID,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: account)
        else { throw PurchaseAtomicError.scopeChanged }
        isPurchaseCommitBusy = true
        defer { isPurchaseCommitBusy = false }
        // The capability is re-fetched before each actual write, so a stale
        // UI checkbox or a previous server version cannot enable mutation.
        let capabilities = try await api.purchaseCapabilities(
            token: token, bookID: book.id)
        guard capabilities.allows(book: book, proposal: proposal),
              self.accessToken == token,
              self.selectedBookID == book.id,
              self.account?.username == account.username else {
            throw PurchaseAtomicError.unsupported
        }
        let dated = try await v69WorkflowContext(token: token, lookup: false)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == account.username else { throw PurchaseAtomicError.scopeChanged }
        let result = try await api.purchaseCommit(token: token, proposal: proposal, dated: dated)
        guard self.accessToken == token,
              self.selectedBookID == book.id,
              self.account?.username == account.username else {
            throw PurchaseAtomicError.scopeChanged
        }
        return result
    }

    /// Network timeout/unknown state: only this GET may be used for recovery.
    /// No second POST or fresh operation id is automatically generated.
    func findPurchaseCommit(_ proposal: PurchaseCommitProposal)
        async throws -> PurchaseCommitReceipt? {
        guard !isPurchaseCommitBusy,
              let account, let book = selectedBook,
              let token = accessToken, !isUsingCachedAuthorization,
              account.username.lowercased() == proposal.account.lowercased(),
              book.id == proposal.bookID else {
            throw PurchaseAtomicError.scopeChanged
        }
        isPurchaseCommitBusy = true
        defer { isPurchaseCommitBusy = false }
        let dated = try await v69WorkflowContext(token: token, lookup: true)
        guard self.accessToken == token, self.selectedBookID == book.id,
              self.account?.username == account.username else { throw PurchaseAtomicError.scopeChanged }
        let result = try await api.purchaseOperation(token: token, proposal: proposal, dated: dated)
        guard self.accessToken == token,
              self.selectedBookID == book.id,
              self.account?.username == account.username else {
            throw PurchaseAtomicError.scopeChanged
        }
        return result
    }

    private func saveProfile(_ profile: VerifiedProfile) throws {
        let bytes = try JSONEncoder().encode(profile)
        guard let json = String(data: bytes, encoding: .utf8) else {
            throw LocalCacheError.sql("授权资料编码失败")
        }
        try SecureStore.write("verified-profile", value: json)
    }

    private func cachedProfile() -> VerifiedProfile? {
        guard let json = SecureStore.read("verified-profile"),
              let bytes = json.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(VerifiedProfile.self, from: bytes)
    }

    private func restorePreferredBook(for account: Account) {
        let saved = TXLastBookPreference.load(account: account.username)
        if let bookID = TXLastBookPreference.choose(books: books, preferred: saved) {
            activateBook(bookID)
        }
    }

    private func activateBook(_ bookID: String) {
        guard books.contains(where: { $0.id == bookID && $0.isAvailable }), let account else { return }
        TXLastBookPreference.save(bookID, account: account.username)
        localWriteSyncIssue = nil
        clearSessionPermissions()
        if selectedBookID != bookID { workDate = Date() }
        v69ReadRequest = nil
        v69ReadEntry = nil; v69ReadError = nil; v69ReadFresh = false
        selectedBookID = bookID
        snapshot = ReadOnlySnapshot()
        currentCursor = 0
        lastSyncAt = nil
        customerSnapshot = CustomerReadSnapshot()
        customerCursor = 0
        customerSyncedAt = nil
        customerAPIAvailable = false
        customerOvernightCovered = false
        customerError = nil
        purchaseCommitCapabilities = nil
        purchaseCommitError = nil
        settlementCommitCapabilities = nil
        settlementCommitError = nil
        businessCommitCapabilities = nil
        businessCommitError = nil
        weatherOverview = nil
        weatherCheckedAt = nil
        weatherError = nil
        selectedWeatherStoreID = ""
        do {
            if let value = try cache?.load(account: account.username, book: bookID) {
                snapshot = value.snapshot
                currentCursor = value.cursor
                lastSyncAt = value.syncedAt
            }
            if let customer = try cache?.loadCustomer(account: account.username, book: bookID) {
                customerSnapshot = customer.snapshot
                customerCursor = customer.cursor
                customerSyncedAt = customer.syncedAt
                customerOvernightCovered = customer.overnightCovered
            }
            selectedWeatherStoreID = snapshot.weatherLocations.first?.id ?? ""
            if let scope = try? v69ReadScope() {
                do { v69ReadEntry = try TXV69ReadRules.Store.live().load(scope) }
                catch { v69ReadError = "本机日期规则缓存无法核对，请重新在线读取" }
            }
        } catch {
            errorMessage = error.localizedDescription
        }
        refreshLocalWriteStatus()
    }

    func restoreSession() async {
        guard !restoring, sessionVerificationPending, let token = accessToken,
              SecureStore.read("access-token") == token else { return }
        restoring = true
        defer {
            restoring = false; startupLoading = false
            requestLocalWriteSync()
        }
        do {
            let verifiedAccount = try await api.account(token: token)
            let cloudBooks = try await api.books(token: token)
            guard accessToken == token, sessionVerificationPending else { return }
            if let current = account, current.username != verifiedAccount.username {
                reset()
                SecureStore.erase("access-token")
                SecureStore.erase("verified-profile")
                errorMessage = "登录身份已变化，请重新登录"
                return
            }
            try saveProfile(VerifiedProfile(account: verifiedAccount, books: cloudBooks))
            account = verifiedAccount
            books = cloudBooks
            isUsingCachedAuthorization = false
            sessionVerificationPending = false
            startupLoading = false
            errorMessage = nil
            if let selected = selectedBookID,
               cloudBooks.contains(where: { $0.id == selected && $0.isAvailable }) {
                TXLastBookPreference.save(selected, account: verifiedAccount.username)
            } else {
                snapshot = ReadOnlySnapshot()
                currentCursor = 0; lastSyncAt = nil
                customerSnapshot = CustomerReadSnapshot()
                customerCursor = 0; customerSyncedAt = nil
                customerAPIAvailable = false; customerOvernightCovered = false
                selectedBookID = nil
                clearSessionPermissions()
                restorePreferredBook(for: verifiedAccount)
            }
            await refresh()
            await refreshCustomer()
            await refreshAllTestWriteCapabilities()
        } catch let error as CloudAPIError where error.status == 401 || error.status == 403 {
            guard accessToken == token, sessionVerificationPending else { return }
            if let cached = cachedProfile() {
                try? cache?.erase(account: cached.account.username)
            }
            SecureStore.erase("access-token")
            SecureStore.erase("verified-profile")
            reset()
            errorMessage = error.localizedDescription
        } catch {
            guard accessToken == token, sessionVerificationPending else { return }
            if account == nil {
                errorMessage = "云端核验失败：\(error.localizedDescription)"
            } else {
                isUsingCachedAuthorization = true
                errorMessage = "离线，显示上次授权的本机账本；联网后自动核验"
            }
        }
    }

    func refreshSessionIfNeeded() async {
        if sessionVerificationPending { await restoreSession() }
        // A failed startup capability fetch must not strand pending plans
        // or inventory until the user manually enters a page.
        refreshLocalWriteStatus()
        if localPendingCount > 0, !sessionVerificationPending, !isUsingCachedAuthorization,
           !localWriteSyncBusy, !isBusy, !isCustomerBusy, ledgerPermission == nil {
            await refreshAllTestWriteCapabilities()
        }
        requestLocalWriteSync()
    }

    /// The worker belongs to the account-scoped model, not to a page.
    /// Only explicitly saved new drafts are eligible; older drafts do not
    /// become new orders on upgrade. All writes use the existing atomic API.
    func refreshLocalWriteStatus() {
        guard let user = account, let book = selectedBookID else {
            localPendingCount = 0
            return
        }
        do {
            let store = try PurchaseWorkspaceStore()
            let drafts = try store.load(account: user.username, bookID: book)
            // Confirmed is persisted only after exact server receipt/readback.
            // If termination interrupted the subsequent unlink, remove ONLY
            // that matching, already-confirmed CREATE request; no cloud write.
            if !localWriteSyncBusy, !isLedgerV33Busy,
               let pending = try TXLedgerV33Store.load(user.username, book),
               pending.feature == "purchase_pending_v63", pending.localDispatchState == nil,
               pending.body.pending_lines?.allSatisfy({ $0.action == "create" }) == true,
               drafts.contains(where: {
                   $0.confirmsPlanOperation(id: pending.body.operation_id, account: user.username,
                       bookID: book, date: pending.body.date)
               }) {
                try TXLedgerV33Store.clear(pending)
            }
            var count = 0
            for draft in drafts where draft.autoSyncRequested == true && draft.localPlanConfirmed != true {
                if try store.attempt(id: draft.id, account: user.username, bookID: book)?.phase != .confirmed { count += 1 }
            }
            count += try TXBusinessV2Outbox().queued(account: user.username, book: book).count
            count += try TXInventoryLocalSyncStore.dates(account: user.username, book: book).count
            let activeHistory = try TXLedgerV33Store.load(user.username, book)
            if activeHistory?.localDispatchState != nil { count += 1 }
            if let activeHistory, activeHistory.localDispatchState == "rejected", !localWriteSyncBusy {
                localWriteSyncIssue = activeHistory.rejectionDescription
            }
            count += try TXMasterCreationQueue.load(user.username, book).filter {
                $0.body.operation_id != activeHistory?.body.operation_id
            }.count
            if let transfer = try TXSettlementCommitStore().load(account: user.username, book: book),
               transfer.localDispatchState != nil, transfer.phase != .confirmed { count += 1 }
            localPendingCount = count
            if count == 0 && !localWriteSyncBusy { localWriteSyncIssue = nil }
        } catch {
            localWriteSyncIssue = "本机待同步队列读取失败，保留原记录：" + error.localizedDescription
        }
    }

    func requestLocalWriteSync() {
        refreshLocalWriteStatus()
        guard localPendingCount > 0, localWriteWorkerID == nil, !restoring, !sessionVerificationPending,
              !isUsingCachedAuthorization, !isBusy, !isCustomerBusy,
              !isPurchaseCommitBusy, !isBusinessCommitBusy, !isSettlementCommitBusy, !isLedgerV33Busy,
              let user = account, let book = selectedBook, let token = accessToken,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: user) else { return }
        let worker = UUID()
        localWriteWorkerID = worker
        localWriteSyncBusy = true
        Task { @MainActor in
            @MainActor func sameScope() -> Bool {
                self.localWriteWorkerID == worker && self.accessToken == token &&
                self.account?.username == user.username && self.selectedBookID == book.id &&
                !self.isUsingCachedAuthorization
            }
            defer {
                if self.localWriteWorkerID == worker {
                    self.localWriteWorkerID = nil
                    self.localWriteSyncBusy = false
                    self.refreshLocalWriteStatus()
                    self.localWriteSyncRevision += 1
                }
            }
            do {
                let store = try PurchaseWorkspaceStore()
                let businessOutbox = try TXBusinessV2Outbox()
                var visited = Set<String>()
                var visitedBusiness = Set<String>()
                var visitedInventory = Set<String>()
                var visitedHistory = Set<String>()
                var visitedSettlement = Set<String>()
                // Only reuse a complete pull obtained by a successful ordinary
                // purchase in this exact worker scope. Never trust an arbitrary cache.
                var ordinaryPurchaseBaselineVerified = false
                while sameScope() {
                    if let transfer = try TXSettlementCommitStore().load(account: user.username, book: book.id),
                       transfer.localDispatchState != nil, transfer.phase != .confirmed,
                       !visitedSettlement.contains(transfer.proposal.id) {
                        visitedSettlement.insert(transfer.proposal.id)
                        do {
                            try await self.syncLocalSettlement(transfer, token: token)
                        } catch {
                            if sameScope() { self.localWriteSyncIssue = "结算 " + transfer.proposal.date + "：原登记请求已保留，" + error.localizedDescription }
                        }
                        if sameScope() { self.localWriteSyncRevision += 1 }
                        continue
                    }
                    if let history = try TXLedgerV33Store.load(user.username, book.id),
                       history.localDispatchState != nil,
                       !visitedHistory.contains(history.body.operation_id) {
                        visitedHistory.insert(history.body.operation_id)
                        do {
                            try await self.syncLocalHistory(history)
                        } catch {
                            if sameScope() {
                                self.localWriteSyncIssue = (history.localMasterEligible ? "基础资料" : "历史记录 " + history.body.date) +
                                    "：已保存本机，" + error.localizedDescription
                            }
                        }
                        if sameScope() { self.localWriteSyncRevision += 1 }
                        // Do not prepare dependent business while a master
                        // request has an unresolved outcome. Keep all drafts.
                        if history.localMasterEligible, sameScope(),
                           try TXLedgerV33Store.load(user.username, book.id) != nil { break }
                        continue
                    }
                    // Promote one never-sent creation at a time. The existing
                    // transaction lock owns the exact request after promotion.
                    if let next = try TXMasterCreationQueue.load(user.username, book.id).first {
                        guard try TXLedgerV33Store.load(user.username, book.id) == nil else { break }
                        do { try await self.promoteMasterCreation(next, token: token) }
                        catch {
                            if sameScope() { self.localWriteSyncIssue = "基础资料：已保存本机，" + error.localizedDescription }
                            break
                        }
                        if sameScope() { self.localWriteSyncRevision += 1 }
                        continue
                    }
                    let candidates = try store.load(account: user.username, bookID: book.id)
                    guard let draft = candidates.first(where: {
                        $0.autoSyncRequested == true && $0.localPlanConfirmed != true && !visited.contains($0.id)
                    }) else {
                        guard let intent = try businessOutbox.queued(account: user.username, book: book.id)
                            .first(where: { !visitedBusiness.contains($0.scope.id) }) else {
                            guard let date = try TXInventoryLocalSyncStore.dates(account: user.username, book: book.id)
                                .first(where: { !visitedInventory.contains($0) }) else { break }
                            visitedInventory.insert(date)
                            do {
                                try await self.syncLocalInventory(date: date, account: user, book: book, token: token)
                            } catch {
                                if sameScope() { self.localWriteSyncIssue = "库存 " + date + "：已保存本机，" + error.localizedDescription }
                            }
                            if sameScope() { self.localInventorySyncRevision += 1 }
                            continue
                        }
                        visitedBusiness.insert(intent.scope.id)
                        do {
                            try await self.syncQueuedBusiness(intent, outbox: businessOutbox, token: token)
                        } catch {
                            if sameScope() { self.localWriteSyncIssue = "营业 " + intent.scope.date + " " + intent.scope.storeName + "：已保存本机，" + error.localizedDescription }
                        }
                        if sameScope() { self.localWriteSyncRevision += 1 }
                        continue
                    }
                    visited.insert(draft.id)
                    let priorPurchaseAttempt = try store.attempt(id: draft.id, account: user.username, bookID: book.id)
                    if priorPurchaseAttempt?.phase == .confirmed { continue }
                    do {
                        if draft.localPlanOnly == true {
                            try await self.syncLocalPlan(draft, store: store, account: user, book: book, token: token)
                        } else {
                            try await self.syncLocalPurchase(draft, store: store, account: user, book: book, token: token,
                                allowIncrementalPreflight: ordinaryPurchaseBaselineVerified)
                            if sameScope(), priorPurchaseAttempt == nil, draft.lines.allSatisfy({ $0.sourcePlanItemSyncID == nil }),
                               !self.v69DedicatedTestBook, self.cacheAvailable, self.currentCursor > 0 {
                                ordinaryPurchaseBaselineVerified = true
                            }
                        }
                    } catch {
                        if sameScope() { self.localWriteSyncIssue = "采购 " + draft.date + " " + draft.buyerName + "：已保存本机，" + error.localizedDescription }
                    }
                    if sameScope() { self.localWriteSyncRevision += 1 }
                }
            } catch {
                if sameScope() { self.localWriteSyncIssue = error.localizedDescription }
            }
        }
    }

    /// Durable local save independent of any network request. Initial
    /// source revisions are bound only if absent; stale edits remain conflicts.
    func enqueueLocalBusiness(_ draft: TXBusinessV2LocalDraft, scope: TXBusinessV2EditorScope) throws {
        guard scope.permits(account, selectedBook),
              UUID(uuidString: draft.operationID) != nil,
              BusinessDates.parse(scope.date).map(BusinessDates.key) == scope.date,
              BusinessCollectorDraftPolicy.validClock(draft.start),
              BusinessCollectorDraftPolicy.validClock(draft.end), draft.start != draft.end,
              (1...12).contains(draft.collectors.count),
              Set(draft.collectors.map(\.partner)).count == draft.collectors.count,
              draft.collectors.allSatisfy({ line in
                  !line.partner.isEmpty && localEntryPartners.contains(where: { $0.id == line.partner })
              }) else { throw BusinessAtomicError.invalidDraft }
        guard localEntryStores.contains(where: { $0.id == scope.storeID && $0.name == scope.storeName }) else {
            throw BusinessAtomicError.invalidDraft
        }
        let expense = try BusinessCollectorDraftPolicy.cents(draft.expense, label: "日常开销")
        guard (expense == 0 && draft.payer.isEmpty) || localEntryPartners.contains(where: { $0.id == draft.payer }) else {
            throw BusinessAtomicError.invalidDraft
        }
        _ = try BusinessCollectorDraftPolicy.cents(draft.opening, label: "开摊库存")
        _ = try BusinessCollectorDraftPolicy.cents(draft.closing, label: "收摊库存")
        for line in draft.collectors {
            for channel in line.channels {
                _ = try BusinessCollectorDraftPolicy.cents(channel.natural, label: "收款")
                if line.replaceFollowing && !channel.morning.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    _ = try BusinessCollectorDraftPolicy.cents(channel.morning, label: "凌晨收款")
                }
            }
        }
        try TXBillPlanStore.requireNoPlan(scope)
        guard try TXBillV3Outbox().load(scope) == nil,
              !(try BusinessLocalDraftStore.loadChecked(account: scope.account, bookID: scope.book))
                .contains(where: { $0.date == scope.date && $0.storeID == scope.storeID }) else {
            throw BusinessAtomicError.locked
        }
        let outbox = try TXBusinessV2Outbox()
        guard try outbox.load(scope) == nil, try outbox.queued(scope) == nil else { throw BusinessAtomicError.locked }
        try TXBusinessV2DraftStore.save(draft, scope: scope)
        try outbox.enqueue(TXBusinessV2QueuedIntent(scope: scope, draft: draft,
            automaticReferenceRebind: !v69DedicatedTestBook && draft.collectors.allSatisfy { $0.usesAutomaticOvernightReference }))
        localWriteSyncRevision += 1
        requestLocalWriteSync()
    }

    func cancelQueuedBusiness(_ intent: TXBusinessV2QueuedIntent) throws {
        guard !localWriteSyncBusy, intent.scope.permits(account, selectedBook) else { throw BusinessAtomicError.locked }
        try TXBusinessV2Outbox().removeQueued(intent, verified: false)
        refreshLocalWriteStatus()
        localWriteSyncRevision += 1
    }

    private func syncQueuedBusiness(_ intent: TXBusinessV2QueuedIntent, outbox: TXBusinessV2Outbox,
                                    token: String) async throws {
        let scope = intent.scope
        guard businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        if let original = try outbox.load(scope) {
            // Crash/timeout after reservation: only GET, never a new POST.
            try await recoverBusinessV2(original)
        } else {
            // refresh() and refreshCustomer() replay from zero automatically
            // when no committed cache or overnight coverage exists.
            try await freshBusinessV2(scope, token: token, forceFull: false)
            guard let user = account, let book = selectedBook,
                  businessV2Scope(scope, token: token), try outbox.queued(scope) == intent else {
                throw BusinessAtomicError.scope
            }
            var draft = intent.draft
            // Only authoritative master rows can enter a prepared request.
            guard snapshot.testStores.contains(where: { $0.id == scope.storeID && $0.name == scope.storeName }),
                  draft.collectors.allSatisfy({ line in snapshot.testPartners.contains(where: { $0.id == line.partner }) }),
                  draft.payer.isEmpty || snapshot.testPartners.contains(where: { $0.id == draft.payer }) else {
                throw CloudAPIError(status: 409, message: "依赖的位置或合伙人尚未同步，或已变更；本机营业保留")
            }
            let sources = Array(customerSnapshot.events.values)
            for index in draft.collectors.indices {
                let pair = try TXBusinessV2DraftPolicy.sources(sources, date: scope.date, partner: draft.collectors[index].partner)
                if intent.automaticReferenceRebind == true && !v69DedicatedTestBook {
                    guard draft.collectors[index].bindQueuedAutomaticSources(previous: pair.0.revision, following: pair.1.revision)
                    else { throw TXBusinessV2InputConflict.staleMorning }
                } else {
                    _ = draft.collectors[index].bindInitialSources(previous: pair.0.revision, following: pair.1.revision)
                }
            }
            let prepared = try TXBusinessV2DraftPolicy.prepare(draft, scope: scope, account: user, book: book,
                records: Array(snapshot.records.values), events: sources)
            let request = TXBusinessV2Immutable(scope: scope, prepared: prepared)
            try await submitBusinessV2Checked(request, draft: draft, forceFull: false, queuedIntent: intent)
        }
        guard businessV2Scope(scope, token: token) else { throw BusinessAtomicError.scope }
        try outbox.removeQueued(intent, verified: true)
    }

    /// Only the original confirmed-by-user single-transfer registration is
    /// dispatched once. Unknown results use GET; no auto-generated transfer.
    func cancelUnsentSettlement(_ proposal: TXSettlementLocalPreparation) {
        guard !localWriteSyncBusy, !isSettlementCommitBusy,
              account?.username.lowercased() == proposal.account.lowercased(),
              selectedBookID?.lowercased() == proposal.bookID.lowercased() else { return }
        do {
            try TXSettlementCommitStore().removeUnsent(proposal)
            localWriteSyncIssue = nil
            localWriteSyncRevision += 1
            refreshLocalWriteStatus()
        } catch { localWriteSyncIssue = error.localizedDescription }
    }

    private func syncLocalSettlement(_ original: TXSettlementCommitAttempt, token: String) async throws {
        let p = original.proposal
        @MainActor func scoped() -> Bool {
            accessToken == token && account?.username.lowercased() == p.account.lowercased() &&
                selectedBookID?.lowercased() == p.bookID.lowercased() && v34LocalCandidate
        }
        guard scoped(), original.localDispatchState != nil, original.localDispatchValid else {
            throw TXSettlementAtomicError.scope
        }
        let store = try TXSettlementCommitStore()
        var attempt = original
        let receipt: TXSettlementCommitReceipt
        if attempt.localDispatchState == "ready" {
            let before = lastSyncAt
            await refresh()
            guard scoped(), errorMessage == nil, let after = lastSyncAt, before == nil || after > before!,
                  !v33HasPending, TXSettlementCommitReadback.original(p, in: snapshot),
                  let saved = try store.load(account: p.account, book: p.bookID),
                  saved.localDispatchState == "ready", saved.proposal == p else {
                throw TXSettlementAtomicError.stale
            }
            attempt.localDispatchState = "sending"
            attempt.updatedAt = Date()
            try store.save(attempt)
            receipt = try await commitSettlement(p)
        } else if let saved = attempt.receipt {
            receipt = saved
        } else {
            guard let found = try await findSettlementOperation(p) else {
                throw TXSettlementAtomicError.unknown
            }
            receipt = found
        }
        guard scoped(), receipt.matches(p) else { throw TXSettlementAtomicError.invalidReceipt }
        attempt.phase = .accepted
        attempt.receipt = receipt
        attempt.updatedAt = Date()
        try store.save(attempt)
        await refresh()
        guard scoped() else { throw TXSettlementAtomicError.scope }
        if errorMessage == nil, TXSettlementCommitReadback.assessment(p, receipt: receipt, snap: snapshot, cursor: currentCursor) == .waitingForSync {
            await refresh(forceFull: true)
        }
        guard scoped() else { throw TXSettlementAtomicError.scope }
        let assessment = TXSettlementCommitReadback.assessment(p, receipt: receipt, snap: snapshot, cursor: currentCursor)
        guard assessment == .verified else { throw CloudAPIError(status: 0, message: assessment.explanation) }
        attempt.phase = .confirmed
        attempt.localDispatchState = nil
        attempt.updatedAt = Date()
        try store.save(attempt)
    }

    private func syncLocalInventory(date: String, account user: Account, book: CloudBook, token: String) async throws {
        guard accessToken == token, account?.username == user.username, selectedBookID == book.id,
              cachedV33Allows("inventory_auto") else { throw TXSettlementAtomicError.unavailable }
        let scope = [user.username, book.id, date].joined(separator: "|")
        let result: String
        if let pending = try TXLedgerV33Store.load(user.username, book.id) {
            guard pending.feature == "inventory", pending.scope == scope else { throw TXSettlementAtomicError.locked }
            // The automatic worker only queries the original operation.
            result = try await v33Run(pending, recovering: true, automatic: true, queryOnly: true)
        } else {
            let stocks = try TXInventory094DraftStore.load(scope: scope)
            let prices = try TXInventory095PriceStore.load(scope: scope)
            if stocks.isEmpty && prices.isEmpty {
                try TXInventoryLocalSyncStore.set(date: date, account: user.username, book: book.id, pending: false)
                return
            }
            let before = lastSyncAt
            await refresh()
            guard accessToken == token, account?.username == user.username, selectedBookID == book.id,
                  errorMessage == nil, let after = lastSyncAt, before == nil || after > before!
            else { throw TXSettlementAtomicError.stale }
            result = await v33SubmitInventory(date: date, automatic: true, expectedScope: scope, expectedCursor: currentCursor)
        }
        guard result == "服务端提交成功，已同步核对全部变更记录" else {
            throw CloudAPIError(status: 0, message: result)
        }
        guard accessToken == token, account?.username == user.username, selectedBookID == book.id else {
            throw TXSettlementAtomicError.scope
        }
        if try TXInventory094DraftStore.load(scope: scope).isEmpty,
           try TXInventory095PriceStore.load(scope: scope).isEmpty {
            try TXInventoryLocalSyncStore.set(date: date, account: user.username, book: book.id, pending: false)
        } else {
            throw CloudAPIError(status: 409, message: "部分库存草稿仍待核对，未覆盖异常商品")
        }
    }

    /// Local plan creation is a separate intent, never a purchase order.
    /// Keep the original device-owner authentication at the explicit save tap.
    func enqueueLocalPurchasePlan(_ draft: PurchaseWorkspaceDraft) async throws {
        guard let user = account, let book = selectedBook,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: user),
              user.username.lowercased() == draft.account.lowercased(), book.id == draft.bookID,
              UUID(uuidString: draft.id) != nil, BusinessDates.parse(draft.date) != nil,
              (1...30).contains(draft.lines.count),
              draft.lines.allSatisfy({ line in line.sourcePlanItemSyncID == nil &&
                  localEntryFruits.contains(where: { fruit in fruit.id == line.fruitSyncID }) }) else {
            throw TXSettlementAtomicError.scope
        }
        // Validate names as well as identities before recording the intention.
        for line in draft.lines {
            guard localEntryFruits.contains(where: { $0.id == line.fruitSyncID && $0.name == line.fruitName }) else {
                throw TXSettlementAtomicError.stale
            }
        }
        guard draft.buyerSyncID.isEmpty || localEntryPartners.contains(where: {
            $0.id == draft.buyerSyncID && $0.name == draft.buyerName
        }) else { throw TXSettlementAtomicError.stale }
        _ = try PurchaseDraftPolicy.total(draft.lines)
        if !book.name.hasPrefix("iOS_TEST_") {
            try await TXFormalLedgerAccess.confirmFinance(reason: "验证身份后保存采购计划")
        }
        guard account?.username == user.username, selectedBookID == book.id,
              PurchaseWorkspaceDraftPolicy.authorized(book: book, account: account) else {
            throw TXSettlementAtomicError.scope
        }
        let store = try PurchaseWorkspaceStore()
        guard try store.load(account: user.username, bookID: book.id).allSatisfy({ $0.id != draft.id }) else {
            throw TXSettlementAtomicError.locked
        }
        var queued = draft
        queued.localPlanOnly = true
        queued.autoSyncRequested = true
        try store.save(queued, account: user.username, bookID: book.id)
        localWriteSyncRevision += 1
        requestLocalWriteSync()
    }

    private func syncLocalPlan(_ draft: PurchaseWorkspaceDraft, store: PurchaseWorkspaceStore,
                               account user: Account, book: CloudBook, token: String) async throws {
        guard draft.localPlanOnly == true, draft.localPlanConfirmed != true,
              account?.username == user.username, selectedBookID == book.id, accessToken == token else {
            throw TXSettlementAtomicError.scope
        }
        if let pending = try TXLedgerV33Store.load(user.username, book.id) {
            guard pending.feature == "purchase_pending_v63",
                  pending.body.operation_id.lowercased() == draft.id.lowercased(),
                  pending.body.pending_lines?.allSatisfy({ $0.action == "create" }) == true else {
                throw TXSettlementAtomicError.locked
            }
            let result = try await v33Run(pending, recovering: true)
            guard result == "服务端提交成功，已同步核对全部变更记录" else {
                throw CloudAPIError(status: 0, message: result)
            }
            return
        }
        // A reserved intent without its exact request cannot be rebuilt.
        guard draft.localPlanStarted != true else { throw TXSettlementAtomicError.locked }
        let before = lastSyncAt
        await refresh()
        guard account?.username == user.username, selectedBookID == book.id, accessToken == token,
              errorMessage == nil, let after = lastSyncAt, before == nil || after > before!,
              try store.load(account: user.username, bookID: book.id).first(where: { $0.id == draft.id }) == draft
        else { throw TXSettlementAtomicError.stale }
        let result = await v63SavePurchasePlan(draft, expectedCursor: currentCursor, queuedLocalPlan: true)
        guard result == "服务端提交成功，已同步核对全部变更记录" else {
            throw CloudAPIError(status: 0, message: result)
        }
    }

    private func syncLocalPurchase(_ draft: PurchaseWorkspaceDraft, store: PurchaseWorkspaceStore,
                                   account user: Account, book: CloudBook, token: String,
                                   allowIncrementalPreflight: Bool = false) async throws {
        @MainActor func requireScope() throws {
            guard accessToken == token, account?.username == user.username,
                  selectedBookID == book.id, !isUsingCachedAuthorization else { throw PurchaseAtomicError.scopeChanged }
        }
        try requireScope()
        guard draft.localPlanOnly != true else { throw PurchaseAtomicError.staleDraft }
        let existing = try store.attempt(id: draft.id, account: user.username, bookID: book.id)
        var attempt: PurchaseCommitAttempt
        let receipt: PurchaseCommitReceipt
        if let existing {
            if existing.phase == .confirmed { return }
            attempt = existing
            // Unknown outcome: only GET the original operation. No new POST.
            if let saved = existing.receipt { receipt = saved }
            else {
                guard let found = try await findPurchaseCommit(existing.proposal) else {
                    throw CloudAPIError(status: 0, message: "原采购提交结果尚未确认，请核对原操作")
                }
                receipt = found
            }
        } else {
            let before = lastSyncAt
            let ordinary = draft.lines.allSatisfy { $0.sourcePlanItemSyncID == nil } && !v69DedicatedTestBook
            let incremental = ordinary && allowIncrementalPreflight && cacheAvailable && currentCursor > 0 && before != nil
            await refresh(forceFull: !incremental, backgroundPurchase: ordinary)
            try requireScope()
            guard errorMessage == nil, let after = lastSyncAt, before == nil || after > before! else { throw PurchaseAtomicError.scopeChanged }
            guard snapshot.testPartners.contains(where: { $0.id == draft.buyerSyncID && $0.name == draft.buyerName }),
                  draft.lines.allSatisfy({ line in snapshot.testFruits.contains(where: {
                      $0.id == line.fruitSyncID && $0.name == line.fruitName
                  }) }) else {
                throw CloudAPIError(status: 409, message: "依赖的商品或采购人尚未同步，或已变更；本机采购保留")
            }
            let verifiedCursor = currentCursor
            let verifiedRevision = ledgerContentRevision
            let events = Array(snapshot.records.values)
            let review = PurchaseCloudReconcilePolicy.inspect(draft, events: events)
            let additional = review.status == .potentialDuplicate &&
                PurchasePlanCompletionPolicy.pendingSources(draft, events: events)
            guard review.status == .absentFromLatestCloud || additional ||
                  PurchaseCloudReconcilePolicy.allowsAdditionalOrder(draft, events: events) else {
                throw CloudAPIError(status: 409, message: review.message)
            }
            await refreshPurchaseCommitCapabilities(preservePresentation: ordinary)
            try requireScope()
            guard let caps = purchaseCommitCapabilities, caps.eligible(book: book),
                  currentCursor == verifiedCursor, ledgerContentRevision == verifiedRevision,
                  try store.load(account: user.username, bookID: book.id).first(where: { $0.id == draft.id }) == draft,
                  try store.attempt(id: draft.id, account: user.username, bookID: book.id) == nil else { throw PurchaseAtomicError.staleDraft }
            let proposal = try PurchaseCommitPlanningPolicy.prepare(draft, account: user, book: book, records: events, capabilities: caps)
            guard caps.allows(book: book, proposal: proposal) else { throw PurchaseAtomicError.unsupported }
            if proposal.operation == "create_purchase" {
                // The existing workspace remains the ONLY durable dispatcher.
                // A second worker cannot treat a previously reserved attempt
                // as a new submission, even if the draft is unchanged.
                attempt = try store.reserveFresh(proposal, draft: draft, account: user.username, bookID: book.id)
            } else {
                attempt = try store.reserve(proposal, account: user.username, bookID: book.id)
            }
            guard attempt.phase == .prepared else { throw PurchaseAtomicError.blockedByAttempt }
            do { receipt = try await commitPurchase(proposal) }
            catch {
                attempt.phase = .unknown; attempt.updatedAt = Date()
                try? store.updateAttempt(attempt, account: user.username, bookID: book.id)
                throw error
            }
        }
        attempt.phase = .accepted; attempt.receipt = receipt; attempt.updatedAt = Date()
        try store.updateAttempt(attempt, account: user.username, bookID: book.id)
        try requireScope()
        let ordinaryReadback = attempt.proposal.operation == "create_purchase" && !v69DedicatedTestBook
        await refresh(backgroundPurchase: ordinaryReadback)
        try requireScope()
        if errorMessage == nil, ((ordinaryReadback && currentCursor < receipt.syncCursor) || !PurchaseAtomicReadbackPolicy.confirmed(attempt.proposal, receipt: receipt,
            records: Array(snapshot.records.values))) {
            await refresh(forceFull: true, backgroundPurchase: ordinaryReadback)
            try requireScope()
        }
        guard errorMessage == nil, (!ordinaryReadback || currentCursor >= receipt.syncCursor), PurchaseAtomicReadbackPolicy.confirmed(attempt.proposal, receipt: receipt,
            records: Array(snapshot.records.values)) else {
            throw CloudAPIError(status: 0, message: "原采购回执已保存，云端明细等待核对")
        }
        attempt.phase = .confirmed; attempt.updatedAt = Date()
        try store.updateAttempt(attempt, account: user.username, bookID: book.id)
    }

    func signIn(username: String, password: String) async {
        guard !isBusy, !restoring else { return }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        do {
            let (token, verifiedAccount) = try await api.signIn(username: username, password: password)
            let cloudBooks = try await api.books(token: token)
            let profile = VerifiedProfile(account: verifiedAccount, books: cloudBooks)
            try saveProfile(profile)
            try SecureStore.write("access-token", value: token)
            reset()
            account = verifiedAccount
            books = cloudBooks
            accessToken = token
            restorePreferredBook(for: verifiedAccount)
            Task {
                await self.refresh()
                await self.refreshCustomer()
                await self.refreshAllTestWriteCapabilities()
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    func selectBook(_ bookID: String) {
        guard !inlineLedgerEditing else { return }
        guard !localWriteSyncBusy, !isBusy, !isCustomerBusy, books.contains(where: { $0.id == bookID && $0.isAvailable }), selectedBookID != bookID else { return }
        errorMessage = nil
        activateBook(bookID)
        // If an earlier refresh is in progress the user may press refresh
        // again after it finishes; stale-book requests never update the cache.
        Task {
                await self.refresh()
                await self.refreshCustomer()
                await self.refreshAllTestWriteCapabilities()
            }
    }

    func refresh(forceFull: Bool = false, backgroundPurchase: Bool = false) async {
        if sessionVerificationPending {
            await restoreSession()
            return
        }
        guard !isBusy, let token = accessToken,
              let book = selectedBookID, let username = account?.username else { return }
        isBusy = true
        purchaseBackgroundRefresh = backgroundPurchase
        errorMessage = nil
        defer { purchaseBackgroundRefresh = false; isBusy = false }
        do {
            // Use last successfully COMMITTED cursor. The initial download
            // or explicit recheck starts at zero, but never clears existing
            // cache until every page has passed validation.
            let replace = forceFull || lastSyncAt == nil
            var candidate = replace ? ReadOnlySnapshot() : snapshot
            var nextCursor: Int64 = replace ? 0 : currentCursor
            var changes: [SyncEvent] = []
            var complete = false
            for _ in 0..<2000 {
                let page = try await api.pull(token: token, bookID: book, since: nextCursor)
                guard page.nextCursor >= nextCursor,
                      !(page.hasMore && page.nextCursor == nextCursor),
                      page.events.allSatisfy({ !$0.tableName.isEmpty && !$0.syncId.isEmpty && $0.rowVersion >= 0 }) else {
                    throw LocalCacheError.invalidEvent
                }
                candidate.apply(page.events)
                changes.append(contentsOf: page.events)
                nextCursor = page.nextCursor
                if !page.hasMore { complete = true; break }
            }
            guard complete else {
                throw CloudAPIError(status: 0, message: "记录页数超过安全上限，未修改本地缓存")
            }
            // An async logout, account switch or book switch invalidates this
            // response: never commit a former user's or book's records.
            guard self.accessToken == token,
                  self.account?.username == username,
                  self.selectedBookID == book else { return }
            let updated = Date()
            if let cache {
                try cache.commit(account: username, book: book, events: changes,
                                 cursor: nextCursor, replace: replace, at: updated)
            } else {
                errorMessage = "本地存储不可用，本次数据仅显示在内存中"
            }
            let contentChanged = TXInventoryRefreshPolicy.contentChanged(replace: replace,
                eventCount: changes.count, priorCursor: currentCursor, nextCursor: nextCursor)
            snapshot = candidate
            if contentChanged { ledgerContentRevision &+= 1 }
            if !snapshot.weatherLocations.contains(where: { $0.id == selectedWeatherStoreID }) {
                selectedWeatherStoreID = snapshot.weatherLocations.first?.id ?? ""
                weatherOverview = nil
                weatherCheckedAt = nil
            }
            currentCursor = nextCursor
            lastSyncAt = updated
            isUsingCachedAuthorization = false
            v69ReadFresh = false
            if v69DedicatedTestBook { Task { await self.refreshV69ReadRules() } }
            if !backgroundPurchase { Task { await self.refreshWeather() } }
        } catch {
            // Never advance in-memory cursor or replace the prior snapshot on
            // partial download, invalid event, failed SQL transaction or 401.
            errorMessage = error.localizedDescription
        }
    }

    func signOut() {
        WeatherNotificationScheduler.clear()
        let username = account?.username
        SecureStore.erase("access-token")
        SecureStore.erase("verified-profile")
        reset()
        if let username {
            do { try cache?.erase(account: username) }
            catch { errorMessage = error.localizedDescription }
            do { try TXV69ReadRules.Store.live().erase(account: username) }
            catch { errorMessage = error.localizedDescription }
        }
    }

    private func reset() {
        sessionVerificationPending = false
        startupLoading = false
        localWriteWorkerID = nil
        localWriteSyncBusy = false
        localWriteSyncIssue = nil
        localPendingCount = 0
        clearSessionPermissions()
        purchaseCommitError = nil
        inlinePurchaseEditing = false
        inlineBusinessEditing = false
        workDate = Date()
        v69ReadRequest = nil; v69ReadEntry = nil; v69ReadError = nil; v69ReadFresh = false
        account = nil
        books = []
        selectedBookID = nil
        accessToken = nil
        snapshot = ReadOnlySnapshot()
        currentCursor = 0
        lastSyncAt = nil
        isUsingCachedAuthorization = false
        errorMessage = nil
        customerSnapshot = CustomerReadSnapshot()
        customerCursor = 0
        customerSyncedAt = nil
        customerError = nil
        customerAPIAvailable = false
        customerOvernightCovered = false
        isCustomerBusy = false
        businessCommitCapabilities = nil
        businessCommitError = nil
        isBusinessCommitBusy = false
        settlementCommitCapabilities = nil
        settlementCommitError = nil
        isSettlementCommitBusy = false
        weatherOverview = nil
        selectedWeatherStoreID = ""
        weatherCheckedAt = nil
        weatherError = nil
        weatherBusy = false
    }

    /// Independent customer cursor and database transaction. A 404 or
    /// missing feature never pretends that the source is synchronized.
    func refreshCustomer(forceFull: Bool = false) async {
        guard !sessionVerificationPending, !isCustomerBusy, let token = accessToken,
              let book = selectedBookID, let username = account?.username else { return }
        isCustomerBusy = true
        customerError = nil
        defer { isCustomerBusy = false }
        do {
            let caps = try await api.customerCapabilities(token: token, bookID: book)
            let supportsOvernight = caps.offers("overnight_rollover")
            // The old filtered cursor skipped historical OVERNIGHT/NATURAL events.
            // Only a complete replay with the flag enabled proves coverage.
            let replace = forceFull || customerSyncedAt == nil ||
                (supportsOvernight && !customerOvernightCovered)
            var candidate = replace ? CustomerReadSnapshot() : customerSnapshot
            var cursor = replace ? Int64(0) : customerCursor
            var updates: [CustomerChangeEvent] = []
            var completed = false

            for _ in 0..<1500 {
                let page = try await api.customerChanges(token: token, bookID: book,
                                                          since: cursor, capabilities: caps)
                guard page.nextCursor >= cursor,
                      !(page.hasMore && page.nextCursor == cursor),
                      page.changes.allSatisfy({
                          !$0.kind.isEmpty && !$0.key.isEmpty && $0.revision >= 0
                      }) else {
                    throw CloudAPIError(status: 0, message: "客户事件游标或记录无效；原缓存已保留")
                }
                candidate.apply(page.changes)
                updates.append(contentsOf: page.changes)
                cursor = page.nextCursor
                if !page.hasMore { completed = true; break }
            }
            guard completed else {
                throw CloudAPIError(status: 0, message: "客户数据超过安全分页上限；原缓存已保留")
            }
            guard self.accessToken == token,
                  self.selectedBookID == book,
                  self.account?.username == username else { return }

            let finishedAt = Date()
            guard let cache else {
                throw CloudAPIError(status: 0, message: "本机存储不可用，客户游标没有更新")
            }
            try cache.commitCustomer(account: username, book: book,
                                     events: updates, cursor: cursor,
                                     replace: replace, at: finishedAt,
                                     overnightCovered: supportsOvernight)
            customerSnapshot = candidate
            customerCursor = cursor
            customerSyncedAt = finishedAt
            customerAPIAvailable = true
            customerOvernightCovered = supportsOvernight
        } catch {
            customerError = error.localizedDescription
        }
    }
}


extension LedgerViewModel {
    var v34LocalCandidate: Bool {
        TXFormalLedgerAccess.localCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization)
    }
    var settlementCloudBookAllowed: Bool {
        v34LocalCandidate && settlementCommitCapabilities?.allows(book: selectedBook) == true
    }
    private var v33Authorized: Bool { v34LocalCandidate }
    var v33HasPending: Bool {
        guard let name = account?.username, let book = selectedBookID else { return false }
        do {
            if try TXLedgerV33Store.load(name, book) != nil { return true }
            return try !TXMasterCreationQueue.load(name, book).isEmpty
        } catch { return true }
    }
    func cachedV33Allows(_ feature: String) -> Bool {
        guard v33Authorized, accessToken != nil, selectedBookID != nil,
              let cap = ledgerPermission else { return false }
        return cap.allows(feature, book: selectedBook)
    }
    func v33Capability(_ feature: String) async -> Bool { cachedV33Allows(feature) }

    var v69DedicatedTestBook: Bool {
        selectedBook?.name.hasPrefix("iOS_TEST_V69_") == true
    }
    private func v69ReadScope() throws -> TXDatedRulesV69.Scope {
        guard v69DedicatedTestBook, selectedBook?.role.uppercased() == "OWNER",
              selectedBook?.isAvailable == true, let name = account?.username,
              let book = selectedBookID, UUID(uuidString: book) != nil else { throw TXDatedRulesError.scope }
        return .init(book_id: book, account: name, device_id: try CloudAPI.scopedDeviceID(name))
    }
    var v69ReadableEntry: TXV69ReadRules.Entry? {
        guard let scope = try? v69ReadScope(), let entry = v69ReadEntry,
              entry.valid(scope: scope), lastSyncAt != nil,
              TXV69ReadRules.matchesPeople(entry.source.people, snapshot: snapshot) else { return nil }
        return entry
    }
    var v69ReadSchedule: TXDatedRulesV69.Schedule? { v69ReadableEntry?.source.schedule }
    var v69ReadVerified: Bool {
        guard v69ReadFresh, !isUsingCachedAuthorization, !sessionVerificationPending, errorMessage == nil,
              let entry = v69ReadableEntry, entry.observedCursor == currentCursor else { return false }
        return true
    }
    private func cacheV69ReadSource(_ source: TXDatedRulesV69.Source, scope: TXDatedRulesV69.Scope,
                                   cursor: Int64) throws {
        guard try v69ReadScope() == scope, currentCursor == cursor,
              TXV69ReadRules.matchesPeople(source.people, snapshot: snapshot) else { throw TXDatedRulesError.invalid }
        let entry = TXV69ReadRules.Entry(scope: scope, source: source, fetchedAt: Date(), observedCursor: cursor)
        if let prior = v69ReadEntry, !entry.canReplace(prior) { throw TXDatedRulesError.invalid }
        try TXV69ReadRules.Store.live().save(entry)
        v69ReadEntry = entry; v69ReadError = nil; v69ReadFresh = true
    }
    func refreshV69ReadRules() async {
        guard v69ReadRequest == nil, !isUsingCachedAuthorization, !sessionVerificationPending,
              let scope = try? v69ReadScope(), let token = accessToken, lastSyncAt != nil else { return }
        let request = UUID(), cursor = currentCursor
        v69ReadRequest = request
        v69ReadFresh = false
        defer { if v69ReadRequest == request { v69ReadRequest = nil } }
        do {
            // A pending rule change makes even a previously cached head uncertain.
            guard try TXDatedRulesV69Store.load(scope) == nil else { throw TXDatedRulesError.pending }
            let source = try await api.datedRuleSourceV69(token: token, scope: scope)
            guard v69ReadRequest == request, token == accessToken, try v69ReadScope() == scope,
                  cursor == currentCursor, !Task.isCancelled,
                  try TXDatedRulesV69Store.load(scope) == nil else { return }
            try cacheV69ReadSource(source, scope: scope, cursor: cursor)
        } catch {
            guard v69ReadRequest == request, token == accessToken, (try? v69ReadScope()) == scope else { return }
            // Authorization or semantic failure must not present the old head
            // as current. Network failures may keep explicitly labelled cache.
            if let e = error as? CloudAPIError, [401, 403, 404, 409, 422].contains(e.status) {
                v69ReadEntry = nil
                // Drop only the presentation cache, never an immutable request.
                try? TXV69ReadRules.Store.live().erase(account: scope.account)
            }
            v69ReadError = error.localizedDescription
            v69ReadFresh = false
        }
    }
    private func v69Scope(_ expectedScope: String) throws -> TXDatedRulesV69.Scope {
        guard v69DedicatedTestBook, selectedBook?.role.uppercased() == "OWNER",
              !isUsingCachedAuthorization, !sessionVerificationPending, accessToken != nil,
              let account = account?.username, let book = selectedBookID, UUID(uuidString: book) != nil,
              expectedScope == account + "|" + book else { throw TXDatedRulesError.scope }
        return .init(book_id: book, account: account, device_id: try CloudAPI.scopedDeviceID(account))
    }
    private func v69WorkflowContext(token: String, lookup: Bool, daily: TXLedgerV33Proposal? = nil,
                                    consent: TXV69DailyPreview? = nil) async throws -> TXV69WorkflowContext? {
        guard v69DedicatedTestBook else { return nil }
        guard let name = account?.username, let book = selectedBookID, token == accessToken else {
            throw TXDatedRulesError.scope
        }
        let key = name + "|" + book
        let scope = try v69Scope(key)
        if lookup { return .init(scope: scope, source: nil) }
        guard try TXDatedRulesV69Store.load(scope) == nil else { throw TXDatedRulesError.pending }
        let source = try await api.datedRuleSourceV69(token: token, scope: scope)
        guard token == accessToken, try v69Scope(key) == scope,
              source.status == "ACTIVE_TEST", source.write_enabled,
              try TXDatedRulesV69Store.load(scope) == nil else { throw TXDatedRulesError.invalid }
        var context = TXV69WorkflowContext(scope: scope, source: source)
        if let daily {
            let preview = try await api.datedDailyPreviewV69(token: token, scope: scope, date: daily.body.date)
            guard token == accessToken, try v69Scope(key) == scope,
                  try TXDatedRulesV69Store.load(scope) == nil, preview.matches(daily, source: source),
                  preview.amounts?.matchesPeople(source.people, snapshot: snapshot) == true,
                  let consent, preview.sameConfirmation(consent) else {
                throw CloudAPIError(status: 409, message: "当前日结预览与营业日期规则不一致，请保留原录入并核对；未提交日结")
            }
            context.dailyPreview = preview
        }
        return context
    }
    // A user-visible online confirmation, not a financial write. The
    // submitted proof must still match this same source/cursor/center.
    func v69PrepareDailyPreview(date: String) async throws -> TXV69DailyPreview {
        guard let token = accessToken, !isBusy, !isLedgerV33Busy, !v33HasPending,
              !localWriteSyncBusy, localPendingCount == 0, errorMessage == nil else {
            throw TXDatedRulesError.pending
        }
        guard let ctx = try await v69WorkflowContext(token: token, lookup: false),
              let source = ctx.source else { throw TXDatedRulesError.scope }
        let scope = ctx.scope
        let key = scope.account + "|" + scope.book_id
        let preview = try await api.datedDailyPreviewV69(token: token, scope: scope, date: date)
        guard token == accessToken, try v69Scope(key) == scope,
              !isBusy, !isLedgerV33Busy, !v33HasPending, !localWriteSyncBusy,
              localPendingCount == 0, errorMessage == nil,
              preview.date == date, preview.expected_cursor == currentCursor,
              try TXDatedRulesV69Store.load(scope) == nil else { throw TXDatedRulesError.pending }
        let proposal = TXLedgerV33Proposal(feature: "daily",
            body: try v33Body(date: date, lines: nil, allocations: preview.allocations),
            stockDrafts: [], priceDrafts: [])
        guard preview.matches(proposal, source: source),
              preview.amounts?.matchesPeople(source.people, snapshot: snapshot) == true,
              source.people.filter(\.enabled).allSatisfy({ person in
                  guard let row = snapshot.records["partner|" + person.sync_id],
                        let id = AndroidNumericIdentity.exact(row.payload["id"]) else { return false }
                  return String(id) == person.partner_id && TXFundDataAdapter.number(row.payload["enabled"]) == 1
                      && !(row.payload["name"]?.text ?? "").isEmpty
              }) else { throw TXDatedRulesError.invalid }
        return preview
    }
    func v69RuleSource(expectedScope: String) async throws -> TXDatedRulesV69.Source {
        let scope = try v69Scope(expectedScope)
        guard let token = accessToken else { throw TXDatedRulesError.scope }
        let cursor = currentCursor
        let value = try await api.datedRuleSourceV69(token: token, scope: scope)
        guard token == accessToken, try v69Scope(expectedScope) == scope else { throw TXDatedRulesError.scope }
        // Editing must still rely on the live source. Cache failure is not
        // a reason to grant access or replace the live edit validation.
        if currentCursor == cursor, (try? TXDatedRulesV69Store.load(scope)) == nil {
            do { try cacheV69ReadSource(value, scope: scope, cursor: cursor) }
            catch { v69ReadFresh = false; v69ReadError = error.localizedDescription }
        }
        return value
    }
    func v69RulePending(expectedScope: String) throws -> TXDatedRulesV69.Pending? {
        try TXDatedRulesV69Store.load(v69Scope(expectedScope))
    }
    // A special disposable ledger may explicitly test activation. Other
    // operational clients must remain on V68 until transport integration.
    func v69RuleSubmit(source: TXDatedRulesV69.Source, date: String, percentages: [String: String],
                       center: String, expectedScope: String) async throws {
        let scope = try v69Scope(expectedScope)
        guard !isBusy, !isLedgerV33Busy, !isCustomerBusy, !localWriteSyncBusy, !v33HasPending,
              localPendingCount == 0, lastSyncAt != nil, errorMessage == nil else { throw TXDatedRulesError.pending }
        let pending = try TXDatedRulesV69.Pending.make(source: source, scope: scope, date: date, percentages: percentages, center: center)
        try TXDatedRulesV69Store.reserve(pending, scope: scope)
        v69ReadFresh = false
        try await v69RuleDispatch(pending, scope: scope, expectedScope: expectedScope, send: true)
    }
    func v69RuleRecover(expectedScope: String, resend: Bool = false) async throws {
        let scope = try v69Scope(expectedScope)
        guard let pending = try TXDatedRulesV69Store.load(scope) else { throw TXDatedRulesError.missing }
        try await v69RuleDispatch(pending, scope: scope, expectedScope: expectedScope, send: resend)
    }
    private func v69RuleDispatch(_ pending: TXDatedRulesV69.Pending, scope: TXDatedRulesV69.Scope,
                                 expectedScope: String, send: Bool) async throws {
        guard !isBusy, !isLedgerV33Busy, !localWriteSyncBusy, !v33HasPending,
              let token = accessToken, try v69Scope(expectedScope) == scope,
              try TXDatedRulesV69Store.load(scope) == pending else { throw TXDatedRulesError.scope }
        isLedgerV33Busy = true
        v69ReadFresh = false
        v69ReadRequest = nil
        defer { isLedgerV33Busy = false }
        if send {
            // Always query first. If absent, only the exact persisted request
            // may be sent on explicit user action; no automatic retry.
            if let found = try await api.datedRuleLookupV69(token: token, pending: pending, scope: scope) {
                guard token == accessToken, try v69Scope(expectedScope) == scope else { throw TXDatedRulesError.scope }
                try TXDatedRulesV69Store.complete(pending, scope: scope, receipt: found)
                Task { await self.refreshV69ReadRules() }
                return
            }
            guard token == accessToken, try v69Scope(expectedScope) == scope else { throw TXDatedRulesError.scope }
            try await api.datedRuleSubmitV69(token: token, pending: pending, scope: scope)
        }
        guard token == accessToken, try v69Scope(expectedScope) == scope else { throw TXDatedRulesError.scope }
        guard let found = try await api.datedRuleLookupV69(token: token, pending: pending, scope: scope)
        else { throw TXDatedRulesError.missing }
        guard token == accessToken, try v69Scope(expectedScope) == scope else { throw TXDatedRulesError.scope }
        try TXDatedRulesV69Store.complete(pending, scope: scope, receipt: found)
        Task { await self.refreshV69ReadRules() }
    }
    func cachedPurchaseFinanceV64(_ feature: String) -> Bool {
        guard cachedV33Allows(feature), let cap = ledgerPermission else { return false }
        return cap.allowsPurchaseFinanceV64(feature, book: selectedBook)
    }

    private func checkedPurchaseFinancePreviewV64(date: String, orderID: String,
        feature: String, expectedScope: String) async throws -> TXPurchaseFinanceV64Preview {
        guard cachedPurchaseFinanceV64(feature), !isUsingCachedAuthorization,
              !isBusy, !isLedgerV33Busy, !v33HasPending, errorMessage == nil,
              lastSyncAt != nil, let token = accessToken, let book = selectedBookID,
              expectedScope == (account?.username ?? "") + "|" + book,
              let original = snapshot.records["purchase_order|" + orderID],
              original.payload["date"]?.text == date else { throw TXSettlementAtomicError.scope }
        let cursor = currentCursor
        let result = try await api.purchaseFinancePreviewV64(token: token, bookID: book,
            date: date, orderID: orderID, feature: feature)
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              cachedPurchaseFinanceV64(feature), !isUsingCachedAuthorization, errorMessage == nil,
              !isBusy, !isLedgerV33Busy, !v33HasPending, !Task.isCancelled,
              cursor == currentCursor, snapshot.records["purchase_order|" + orderID]?.rowVersion == original.rowVersion,
              result.finance_proof.matches(snapshot, date: date) else { throw TXSettlementAtomicError.stale }
        return result
    }

    private func purchaseProposalV64(_ body: TXLedgerV33Body, feature: String,
                                    expectedScope: String) async throws -> TXLedgerV33Proposal {
        let legacy = TXLedgerV33Proposal(feature: feature, body: body, stockDrafts: [], priceDrafts: [])
        guard cachedPurchaseFinanceV64(feature) else { return legacy }
        guard try TXInventory094DraftStore.load(scope: expectedScope).isEmpty,
              try TXInventory095PriceStore.load(scope: expectedScope).isEmpty else {
            throw TXSettlementAtomicError.locked
        }
        let orderID = body.purchase_plan_edit?.order_sync_id ?? body.purchase_plan_delete?.order_sync_id ??
            body.purchase_history?.order_sync_id ?? body.purchase_items?.order_sync_id
        guard let orderID, let order = snapshot.records["purchase_order|" + orderID],
              let original = TXFundDataAdapter.number(order.payload["total_cost"]),
              let oldTotal = TXPurchaseHistoryLine.decimal(String(original), places: 2)
        else { throw TXSettlementAtomicError.stale }
        var invalidates = false
        if let edit = body.purchase_plan_edit {
            invalidates = edit.total != oldTotal
        } else if body.purchase_plan_delete != nil {
            invalidates = true
        } else if let history = body.purchase_history {
            guard let buyer = snapshot.records["partner|" + history.buyer_sync_id],
                  let buyerID = AndroidNumericIdentity.exact(buyer.payload["id"]),
                  let oldBuyer = AndroidNumericIdentity.exact(order.payload["buyer_id"]) else { throw TXSettlementAtomicError.stale }
            invalidates = history.action == "delete" || history.total != oldTotal || buyerID != oldBuyer
        } else if let items = body.purchase_items {
            invalidates = items.total != oldTotal
        } else { throw TXSettlementAtomicError.scope }
        let preview = try await checkedPurchaseFinancePreviewV64(date: body.date, orderID: orderID,
            feature: feature, expectedScope: expectedScope)
        guard body.expected_cursor == currentCursor else { throw TXSettlementAtomicError.stale }
        if let edit = body.purchase_plan_edit {
            guard let source = preview.purchase_plan_edit, source.versions == edit.versions,
                  edit.matches(snapshot) else { throw TXSettlementAtomicError.stale }
        }
        if let target = body.purchase_plan_delete {
            guard preview.purchase_plan_delete == target, target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
        }
        if let items = body.purchase_items {
            guard items.matches(snapshot, date: body.date) else { throw TXSettlementAtomicError.stale }
        }
        var next = body
        next.finance_proof = preview.finance_proof
        let proposal = TXLedgerV33Proposal(feature: feature, body: next, stockDrafts: [], priceDrafts: [],
            financeInvalidates: invalidates)
        guard proposal.matchesFeature else { throw TXSettlementAtomicError.scope }
        return proposal
    }
    var formalMasterCreationReason: String? {
        v33Authorized ? ledgerPermission?.formal_master_creation_reason_v63 : nil
    }

    func v63SavePurchasePlan(_ draft: PurchaseWorkspaceDraft, expectedCursor: Int64,
                             queuedLocalPlan: Bool = false) async -> String {
        do {
            guard cachedV33Allows("purchase_pending_v63"), currentCursor == expectedCursor,
                  !isBusy, !isLedgerV33Busy, !v33HasPending, errorMessage == nil,
                  account?.username.lowercased() == draft.account.lowercased(), selectedBookID == draft.bookID,
                  draft.lines.allSatisfy({ $0.sourcePlanItemSyncID == nil }) else { throw TXSettlementAtomicError.stale }
            _ = try PurchaseDraftPolicy.total(draft.lines)
            let existing = snapshot.records.values.filter { $0.tableName == "purchase_plan" && $0.payload["plan_date"]?.text == draft.date }
            let buyer = snapshot.records["partner|" + draft.buyerSyncID]
            guard existing.count <= 1, draft.buyerSyncID.isEmpty ||
                  buyer?.payload["name"]?.text == draft.buyerName else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: draft.date, lines: nil, allocations: nil,
                operationID: queuedLocalPlan ? draft.id.lowercased() : nil)
            body.plan_sync_id = existing.first?.syncId
            body.plan_version = existing.first?.rowVersion ?? 0
            body.pending_lines = try draft.lines.map { line in
                guard let fruit = snapshot.records["fruit|" + line.fruitSyncID],
                      fruit.payload["name"]?.text == line.fruitName else { throw TXSettlementAtomicError.stale }
                return TXPendingPlanLineV63(action: "create", fruit_sync_id: fruit.syncId, fruit_version: fruit.rowVersion,
                    buyer_sync_id: buyer?.syncId, buyer_version: buyer?.rowVersion ?? 0,
                    quantity: NSDecimalNumber(decimal: try PurchaseDraftPolicy.quantity(line.quantity)).stringValue,
                    unit: line.unit, unit_weight_jin: NSDecimalNumber(decimal: try PurchaseDraftPolicy.unitWeight(line.unitWeightJin)).stringValue,
                    estimated_amount: PurchaseDraftPolicy.display(try PurchaseDraftPolicy.subtotal(line)), remark: draft.remark)
            }
            return try await v33Run(.init(feature: "purchase_pending_v63", body: body, stockDrafts: [], priceDrafts: []),
                recovering: false, queuedLocalPlan: queuedLocalPlan ? draft : nil)
        } catch { return error.localizedDescription }
    }
    func v63EditPendingPlan(_ source: TXPendingPlanEditSourceV63, line: TXPendingPlanLineV63) async -> String {
        do {
            guard source.scope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  source.cursor == currentCursor, !isBusy, !isLedgerV33Busy, !v33HasPending, errorMessage == nil,
                  cachedV33Allows("purchase_pending_v63"), line.valid, ["edit","delete"].contains(line.action),
                  line.item_sync_id == source.line.item_sync_id, line.item_version == source.line.item_version,
                  line.collaboration_sync_id == source.line.collaboration_sync_id,
                  line.collaboration_version == source.line.collaboration_version,
                  line.action != "delete" || cachedV33Allows("purchase_pending_delete_v63") else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: source.date, lines: nil, allocations: nil)
            body.plan_sync_id = source.planID
            body.plan_version = source.planVersion
            body.pending_lines = [line]
            return try await saveHistoryOrSubmit(.init(feature: "purchase_pending_v63", body: body, stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }
    /// nil means no verified eligibility. Never assume writable after a failed V60 preflight.
    func v60UnifiedEligibility(date: String, recordID: String, version: Int64) async -> Bool? {
        guard v33Authorized, !isUsingCachedAuthorization, let name = account?.username,
              let book = selectedBookID, let token = accessToken, lastSyncAt != nil,
              snapshot.records["store_daily_record|" + recordID]?.rowVersion == version else { return nil }
        guard let cap = ledgerPermission,
              cap.allows("business_unified_v59", book: selectedBook),
              self.account?.username == name, selectedBookID == book, accessToken == token,
              v33Authorized else { return nil }
        if cap.business_unified_v60_scoped != true {
            // V59 retains its original whole-book no-customer-history gate.
            return true
        }
        let epoch = permissionEpoch, ledgerCursor = currentCursor, sourceCursor = customerCursor
        let key = [date, recordID, String(version), String(ledgerCursor), String(sourceCursor)].joined(separator: "|")
        if let result = recordEligibility[key] { return result }
        guard let result = try? await api.v60UnifiedEligibility(token: token, bookID: book,
                date: date, recordID: recordID, version: version),
              !Task.isCancelled, self.account?.username == name, selectedBookID == book,
              accessToken == token, v33Authorized, !isUsingCachedAuthorization,
              result.record_sync_id == recordID, result.row_version == version,
              permissionEpoch == epoch, currentCursor == ledgerCursor, customerCursor == sourceCursor,
              snapshot.records["store_daily_record|" + recordID]?.rowVersion == version else { return nil }
        if recordEligibility.count >= 128 { recordEligibility.removeAll() }
        recordEligibility[key] = result.receipt_editable
        return result.receipt_editable
    }

    private func v33Body(date: String, lines: [TXLedgerV33Line]?,
                         allocations: [TXLedgerV33Allocation]?, operationID: String? = nil) throws -> TXLedgerV33Body {
        guard v33Authorized, lastSyncAt != nil, let name = account?.username,
              let book = selectedBookID, UUID(uuidString: book) != nil,
              BusinessDates.parse(date) != nil else { throw TXSettlementAtomicError.scope }
        return TXLedgerV33Body(protocol_version: 1, book_id: book, account: name,
            operation_id: operationID ?? UUID().uuidString.lowercased(), device_id: try CloudAPI.scopedDeviceID(name),
            date: date, expected_cursor: currentCursor, lines: lines, allocations: allocations)
    }
    func v33SubmitInventory(date: String, automatic: Bool = false, expectedScope: String? = nil, expectedCursor: Int64? = nil) async -> String {
        do {
            guard let name = account?.username, let book = selectedBookID else { throw TXSettlementAtomicError.scope }
            let scope = [name, book, date].joined(separator: "|")
            guard !automatic || (expectedScope == scope && expectedCursor == currentCursor)
            else { throw TXSettlementAtomicError.stale }
            let allStocks = try TXInventory094DraftStore.load(scope: scope)
            let allPrices = try TXInventory095PriceStore.load(scope: scope)
            let report = TXInventory094Policy.evaluate(snapshot, date: date)
            guard !report.hasGlobalIssues else { throw TXSettlementAtomicError.stale }
            // Only exclude explicitly quarantined keys. Stale drafts on otherwise
            // valid keys still fail normal revision validation. Receipt cleanup
            // removes only the exact submitted drafts, not the quarantined ones.
            let stocks = allStocks.filter { !report.quarantines($0) }
            let prices = allPrices.filter { !report.quarantines($0) }
            let lines = try TXLedgerV33Policy.inventory(snapshot: snapshot, date: date, stocks: stocks, prices: prices)
            let p = TXLedgerV33Proposal(feature: "inventory",
                body: try v33Body(date: date, lines: lines, allocations: nil),
                stockDrafts: stocks, priceDrafts: prices)
            return try await v33Run(p, recovering: false, automatic: automatic)
        } catch { return error.localizedDescription }
    }
    private func memberManagementScope(_ expected: String, token: String, book: String) -> Bool {
        expected == (account?.username ?? "") + "|" + (selectedBookID ?? "") &&
        account?.systemRole == "USER" && selectedBookID == book &&
        selectedBook?.role == "OWNER" && !isUsingCachedAuthorization && accessToken == token
    }

    func canManageBookMembersV65(expectedScope: String) async -> Bool {
        guard let token = accessToken, let book = selectedBookID,
              memberManagementScope(expectedScope, token: token, book: book),
              let capability = try? await api.memberManagementCapability(token: token, bookID: book),
              memberManagementScope(expectedScope, token: token, book: book) else { return false }
        return capability.allows(book)
    }

    func manageBookMemberV65(_ change: TXMemberManagementChange, expectedScope: String) async throws {
        guard let token = accessToken, let book = selectedBookID, change.valid,
              memberManagementScope(expectedScope, token: token, book: book) else { throw TXSettlementAtomicError.scope }
        let cap = try await api.memberManagementCapability(token: token, bookID: book)
        guard cap.allows(book), memberManagementScope(expectedScope, token: token, book: book) else { throw TXSettlementAtomicError.scope }
        let before = try await api.bookMembers(token: token, bookID: book)
        guard change.matchesBefore(before), memberManagementScope(expectedScope, token: token, book: book) else {
            throw TXSettlementAtomicError.stale
        }
        // No automatic retry: a lost response may already have changed permissions.
        try await api.manageBookMember(token: token, bookID: book, change: change)
        guard memberManagementScope(expectedScope, token: token, book: book) else { throw TXSettlementAtomicError.scope }
        let after = try await api.bookMembers(token: token, bookID: book)
        guard change.matchesAfter(after), memberManagementScope(expectedScope, token: token, book: book) else {
            throw TXSettlementAtomicError.stale
        }
    }

    func readBookMembers(expectedScope: String) async throws -> [TXBookMember] {
        guard !isUsingCachedAuthorization, let token = accessToken,
              let name = account?.username, let book = selectedBookID,
              expectedScope == name + "|" + book else { throw TXSettlementAtomicError.scope }
        let rows = try await api.bookMembers(token: token, bookID: book)
        guard accessToken == token, account?.username == name, selectedBookID == book,
              !isUsingCachedAuthorization else { throw TXSettlementAtomicError.scope }
        return rows
    }

    func v36SubmitBasic(_ edit: TXBasicEdit, expectedScope: String) async -> String {
        do {
            if edit.isCreation {
                return try await enqueueMasterCreation(edit: edit, partner: nil, expectedScope: expectedScope)
            }
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  edit.valid, errorMessage == nil, !isUsingCachedAuthorization, !isBusy,
                  !isLedgerV33Busy, !v33HasPending else { throw TXSettlementAtomicError.stale }
            let key = edit.table + "|" + edit.sync_id
            let feature = edit.table == "partner" ? "basic_partner" : (edit.isCreation ? "basic_create" : "basic")
            guard cachedV33Allows(feature),
                  edit.table != "store" || edit.enabled == nil || cachedV33Allows("store_status_v62") else { throw TXSettlementAtomicError.scope }
            if edit.isCreation {
                guard snapshot.versions[key] == nil else { throw TXSettlementAtomicError.scope }
            } else {
                guard snapshot.records[key]?.rowVersion == edit.expected_row_version else { throw TXSettlementAtomicError.stale }
            }
            var body = try v33Body(date: BusinessDates.key(Date()), lines: nil, allocations: nil)
            body.basic_edit = edit
            return try await saveHistoryOrSubmit(.init(feature: feature, body: body, stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }
    func v42SubmitManagement(delete: TXManagementDelete? = nil, rules: [TXManagementRule]? = nil,
                             expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  (cachedV33Allows(rules != nil ? "profit_rules" : "basic_delete") ||
                   (rules == nil && delete != nil && delete?.table != "partner" && cachedV33Allows("basic_delete_unused_v62"))),
                  selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, !isBusy, !v33HasPending,
                  (delete != nil) != (rules != nil) else { throw TXSettlementAtomicError.scope }
            var body = try v33Body(date: BusinessDates.key(Date()), lines: nil, allocations: nil)
            if let delete {
                guard delete.valid, snapshot.records[delete.table + "|" + delete.sync_id]?.rowVersion == delete.expected_row_version else {
                    throw TXSettlementAtomicError.stale
                }
                body.basic_delete = delete
            }
            if let rules {
                guard TXManagementRule.valid(rules), rules.allSatisfy({
                    snapshot.records["profit_rule|" + $0.sync_id]?.rowVersion == $0.expected_row_version
                }) else { throw TXSettlementAtomicError.stale }
                body.profit_rules = rules
            }
            return try await v33Run(.init(feature: delete == nil ? "profit_rules" : "basic_delete",
                body: body, stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v63RetirePartner(_ source: TXPartnerExitSourceV63, rules: [TXManagementRuleChange]) async -> String {
        do {
            guard source.scope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  source.cursor == currentCursor, cachedV33Allows("partner_exit_v63"),
                  selectedBook?.role == "OWNER", errorMessage == nil, !isBusy,
                  !isLedgerV33Busy, !v33HasPending,
                  let fresh = TXPartnerExitSourceV63.make(source.id, model: self),
                  fresh.version == source.version, fresh.rules == source.rules,
                  source.valid(rules) else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: BusinessDates.key(Date()), lines: nil, allocations: nil)
            body.partner_sync_id = source.id
            body.partner_version = source.version
            body.rule_set = rules
            return try await v33Run(.init(feature: "rule_set", body: body, stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v42SubmitLifecycle(partner: TXManagementPartnerCreate? = nil, ruleSet: [TXManagementRuleChange]? = nil,
                            expectedScope: String) async -> String {
        do {
            if let partner, ruleSet == nil {
                return try await enqueueMasterCreation(edit: nil, partner: partner, expectedScope: expectedScope)
            }
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  cachedV33Allows(partner != nil ? "partner_create" : "rule_set"),
                  selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, !isBusy, !v33HasPending,
                  (partner != nil) != (ruleSet != nil) else { throw TXSettlementAtomicError.scope }
            var body = try v33Body(date: BusinessDates.key(Date()), lines: nil, allocations: nil)
            if let partner {
                guard partner.valid, snapshot.versions["partner|" + partner.sync_id] == nil else { throw TXSettlementAtomicError.stale }
                body.partner_create = partner
            }
            if let ruleSet {
                // A confirmation-only grant must never admit an edited group.
                if !cachedV33Allows("rule_set_full") {
                    guard cachedV33Allows("rule_center_confirm_v68"),
                          TXProfitRuleReadout.confirmationRows(snapshot) == ruleSet
                    else { throw TXSettlementAtomicError.scope }
                }
                let existing = Set(snapshot.records.values.filter { $0.tableName == "profit_rule" }.map(\.syncId))
                guard TXManagementRuleChange.valid(ruleSet),
                      Set(ruleSet.filter { $0.expected_row_version > 0 }.map(\.id)) == existing,
                      ruleSet.allSatisfy({ rule in
                          let key = "profit_rule|" + rule.id
                          return snapshot.records["partner|" + rule.partner_sync_id] != nil &&
                              (rule.expected_row_version == 0 ? snapshot.versions[key] == nil : snapshot.records[key]?.rowVersion == rule.expected_row_version)
                      }) else { throw TXSettlementAtomicError.stale }
                body.rule_set = ruleSet
            }
            return try await saveHistoryOrSubmit(.init(feature: partner == nil ? "rule_set" : "partner_create",
                body: body, stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v43SubmitPurchaseHistory(_ target: TXPurchaseHistoryTarget, date: String,
                                 expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  cachedV33Allows(target.action == "delete" ? "purchase_history_delete" : "purchase_history"),
                  errorMessage == nil, !isBusy, !v33HasPending,
                  target.valid else { throw TXSettlementAtomicError.scope }
            guard snapshot.records["purchase_order|" + target.order_sync_id]?.rowVersion == target.expected_row_version,
                  snapshot.records["purchase_activity|" + target.activity_sync_id]?.rowVersion == target.activity_row_version,
                  target.lines.allSatisfy({ snapshot.records["purchase_item|" + $0.id]?.rowVersion == $0.expected_row_version })
                  else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.purchase_history = target
            let proposal = try await purchaseProposalV64(body, feature: "purchase_history", expectedScope: expectedScope)
            return try await saveHistoryOrSubmit(proposal)
        } catch { return error.localizedDescription }
    }

    func v61LinkedEditPreview(date: String, recordID: String, expectedScope: String) async throws -> TXBusinessLinkedEditV61Preview {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              v33Authorized, cachedV33Allows("business_linked_edit_v61"), !isUsingCachedAuthorization,
              !isBusy, !isCustomerBusy, !isLedgerV33Busy, !v33HasPending,
              let token = accessToken, let book = selectedBookID,
              await v33Capability("business_linked_edit_v61"), token == accessToken,
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? "")
        else { throw TXSettlementAtomicError.scope }
        // Pull only new events first; refreshCustomer itself performs a full
        // replay when overnight coverage or its committed cursor is missing.
        await refresh()
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              !isUsingCachedAuthorization, errorMessage == nil, !isBusy else { throw TXSettlementAtomicError.stale }
        await refreshCustomer()
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              !isUsingCachedAuthorization, errorMessage == nil, customerError == nil,
              customerOvernightCovered, customerAPIAvailable, customerSyncedAt != nil,
              !isBusy, !isCustomerBusy else { throw TXSettlementAtomicError.stale }
        let preview = try await api.v61LinkedEditPreview(token: token, bookID: book, date: date, recordID: recordID)
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              preview.source.record_sync_id == recordID,
              preview.source.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
        else { throw TXSettlementAtomicError.stale }
        return preview
    }

    func v61SubmitLinkedEdit(_ target: TXBusinessLinkedEditV61Target, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v33Authorized, cachedV33Allows("business_linked_edit_v61"), !isUsingCachedAuthorization,
                  errorMessage == nil, customerError == nil, customerOvernightCovered, customerAPIAvailable,
                  !isBusy, !isCustomerBusy, !v33HasPending, target.valid,
                  target.source.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
            else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_linked_edit_v61 = target
            return try await saveHistoryOrSubmit(.init(feature: "business_linked_edit_v61", body: body,
                stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v59SubmitBusinessUnified(_ target: TXBusinessUnifiedV59Target, date: String,
                                 expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v33Authorized, cachedV33Allows("business_unified_v59"), !isUsingCachedAuthorization,
                  errorMessage == nil, !isBusy, !v33HasPending, target.valid,
                  let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                  row.rowVersion == target.expected_row_version, row.payload["date"]?.text == date
            else { throw TXSettlementAtomicError.scope }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_unified_v59 = target
            return try await saveHistoryOrSubmit(.init(feature: "business_unified_v59", body: body,
                stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v58SubmitBusinessDetails(_ target: TXBusinessDetailsV58Target, date: String,
                                 expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v33Authorized, cachedV33Allows("business_details_v58"), !isUsingCachedAuthorization,
                  errorMessage == nil, !isBusy, !v33HasPending, target.valid,
                  let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                  row.rowVersion == target.expected_row_version, row.payload["date"]?.text == date
            else { throw TXSettlementAtomicError.scope }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_details_v58 = target
            return try await saveHistoryOrSubmit(.init(feature: "business_details_v58", body: body,
                stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v57SubmitBusinessCounts(_ target: TXBusinessCountsV57Target, date: String,
                                 expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v33Authorized, cachedV33Allows("business_counts_v57"), !isUsingCachedAuthorization,
                  errorMessage == nil, !isBusy, !v33HasPending, target.valid,
                  let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                  row.rowVersion == target.expected_row_version, row.payload["date"]?.text == date
            else { throw TXSettlementAtomicError.scope }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_counts_v57 = target
            return try await saveHistoryOrSubmit(.init(feature: "business_counts_v57", body: body,
                stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v44SubmitBusinessHistory(_ target: TXBusinessHistoryTarget, date: String,
                                 expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization),
                  selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, !isBusy, !v33HasPending,
                  target.valid else { throw TXSettlementAtomicError.scope }
            guard snapshot.records["store_daily_record|" + target.record_sync_id]?.rowVersion == target.expected_row_version
                else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_history = target
            return try await saveHistoryOrSubmit(.init(feature: "business_history", body: body,
                stockDrafts: [], priceDrafts: []))
        } catch { return error.localizedDescription }
    }

    func v45RestoreCandidates(date: String, expectedScope: String) async throws -> [TXBusinessRestoreCandidate] {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization),
              selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, lastSyncAt != nil,
              let token = accessToken, let book = selectedBookID,
              await v33Capability("business_restore"),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        let values = try await api.v45RestoreCandidates(token: token, bookID: book, date: date)
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, !isUsingCachedAuthorization, errorMessage == nil else { throw TXSettlementAtomicError.scope }
        return values.filter { item in
            let key = "store_daily_record|" + item.record_sync_id
            return item.target.valid && snapshot.records[key] == nil && snapshot.versions[key] == item.expected_row_version
        }
    }

    func v45SubmitRestore(_ target: TXBusinessRestoreTarget, date: String,
                          expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization),
                  selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, !isBusy, !v33HasPending,
                  target.valid else { throw TXSettlementAtomicError.scope }
            let key = "store_daily_record|" + target.record_sync_id
            guard snapshot.records[key] == nil, snapshot.versions[key] == target.expected_row_version
                else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_restore = target
            return try await v33Run(.init(feature: "business_restore", body: body,
                stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v47PurchasePlanDeletePreview(date: String, orderID: String, expectedScope: String) async throws -> TXPurchasePlanDeleteTarget {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              cachedV33Allows("purchase_plan_delete"), errorMessage == nil, lastSyncAt != nil,
              let token = accessToken, let book = selectedBookID,
              await v33Capability("purchase_plan_delete"),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        let target: TXPurchasePlanDeleteTarget
        if cachedPurchaseFinanceV64("purchase_plan_delete") {
            let preview = try await checkedPurchaseFinancePreviewV64(date: date, orderID: orderID,
                feature: "purchase_plan_delete", expectedScope: expectedScope)
            guard let value = preview.purchase_plan_delete else { throw TXSettlementAtomicError.invalidReceipt }
            target = value
        } else {
            target = try await api.v47PurchasePlanDeletePreview(token: token, bookID: book, date: date, orderID: orderID)
        }
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, !isUsingCachedAuthorization, errorMessage == nil,
              target.order_sync_id == orderID, target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
        return target
    }

    func v47SubmitPurchasePlanDelete(_ target: TXPurchasePlanDeleteTarget, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  cachedV33Allows("purchase_plan_delete"), errorMessage == nil, !isBusy, !v33HasPending,
                  target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.purchase_plan_delete = target
            let proposal = try await purchaseProposalV64(body, feature: "purchase_plan_delete", expectedScope: expectedScope)
            return try await saveHistoryOrSubmit(proposal)
        } catch { return error.localizedDescription }
    }

    func linkedLifecycleFeature(_ base: String) -> String {
        selectedBook?.name.hasPrefix("iOS_TEST_") == true ? base : base + "_v62"
    }

    func v48LinkedDeletePreview(date: String, recordID: String, expectedScope: String) async throws -> TXBusinessLinkedDeleteTarget {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              v34LocalCandidate,
              selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, lastSyncAt != nil,
              !isBusy, !isCustomerBusy, !isLedgerV33Busy, !v33HasPending,
              let token = accessToken, let book = selectedBookID,
              await v33Capability(linkedLifecycleFeature("business_linked_delete")),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        // Pull only new events first; refreshCustomer itself performs a full
        // replay when overnight coverage or its committed cursor is missing.
        await refresh()
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              !isUsingCachedAuthorization, errorMessage == nil, !isBusy else { throw TXSettlementAtomicError.stale }
        await refreshCustomer()
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, !isUsingCachedAuthorization, errorMessage == nil,
              customerError == nil, customerSyncedAt != nil, customerOvernightCovered,
              customerAPIAvailable, !isCustomerBusy, !isBusy else { throw TXSettlementAtomicError.stale }
        let target = try await api.v48LinkedDeletePreview(token: token, bookID: book, date: date, recordID: recordID, formal: selectedBook?.name.hasPrefix("iOS_TEST_") != true)
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, !isUsingCachedAuthorization, errorMessage == nil, customerError == nil,
              target.record_sync_id == recordID,
              target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
              else { throw TXSettlementAtomicError.stale }
        return target
    }

    func v48SubmitLinkedDelete(_ target: TXBusinessLinkedDeleteTarget, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v34LocalCandidate,
                  selectedBook?.role.uppercased() == "OWNER", errorMessage == nil, customerError == nil,
                  customerOvernightCovered, customerAPIAvailable, customerSyncedAt != nil,
                  !isBusy, !isCustomerBusy, !v33HasPending,
                  target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
                  else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_linked_delete = target
            return try await v33Run(.init(feature: linkedLifecycleFeature("business_linked_delete"), body: body,
                stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v50ReentryCandidates(date: String, expectedScope: String) async throws -> [TXBusinessLinkedReentryTarget] {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              v34LocalCandidate,
              selectedBook?.role.uppercased() == "OWNER", !isBusy, !isCustomerBusy,
              !isLedgerV33Busy, !v33HasPending, errorMessage == nil,
              let token = accessToken, let book = selectedBookID,
              await v33Capability(linkedLifecycleFeature("business_linked_reentry")),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        await refresh(forceFull: true)
        await refreshCustomer(forceFull: true)
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, errorMessage == nil, customerError == nil,
              customerSyncedAt != nil, customerOvernightCovered, !isUsingCachedAuthorization,
              !isBusy, !isCustomerBusy else { throw TXSettlementAtomicError.stale }
        let values = try await api.v50ReentryCandidates(token: token, bookID: book, date: date, formal: selectedBook?.name.hasPrefix("iOS_TEST_") != true)
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, errorMessage == nil, customerError == nil else { throw TXSettlementAtomicError.stale }
        return values.filter { $0.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date) }
    }

    func v50SubmitReentry(_ target: TXBusinessLinkedReentryTarget, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v34LocalCandidate,
                  selectedBook?.role.uppercased() == "OWNER", !isBusy, !isCustomerBusy, !v33HasPending,
                  errorMessage == nil, customerError == nil, customerOvernightCovered,
                  target.valid, target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
                  else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_linked_reentry = target
            return try await v33Run(.init(feature: linkedLifecycleFeature("business_linked_reentry"), body: body,
                stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v51PlanEditPreview(date: String, orderID: String, expectedScope: String) async throws -> TXPurchasePlanEditTarget {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              cachedV33Allows("purchase_plan_edit"), errorMessage == nil, lastSyncAt != nil,
              !isBusy, !isLedgerV33Busy, !v33HasPending,
              let token = accessToken, let book = selectedBookID,
              await v33Capability("purchase_plan_edit"),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        let target: TXPurchasePlanEditTarget
        if cachedPurchaseFinanceV64("purchase_plan_edit") {
            let preview = try await checkedPurchaseFinancePreviewV64(date: date, orderID: orderID,
                feature: "purchase_plan_edit", expectedScope: expectedScope)
            guard let value = preview.purchase_plan_edit else { throw TXSettlementAtomicError.invalidReceipt }
            target = value
        } else {
            target = try await api.v51PlanEditPreview(token: token, bookID: book, date: date, orderID: orderID)
        }
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              token == accessToken, !isUsingCachedAuthorization, errorMessage == nil,
              target.order_sync_id == orderID, target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
        return target
    }

    func v51SubmitPlanEdit(_ target: TXPurchasePlanEditTarget, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  cachedV33Allows("purchase_plan_edit"), errorMessage == nil, !isBusy, !v33HasPending,
                  target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.purchase_plan_edit = target
            let proposal = try await purchaseProposalV64(body, feature: "purchase_plan_edit", expectedScope: expectedScope)
            return try await saveHistoryOrSubmit(proposal)
        } catch { return error.localizedDescription }
    }

    func v52SubmitPurchaseItems(_ target: TXPurchaseItemsTarget, date: String, expectedScope: String,
                                 preservingStock: Bool = false) async -> String {
        do {
            let formal = selectedBook?.name.hasPrefix("iOS_TEST_") != true
            let feature = formal ? "purchase_items_v62" : (preservingStock ? "purchase_inventory_items" : "purchase_items")
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  v34LocalCandidate, cachedV33Allows(feature), errorMessage == nil, !isBusy, !v33HasPending,
                  target.matches(snapshot, date: date) else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.purchase_items = target
            if formal || preservingStock {
                guard try TXInventory094DraftStore.load(scope: expectedScope).isEmpty,
                      try TXInventory095PriceStore.load(scope: expectedScope).isEmpty else {
                    return "请先保存或核对本机库存、成本和零售价草稿，再修改采购历史"
                }
            }
            let proposal = try await purchaseProposalV64(body, feature: feature, expectedScope: expectedScope)
            return try await saveHistoryOrSubmit(proposal)
        } catch { return error.localizedDescription }
    }

    func v54MetadataPreview(date: String, recordID: String, expectedScope: String) async throws -> TXBusinessMetadataTarget {
        guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization),
              selectedBook?.role.uppercased() == "OWNER", !isBusy, !isCustomerBusy,
              !isLedgerV33Busy, !v33HasPending, errorMessage == nil,
              let token = accessToken, let book = selectedBookID,
              await v33Capability("business_metadata"),
              expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""), token == accessToken
              else { throw TXSettlementAtomicError.scope }
        await refresh(forceFull: true)
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? "")
              else { throw TXSettlementAtomicError.scope }
        await refreshCustomer(forceFull: true)
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              !isUsingCachedAuthorization, errorMessage == nil, customerError == nil,
              customerSyncedAt != nil, customerOvernightCovered, !isBusy, !isCustomerBusy else { throw TXSettlementAtomicError.stale }
        let target = try await api.v54MetadataPreview(token: token, bookID: book, date: date, recordID: recordID)
        guard token == accessToken, expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
              target.source.record_sync_id == recordID,
              target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
              else { throw TXSettlementAtomicError.stale }
        return target
    }

    func v54SubmitMetadata(_ target: TXBusinessMetadataTarget, date: String, expectedScope: String) async -> String {
        do {
            guard expectedScope == (account?.username ?? "") + "|" + (selectedBookID ?? ""),
                  TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization),
                  selectedBook?.role.uppercased() == "OWNER", !isBusy, !isCustomerBusy, !v33HasPending,
                  errorMessage == nil, customerError == nil, customerOvernightCovered,
                  target.valid, target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: date)
                  else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.business_metadata = target
            return try await v33Run(.init(feature: "business_metadata", body: body,
                stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }

    func v33SubmitDaily(date: String, allocations: [TXLedgerV33Allocation], profitOnly: Bool = false,
                       datedConsent: TXV69DailyPreview? = nil) async -> String {
        do {
            if v69DedicatedTestBook {
                guard !profitOnly, datedConsent != nil, !localWriteSyncBusy, localPendingCount == 0 else {
                    throw TXDatedRulesError.pending
                }
            } else if datedConsent != nil {
                throw TXDatedRulesError.scope
            }
            let p = TXLedgerV33Proposal(feature: profitOnly ? "profit" : "daily",
                body: try v33Body(date: date, lines: nil, allocations: allocations),
                stockDrafts: [], priceDrafts: [])
            return try await v33Run(p, recovering: false, datedConsent: datedConsent)
        } catch { return error.localizedDescription }
    }
    /// Authenticate at the explicit Save action, not in the background.
    /// Keep the exact cursor and row versions; never rebase a history edit.
    private func enqueueLocalHistory(_ proposal: TXLedgerV33Proposal) async throws -> String {
        guard proposal.localHistoryEligible, proposal.matchesFeature,
              proposal.localDispatchState == nil,
              let name = account?.username, let book = selectedBook, let token = accessToken,
              proposal.body.account == name, proposal.body.book_id == book.id,
              v33Authorized, !isBusy, !isLedgerV33Busy, !isSettlementCommitBusy,
              !v33HasPending, currentCursor == proposal.body.expected_cursor else {
            throw TXSettlementAtomicError.stale
        }
        let transfer = try TXSettlementCommitStore().load(account: name, book: book.id)
        guard transfer == nil || transfer?.phase == .confirmed else { throw TXSettlementAtomicError.locked }
        if !book.name.hasPrefix("iOS_TEST_") {
            try await TXFormalLedgerAccess.confirmFinance(reason: proposal.localMasterEligible ? "验证身份后保存基础资料" : "验证身份后保存历史记录修改")
        }
        guard accessToken == token, account?.username == name, selectedBookID == book.id,
              v33Authorized, !isBusy, !isLedgerV33Busy, !isSettlementCommitBusy,
              !v33HasPending, currentCursor == proposal.body.expected_cursor else {
            throw TXSettlementAtomicError.stale
        }
        // A linked manual edit is authenticated locally, but both ledger and
        // customer revisions must still be the ones used in its exact preview.
        if let target = proposal.body.business_linked_edit_v61 {
            guard cachedV33Allows("business_linked_edit_v61"), customerError == nil,
                  customerOvernightCovered, customerAPIAvailable, !isCustomerBusy,
                  target.source.matches(ledger: snapshot, customer: customerSnapshot,
                    cursor: customerCursor, date: proposal.body.date) else { throw TXSettlementAtomicError.stale }
        }
        let latestTransfer = try TXSettlementCommitStore().load(account: name, book: book.id)
        guard latestTransfer == nil || latestTransfer?.phase == .confirmed else { throw TXSettlementAtomicError.locked }
        var queued = proposal
        queued.localDispatchState = "ready"
        try TXLedgerV33Store.save(queued)
        localWriteSyncRevision += 1
        requestLocalWriteSync()
        return TXLedgerV33Proposal.localSavedMessage
    }

    private func saveHistoryOrSubmit(_ proposal: TXLedgerV33Proposal) async throws -> String {
        if proposal.localHistoryEligible { return try await enqueueLocalHistory(proposal) }
        // Finance-proof and other protected operations keep the old path.
        return try await v33Run(proposal, recovering: false)
    }

    // Admission to the local queue is not admission to the server. Retain
    // device-owner confirmation, and require the live capability at dispatch.
    func canQueueMasterCreation(_ feature: String) -> Bool {
        guard ["basic_create", "partner_create"].contains(feature), cachedV33Allows(feature),
              !isUsingCachedAuthorization, let name = account?.username, let book = selectedBookID,
              lastSyncAt != nil, !isSettlementCommitBusy else { return false }
        do {
            let transfer = try TXSettlementCommitStore().load(account: name, book: book)
            guard transfer == nil || transfer?.phase == .confirmed else { return false }
            if let active = try TXLedgerV33Store.load(name, book) {
                guard active.localMasterEligible, active.localDispatchState != nil else { return false }
            }
            return try TXMasterCreationQueue.load(name, book).count < 200
        } catch { return false }
    }

    private func enqueueMasterCreation(edit: TXBasicEdit?, partner: TXManagementPartnerCreate?,
                                       expectedScope: String) async throws -> String {
        let feature = partner == nil ? "basic_create" : "partner_create"
        guard (edit != nil) != (partner != nil), let name = account?.username,
              let book = selectedBook, let token = accessToken,
              expectedScope == name + "|" + book.id, canQueueMasterCreation(feature),
              edit.map({ $0.valid && $0.isCreation }) ?? true,
              partner?.valid ?? true else { throw TXSettlementAtomicError.scope }
        var body = try v33Body(date: BusinessDates.key(Date()), lines: nil, allocations: nil)
        body.basic_edit = edit; body.partner_create = partner
        var intent = TXLedgerV33Proposal(feature: feature, body: body, stockDrafts: [], priceDrafts: [])
        intent.localDispatchState = "ready"
        guard let key = TXMasterCreationQueue.key(intent) else { throw TXSettlementAtomicError.scope }
        if !book.name.hasPrefix("iOS_TEST_") {
            try await TXFormalLedgerAccess.confirmFinance(reason: "验证身份后保存基础资料")
        }
        guard accessToken == token, account?.username == name, selectedBookID == book.id,
              canQueueMasterCreation(feature), snapshot.versions[key] == nil else { throw TXSettlementAtomicError.stale }
        if let active = try TXLedgerV33Store.load(name, book.id) {
            guard active.body.basic_edit?.sync_id != edit?.sync_id || edit == nil,
                  active.body.partner_create?.sync_id != partner?.sync_id || partner == nil else {
                throw TXSettlementAtomicError.locked
            }
        }
        try TXMasterCreationQueue.append(intent)
        localWriteSyncRevision += 1
        requestLocalWriteSync()
        return TXLedgerV33Proposal.localSavedMessage
    }

    private func promoteMasterCreation(_ intent: TXLedgerV33Proposal, token: String) async throws {
        let name = intent.body.account, book = intent.body.book_id
        guard let key = TXMasterCreationQueue.key(intent), accessToken == token,
              account?.username == name, selectedBookID == book,
              !isUsingCachedAuthorization, try TXLedgerV33Store.load(name, book) == nil else {
            throw TXSettlementAtomicError.scope
        }
        let before = lastSyncAt
        await refresh()
        guard accessToken == token, account?.username == name, selectedBookID == book,
              !isUsingCachedAuthorization, errorMessage == nil, let after = lastSyncAt,
              before == nil || after > before!, snapshot.versions[key] == nil,
              try TXLedgerV33Store.load(name, book) == nil,
              let head = try TXMasterCreationQueue.load(name, book).first,
              TXMasterCreationQueue.sameCreation(head, intent) else { throw TXSettlementAtomicError.stale }
        let transfer = try TXSettlementCommitStore().load(account: name, book: book)
        guard transfer == nil || transfer?.phase == .confirmed else { throw TXSettlementAtomicError.locked }
        // Bind the fresh cursor only once, for a never-sent creation intent.
        var body = try v33Body(date: intent.body.date, lines: nil, allocations: nil,
                              operationID: intent.body.operation_id)
        body.basic_edit = intent.body.basic_edit; body.partner_create = intent.body.partner_create
        var active = TXLedgerV33Proposal(feature: intent.feature, body: body, stockDrafts: [], priceDrafts: [])
        active.localDispatchState = "ready"
        guard TXMasterCreationQueue.sameCreation(intent, active) else { throw TXSettlementAtomicError.storage }
        try TXLedgerV33Store.save(active)
        try TXMasterCreationQueue.acknowledgePromotion(active)
    }

    private func syncLocalHistory(_ proposal: TXLedgerV33Proposal) async throws {
        try TXMasterCreationQueue.acknowledgePromotion(proposal)
        let result: String
        switch proposal.localDispatchState {
        case "ready":
            result = try await v33Run(proposal, recovering: false, dispatchLocalHistory: true)
        case "sending":
            result = try await v33Run(proposal, recovering: true, queryOnly: true)
        case "rejected":
            throw CloudAPIError(status: 409, message: proposal.rejectionDescription)
        default: throw TXSettlementAtomicError.scope
        }
        guard result == "服务端提交成功，已同步核对全部变更记录" else {
            throw CloudAPIError(status: 0, message: result)
        }
    }

    // Pending directory values are presentation-only, never inserted into the
    // authoritative ledger snapshot or used as unallocated Android numeric IDs.
    var pendingMasterDirectoryProposals: [TXLedgerV33Proposal] {
        guard let name = account?.username, let book = selectedBookID else { return [] }
        do {
            let waiting = try TXMasterCreationQueue.load(name, book)
            guard let active = try TXLedgerV33Store.load(name, book),
                  active.localDispatchState != nil, active.localMasterEligible else { return waiting }
            return [active] + waiting.filter { $0.body.operation_id != active.body.operation_id }
        } catch { return [] }
    }
    var pendingMasterDirectoryProposal: TXLedgerV33Proposal? { pendingMasterDirectoryProposals.first }

    func canCancelMasterCreation(_ p: TXLedgerV33Proposal) -> Bool {
        guard !localWriteSyncBusy, !isLedgerV33Busy, let name = account?.username, let book = selectedBookID,
              p.body.account == name, p.body.book_id == book else { return false }
        do {
            if let active = try TXLedgerV33Store.load(name, book), active.body.operation_id == p.body.operation_id {
                return canCancelLocalHistory
            }
            return try TXMasterCreationQueue.load(name, book).contains {
                TXMasterCreationQueue.sameCreation($0, p)
            }
        } catch { return false }
    }

    func cancelMasterCreation(_ p: TXLedgerV33Proposal) {
        guard canCancelMasterCreation(p) else { return }
        do {
            if let active = try TXLedgerV33Store.load(p.body.account, p.body.book_id),
               active.body.operation_id == p.body.operation_id {
                cancelLocalHistory()
                return
            }
            try TXMasterCreationQueue.cancelWaiting(p)
            localWriteSyncRevision += 1
            refreshLocalWriteStatus()
            requestLocalWriteSync()
        } catch { localWriteSyncIssue = error.localizedDescription }
    }

    // These lookups are used only by local entry forms, not finance/report
    // adapters or cloud request builders. A confirmed row takes precedence.
    private func localEntryLookups(_ table: String, confirmed: [TestLookup]) -> [TestLookup] {
        guard let user = account?.username, let book = selectedBookID,
              let selected = selectedBook, PurchaseWorkspaceDraftPolicy.authorized(book: selected, account: account) else { return confirmed }
        var result = confirmed
        for proposal in pendingMasterDirectoryProposals {
            if let pending = proposal.pendingCreationLookup(table: table, snapshot: snapshot, account: user, book: book),
               !result.contains(where: { $0.id == pending.id }) { result.append(pending) }
        }
        return result.sorted { $0.name == $1.name ? $0.id < $1.id : $0.name < $1.name }
    }
    var localEntryFruits: [TestLookup] { localEntryLookups("fruit", confirmed: snapshot.testFruits) }
    var localEntryPartners: [TestLookup] { localEntryLookups("partner", confirmed: snapshot.testPartners) }
    var localEntryStores: [TestLookup] { localEntryLookups("store", confirmed: snapshot.testStores) }

    // Keep saved business drafts reachable even if the pending store creation
    // is rejected or the user cancels it. This list never enables new entry.
    func localBusinessRecoveryStores(date: String) -> [TestLookup] {
        var values = localEntryLookups("store", confirmed: snapshot.allTestStores)
        guard let user = account?.username, let book = selectedBookID,
              let queued = try? TXBusinessV2Outbox().queued(account: user, book: book) else { return values }
        for item in queued where item.scope.date == date {
            if !values.contains(where: { $0.id == item.scope.storeID }) {
                values.append(.init(id: item.scope.storeID, name: item.scope.storeName, localID: ""))
            }
        }
        return values
    }

    func localEntryStoreHours(_ id: String) -> (start: String, end: String) {
        if let account = account?.username, let book = selectedBookID,
           let proposal = pendingMasterDirectoryProposals.first(where: {
               $0.pendingCreationLookup(table: "store", snapshot: snapshot, account: account, book: book)?.id == id
           }),
           let edit = proposal.body.basic_edit, let start = edit.default_start_time, let end = edit.default_end_time {
            return (start, end)
        }
        return TXBusinessEntryDefaults.hours(records: Array(snapshot.records.values), storeID: id)
    }

    var canCancelLocalHistory: Bool {
        guard !localWriteSyncBusy, !isLedgerV33Busy, let name = account?.username,
              let book = selectedBookID, let p = try? TXLedgerV33Store.load(name, book) else { return false }
        return p.localDispatchState == "ready" || p.localDispatchState == "rejected"
    }

    func cancelLocalHistory() {
        guard canCancelLocalHistory, let name = account?.username, let book = selectedBookID else { return }
        do {
            guard let p = try TXLedgerV33Store.load(name, book),
                  p.localDispatchState == "ready" || p.localDispatchState == "rejected" else {
                throw TXSettlementAtomicError.locked
            }
            try TXMasterCreationQueue.acknowledgePromotion(p)
            try TXLedgerV33Store.clear(p)
            localWriteSyncIssue = nil
            localWriteSyncRevision += 1
            refreshLocalWriteStatus()
            requestLocalWriteSync()
        } catch { localWriteSyncIssue = error.localizedDescription }
    }

    func v33Recover() async -> String {
        do {
            guard let name = account?.username, let book = selectedBookID else { return "没有待核对操作" }
            guard let p = try TXLedgerV33Store.load(name, book) else {
                if try !TXMasterCreationQueue.load(name, book).isEmpty {
                    requestLocalWriteSync()
                    return "本机基础资料等待后台同步"
                }
                return "没有待核对操作"
            }
            if p.localDispatchState != nil {
                guard !localWriteSyncBusy else { return "本机记录正在后台同步" }
                try await syncLocalHistory(p)
                refreshLocalWriteStatus()
                localWriteSyncRevision += 1
                return "服务端提交成功，已同步核对全部变更记录"
            }
            return try await v33Run(p, recovering: true)
        } catch { return error.localizedDescription }
    }
    private func v33Run(_ p: TXLedgerV33Proposal, recovering: Bool, automatic: Bool = false,
                        queuedLocalPlan: PurchaseWorkspaceDraft? = nil, queryOnly: Bool = false,
                        dispatchLocalHistory: Bool = false, datedConsent: TXV69DailyPreview? = nil) async throws -> String {
        guard !isLedgerV33Busy, !isBusy, !isSettlementCommitBusy,
              !isBusinessCommitBusy, !isPurchaseCommitBusy, v33Authorized,
              let token = accessToken, let name = account?.username, let book = selectedBookID,
              p.body.account == name, p.body.book_id == book, p.matchesFeature else {
            throw TXSettlementAtomicError.scope
        }
        isLedgerV33Busy = true
        defer { isLedgerV33Busy = false }
        @MainActor func stillScoped() -> Bool {
            self.accessToken == token && self.selectedBookID == book &&
                self.account?.username == name && self.v33Authorized
        }
        if dispatchLocalHistory {
            guard !recovering, p.localDispatchState == "ready",
                  let stored = try TXLedgerV33Store.load(name, book), stored.localDispatchState == "ready",
                  try TXLedgerV33Store.sameRequest(stored, p) else { throw TXSettlementAtomicError.locked }
        } else if p.localDispatchState != nil {
            guard recovering, queryOnly, p.localDispatchState == "sending",
                  let stored = try TXLedgerV33Store.load(name, book), stored.localDispatchState == "sending",
                  try TXLedgerV33Store.sameRequest(stored, p) else { throw TXSettlementAtomicError.locked }
        }
        // Only a previously authenticated, exact local CREATE intent can
        // move the interactive authentication from network submit to local save.
        let planStore = p.feature == "purchase_pending_v63" ? try PurchaseWorkspaceStore() : nil
        let storedPlan = try planStore?.load(account: name, bookID: book).first {
            $0.localPlanOnly == true && $0.id.lowercased() == p.body.operation_id.lowercased()
        }
        if let intent = queuedLocalPlan {
            guard !recovering, storedPlan == intent, intent.localPlanStarted != true,
                  intent.localPlanConfirmed != true, intent.autoSyncRequested == true,
                  p.feature == "purchase_pending_v63",
                  p.body.pending_lines?.allSatisfy({ $0.action == "create" }) == true else {
                throw TXSettlementAtomicError.scope
            }
        }
        let cap = try await api.v33Capabilities(token: token, bookID: book)
        let unusedDelete = p.feature == "basic_delete" && p.body.basic_delete != nil && p.body.basic_delete?.table != "partner" && cap.allows("basic_delete_unused_v62", book: selectedBook)
        let storeStatus = p.feature == "basic" && p.body.basic_edit?.table == "store" && p.body.basic_edit?.enabled != nil
        let writeAllowed = (cap.allows(automatic ? "inventory_auto" : p.feature, book: selectedBook) || unusedDelete) &&
            (!storeStatus || cap.allows("store_status_v62", book: selectedBook)) &&
            (p.body.purchase_history?.action != "delete" || cap.allows("purchase_history_delete", book: selectedBook)) &&
            (p.body.pending_lines?.contains(where: { $0.action == "delete" }) != true || cap.allows("purchase_pending_delete_v63", book: selectedBook)) &&
            (p.body.partner_version == nil || cap.allows("partner_exit_v63", book: selectedBook)) &&
            (p.body.finance_proof == nil || cap.allowsPurchaseFinanceV64(p.feature, book: selectedBook))
        // A prior pristine-test rename may be followed by new history. Allow
        // GET-only recovery even when the rename capability is no longer true.
        let partnerReadbackOnly = recovering && ["basic_partner", "basic_delete", "profit_rules", "partner_create", "rule_set", "purchase_history", "business_history", "business_restore", "purchase_plan_delete", "business_linked_delete", "business_linked_reentry", "purchase_plan_edit", "purchase_items", "purchase_inventory_items", "business_metadata"].contains(p.feature) && cap.scope == "iOS_TEST_" && TXTestBookAccess.isCandidate(selectedBook, account: account, offline: isUsingCachedAuthorization)
        let formalRuleReadbackOnly = recovering && ["profit_rules","basic_delete","basic_partner","rule_set"].contains(p.feature) && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && selectedBook?.role == "OWNER"
        let formalCountsReadbackOnly = recovering && p.feature == "business_counts_v57" && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalDetailsReadbackOnly = recovering && p.feature == "business_details_v58" && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalUnifiedReadbackOnly = recovering && p.feature == "business_unified_v59" && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalLinkedEditReadbackOnly = recovering && p.feature == "business_linked_edit_v61" && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalPurchaseReadbackOnly = recovering && (["purchase_history", "purchase_plan_edit", "purchase_plan_delete", "purchase_items_v62"].contains(p.feature) || p.feature == "purchase_pending_v63") && cap.scope == "formal" &&
            TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) &&
            (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalMasterEditReadbackOnly = recovering && queryOnly && p.localMasterEligible && p.feature == "basic" &&
            cap.scope == "formal" && TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) &&
            (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        let formalMasterCreateReadbackOnly = recovering && ["basic_create","partner_create"].contains(p.feature) &&
            cap.scope == "formal" && TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) &&
            (selectedBook?.role == "OWNER" || (selectedBook?.role == "EDITOR" && p.feature == "basic_create"))
        let formalLifecycleReadbackOnly = recovering && ["business_linked_delete_v62", "business_linked_reentry_v62"].contains(p.feature) && cap.scope == "formal" && TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && selectedBook?.role == "OWNER"
        let storeStatusReadbackOnly = recovering && storeStatus && cap.scope == "formal" && TXFormalLedgerAccess.scopeMatches(cap.scope, book: selectedBook) && (selectedBook?.role == "OWNER" || selectedBook?.role == "EDITOR")
        guard stillScoped(), writeAllowed || storeStatusReadbackOnly || formalLifecycleReadbackOnly || partnerReadbackOnly || formalRuleReadbackOnly || formalCountsReadbackOnly || formalDetailsReadbackOnly || formalUnifiedReadbackOnly || formalLinkedEditReadbackOnly || formalPurchaseReadbackOnly || formalMasterCreateReadbackOnly || formalMasterEditReadbackOnly else { throw TXSettlementAtomicError.unavailable }
        let datedFeature = v69DedicatedTestBook && ["daily", "purchase_pending_v63"].contains(p.feature)
        if v69DedicatedTestBook && ["profit", "cutoff", "undo"].contains(p.feature) {
            throw CloudAPIError(status: 409, message: "日期规则账本暂未开放旧版利润重算或周期结算")
        }
        if datedFeature && p.feature == "purchase_pending_v63",
           p.body.pending_lines?.allSatisfy({ $0.action == "create" }) != true {
            throw CloudAPIError(status: 409, message: "日期规则待采购暂只允许新增，原记录未修改")
        }
        let dated = datedFeature ? try await v69WorkflowContext(token: token, lookup: recovering,
            daily: !recovering && p.feature == "daily" ? p : nil, consent: datedConsent) : nil
        guard stillScoped() else { throw TXSettlementAtomicError.scope }
        var receipt: TXLedgerV33Receipt?
        if recovering {
            receipt = try await api.v33Operation(token: token, proposal: p, dated: dated)
            guard stillScoped() else { throw TXSettlementAtomicError.scope }
            if datedFeature && receipt == nil { return "原日期规则操作尚未查到，保留原请求，禁止自动重发" }
            if receipt == nil && (queryOnly || storedPlan != nil || p.body.finance_proof != nil || storeStatusReadbackOnly || formalMasterCreateReadbackOnly || formalRuleReadbackOnly || formalPurchaseReadbackOnly || ["business_linked_delete","business_linked_reentry","business_linked_delete_v62","business_linked_reentry_v62","business_metadata","business_counts_v57","business_details_v58","business_unified_v59","business_linked_edit_v61"].contains(p.feature)) {
                return "原操作尚未查到，保留原请求；禁止自动重发"
            }
            if receipt == nil && currentCursor != p.body.expected_cursor {
                return "原操作尚未查到且云端版本已变化，保留锁和草稿；不可换新ID重复提交"
            }
        } else {
            if dispatchLocalHistory {
                guard let stored = try TXLedgerV33Store.load(name, book), stored.localDispatchState == "ready",
                      try TXLedgerV33Store.sameRequest(stored, p) else { throw TXSettlementAtomicError.locked }
            } else {
                guard try TXLedgerV33Store.load(name, book) == nil else { throw TXSettlementAtomicError.locked }
            }
            guard currentCursor == p.body.expected_cursor else { throw TXSettlementAtomicError.stale }
            if p.feature != "inventory" {
                let transfer = try TXSettlementCommitStore().load(account: name, book: book)
                guard transfer == nil || transfer?.phase == .confirmed else { throw TXSettlementAtomicError.locked }
                if cap.scope == "formal" && queuedLocalPlan == nil && !dispatchLocalHistory {
                    if p.feature == "basic" { try await TXFormalLedgerAccess.confirmFinance(reason: "验证身份后修改正式账本基础资料") }
                    else { try await TXFormalLedgerAccess.confirmFinance() }
                    guard stillScoped(), currentCursor == p.body.expected_cursor else { throw TXSettlementAtomicError.stale }
                }
            }
            if let linked = p.body.business_linked_delete {
                guard customerError == nil, customerOvernightCovered, !isCustomerBusy,
                      linked.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: p.body.date)
                      else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_linked_reentry {
                guard customerError == nil, customerOvernightCovered, !isCustomerBusy,
                      target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: p.body.date)
                      else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.purchase_plan_edit {
                guard target.matches(snapshot) else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.purchase_items {
                guard target.matches(snapshot, date: p.body.date) else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_metadata {
                guard customerError == nil, customerOvernightCovered, !isCustomerBusy,
                      target.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: p.body.date)
                      else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_linked_edit_v61 {
                guard customerError == nil, customerOvernightCovered, !isCustomerBusy,
                      target.source.matches(ledger: snapshot, customer: customerSnapshot, cursor: customerCursor, date: p.body.date)
                else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_unified_v59 {
                guard let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                      row.rowVersion == target.expected_row_version, row.payload["date"]?.text == p.body.date,
                      target.payer_sync_id.isEmpty || snapshot.records["partner|" + target.payer_sync_id]?.rowVersion == target.payer_row_version
                else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_details_v58 {
                guard let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                      row.rowVersion == target.expected_row_version, row.payload["date"]?.text == p.body.date,
                      target.payer_sync_id.isEmpty || snapshot.records["partner|" + target.payer_sync_id]?.rowVersion == target.payer_row_version
                else { throw TXSettlementAtomicError.stale }
            }
            if let target = p.body.business_counts_v57 {
                guard let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                      row.rowVersion == target.expected_row_version, row.payload["date"]?.text == p.body.date
                else { throw TXSettlementAtomicError.stale }
            }
            if let proof = p.body.finance_proof {
                guard proof.matches(snapshot, date: p.body.date), currentCursor == p.body.expected_cursor,
                      selectedBook?.role == "OWNER" else { throw TXSettlementAtomicError.stale }
            }
            if var intent = queuedLocalPlan, let planStore {
                guard stillScoped(), try planStore.load(account: name, bookID: book).first(where: { $0.id == intent.id }) == intent else {
                    throw TXSettlementAtomicError.stale
                }
                // Persist the uncertainty barrier before the original outbox.
                // A crash in this narrow gap holds the intent, never rebuilds it.
                intent.localPlanStarted = true
                try planStore.save(intent, account: name, bookID: book)
            }
            if dispatchLocalHistory {
                var sending = p
                sending.localDispatchState = "sending"
                try TXLedgerV33Store.save(sending)
            } else {
                try TXLedgerV33Store.save(p)
            }
        }
        if receipt == nil {
            guard writeAllowed else { return "原操作暂未查到且改名权限已关闭，保留原操作，不重新提交" }
            if recovering && cap.scope == "formal" && p.feature != "inventory" {
                if p.feature == "basic" { try await TXFormalLedgerAccess.confirmFinance(reason: "验证身份后恢复基础资料修改") }
                else { try await TXFormalLedgerAccess.confirmFinance() }
                guard stillScoped(), currentCursor == p.body.expected_cursor else { throw TXSettlementAtomicError.stale }
            }
            do { receipt = try await api.v33Commit(token: token, proposal: p,
                formalRules: p.feature == "profit_rules" && cap.scope == "formal", dated: dated) }
            catch let error as CloudAPIError where !datedFeature && [400, 403, 409, 422, 503].contains(error.status) {
                // A definitive server rejection, followed by a lookup of the
                // same operation, can unlock; do not unlock on network errors.
                if stillScoped(), try await api.v33Operation(token: token, proposal: p) == nil {
                    if p.localDispatchState != nil {
                        // Only a definitive rejected POST and negative lookup
                        // allow cancellation; transport failures stay locked.
                        if [400, 403, 409, 422].contains(error.status) {
                            var rejected = p
                            rejected.localDispatchState = "rejected"
                            rejected.localRejectionMessage = String((error.errorDescription ?? "HTTP " + String(error.status)).prefix(300))
                            try TXLedgerV33Store.save(rejected)
                        }
                    } else if storedPlan == nil { try TXLedgerV33Store.clear(p) }
                }
                throw error
            } catch { throw error }
        }
        guard stillScoped(), let receipt, receipt.matches(p) else {
            throw TXSettlementAtomicError.invalidReceipt
        }
        await refresh()
        if stillScoped(), !receipt.readback(p, snapshot: snapshot, cursor: currentCursor), errorMessage == nil {
            await refresh(forceFull: true)
        }
        guard stillScoped(), receipt.readback(p, snapshot: snapshot, cursor: currentCursor) else {
            return "服务端已提交，等待原操作同步回读；本地草稿保留，不能重复提交"
        }
        if ["business_linked_delete","business_linked_reentry","business_linked_delete_v62","business_linked_reentry_v62","business_metadata","business_linked_edit_v61"].contains(p.feature) {
            guard stillScoped() else { throw TXSettlementAtomicError.scope }
            await refreshCustomer(forceFull: true)
            guard stillScoped(), errorMessage == nil, customerError == nil, !isCustomerBusy,
                  customerOvernightCovered, receipt.linkedCustomerReadback(p, snapshot: customerSnapshot, cursor: customerCursor),
                  receipt.readback(p, snapshot: snapshot, cursor: currentCursor) else {
                return "营业操作回执已保存；等待自然日来源与凌晨记录双路回读，禁止重复提交"
            }
        }
        if p.feature == "inventory" {
            let stocks = try TXInventory094DraftStore.load(scope: p.scope)
            let prices = try TXInventory095PriceStore.load(scope: p.scope)
            try TXInventory094DraftStore.save(stocks.filter { !p.stockDrafts.contains($0) }, scope: p.scope)
            try TXInventory095PriceStore.save(prices.filter { !p.priceDrafts.contains($0) }, scope: p.scope)
        }
        if var intent = storedPlan, let planStore {
            // Save completed state BEFORE clearing the immutable request.
            // A crash cannot turn the same confirmed plan into a new upload.
            intent.localPlanStarted = true
            intent.localPlanConfirmed = true
            try planStore.save(intent, account: name, bookID: book)
        }
        try TXLedgerV33Store.clear(p)
        return "服务端提交成功，已同步核对全部变更记录"
    }
}

extension LedgerViewModel {
    func v33FundReport(date: String) async throws -> TXLedgerV33FundReport {
        guard v33Authorized, let token = accessToken, let name = account?.username,
              let book = selectedBookID, lastSyncAt != nil else { throw TXSettlementAtomicError.scope }
        let cap = try await api.v33Capabilities(token: token, bookID: book)
        guard cap.allows("balance", book: selectedBook), accessToken == token, account?.username == name,
              selectedBookID == book else { throw TXSettlementAtomicError.unavailable }
        let result = try await api.v33Balance(token: token, bookID: book, date: date)
        guard v33Authorized, accessToken == token, account?.username == name,
              selectedBookID == book, result.book_id.lowercased() == book.lowercased(),
              result.date == date, TXFormalLedgerAccess.scopeMatches(result.scope, book: selectedBook),
              result.scope == cap.scope, result.sync_cursor == currentCursor
        else { throw TXSettlementAtomicError.stale }
        return result
    }
    func v33SubmitCutoff(report: TXLedgerV33FundReport, row: TXLedgerV33FundRow) async -> String {
        do {
            guard report.sync_cursor == currentCursor, report.book_id.lowercased() == selectedBookID?.lowercased(),
                  report.agrees(with: snapshot), !row.is_center,
                  report.rows.contains(where: { $0.id == row.id && $0.current_balance == row.current_balance }),
                  let amount = Double(row.current_balance), abs(amount) > 0.005
            else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: report.date, lines: nil, allocations: nil)
            body.partner_sync_id = row.partner_sync_id; body.expected_balance = row.current_balance
            return try await v33Run(.init(feature: "cutoff", body: body, stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }
    func v33SubmitUndo(date: String, batch: String, expectedCursor: Int64) async -> String {
        do {
            guard currentCursor == expectedCursor, !batch.isEmpty else { throw TXSettlementAtomicError.stale }
            var body = try v33Body(date: date, lines: nil, allocations: nil)
            body.batch_key = batch
            return try await v33Run(.init(feature: "undo", body: body, stockDrafts: [], priceDrafts: []), recovering: false)
        } catch { return error.localizedDescription }
    }
}
