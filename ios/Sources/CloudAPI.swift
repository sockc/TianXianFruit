import Foundation
import CryptoKit

struct CloudAPIError: LocalizedError {
    let status: Int
    let message: String

    var errorDescription: String? {
        if status == 401 { return "账号登录已失效，请重新登录；只读数据未修改" }
        if status == 403 { return "当前账号没有读取此账本的权限" }
        return message.isEmpty ? "服务器返回 HTTP \(status)" : "HTTP \(status)：\(message)"
    }
}

/// All network operations are allow-listed here. Only the opt-in, capability-
/// gated atomic purchases endpoint can mutate formal ledger rows; generic
/// purchase, inventory, overnight, settlement or sales sync push is forbidden.
final class CloudAPI: NSObject, URLSessionTaskDelegate {
    private let root = "https://sync.830888.xyz"
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.timeoutIntervalForRequest = 25
        config.timeoutIntervalForResource = 60
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        // Never forward a bearer token to an unexpected redirect destination.
        completionHandler(nil)
    }

    private func request(_ method: String, _ path: String,
                         token: String? = nil, body: [String: String]? = nil,
                         jsonBody: Data? = nil,
                         query: [URLQueryItem] = []) async throws -> Data {
        let memberRoute = TXMemberManagementPolicy.route(method: method, path: path)
        let permittedGET = path == "/api/v1/auth/me"
            || path == "/api/v1/books"
            || path == "/api/v1/sync/pull"
            || path == "/api/v1/weather/overview"
            || path == "/api/v1/purchases/capabilities"
            || path == "/api/v1/business/capabilities"
            || path == "/api/v1/business/v2/capabilities"
            || path == "/api/v1/business/v3/capabilities"
            || path == "/api/v1/business/v4/capabilities"
            || path == "/api/v1/settlements/capabilities"
            || path == "/api/v1/ledger-v33/capabilities"
            || path == "/api/v1/ledger-v33/business/unified-eligibility-v60"
            || path == "/api/v1/ledger-v33/business/linked-edit-preview-v61"
            || path == "/api/v1/ledger-v33/business/linked-delete-preview-formal-v62"
            || path == "/api/v1/ledger-v33/business/linked-reentry-candidates-formal-v62"
            || path == "/api/v1/ledger-v33/purchase/plan-edit-preview-test"
            || path == "/api/v1/ledger-v33/purchase/plan-delete-preview-test"
            || path == "/api/v1/ledger-v33/funds/balance"
            || path.hasPrefix("/api/v1/ledger-v33/operations/")
            || path.hasPrefix("/api/v1/settlements/operations/")
            || path.hasPrefix("/api/v1/business/operations/")
            || path.hasPrefix("/api/v1/purchases/operations/")
            || (path.hasPrefix("/api/v1/books/") && (
                path.hasSuffix("/customer-analytics/capabilities")
                || path.hasSuffix("/customer-analytics/changes")
                || (path.hasSuffix("/members") && path.split(separator: "/").count == 5 && UUID(uuidString: String(path.split(separator: "/")[3])) != nil)))
        let permittedPOST = path == "/api/v1/auth/login"
            || path == "/api/v1/profit-rules-v69/test/source"
            || path == "/api/v1/profit-rules-v69/test/activate"
            || path == "/api/v1/profit-rules-v69/test/append"
            || path == "/api/v1/profit-rules-v69/test/operations/lookup"
            || path == "/api/v1/profit-rules-v69/test/daily/preview"
            || path == "/api/v1/profit-rules-v69/test/daily/amount-preview"
            || TXV69WorkflowKind.allCases.contains(where: { path == $0.commitPath || path == $0.lookupPath })
            || path == "/api/v1/devices/register"
            || path == "/api/v1/purchases/commit"
            || path == "/api/v1/business/commit"
            || path == "/api/v1/business/v2/commit"
            || path == "/api/v1/business/v3/commit"
            || path == "/api/v1/business/v4/commit"
            || path == "/api/v1/settlements/commit"
            || path == "/api/v1/ledger-v33/inventory/commit"
            || path == "/api/v1/ledger-v33/daily/generate"
            || path == "/api/v1/ledger-v33/profit/save"
            || path == "/api/v1/ledger-v33/funds/cutoff"
            || path == "/api/v1/ledger-v33/funds/undo"
            || path == "/api/v1/ledger-v33/basic/commit"
            || path == "/api/v1/ledger-v33/basic/create-test"
            || path == "/api/v1/ledger-v33/basic/partner-test"
            || path == "/api/v1/ledger-v33/basic/delete-test"
            || path == "/api/v1/ledger-v33/basic/partner-create-test"
            || path == "/api/v1/ledger-v33/basic/profit-rule-set-test"
            || path == "/api/v1/ledger-v33/basic/partner-exit-formal-v63"
            || path == "/api/v1/ledger-v33/basic/profit-rules-test"
            || path == "/api/v1/ledger-v33/basic/profit-rules-formal-v56"
            || path == "/api/v1/ledger-v33/business/history-test"
            || path == "/api/v1/ledger-v33/business/counts-formal-v57"
            || path == "/api/v1/ledger-v33/business/details-formal-v58"
            || path == "/api/v1/ledger-v33/business/unified-formal-v59"
            || path == "/api/v1/ledger-v33/business/linked-edit-formal-v61"
            || path == "/api/v1/ledger-v33/business/linked-delete-formal-v62"
            || path == "/api/v1/ledger-v33/business/linked-reentry-formal-v62"
            || path == "/api/v1/ledger-v33/purchase/items-formal-v62"
                || path == "/api/v1/ledger-v33/purchase/pending-formal-v63"
            || path == "/api/v1/ledger-v33/purchase/history-test"
            || path == "/api/v1/ledger-v33/purchase/plan-edit-test"
            || path == "/api/v1/ledger-v33/purchase/plan-delete-test"
        guard (method == "GET" && permittedGET) || (method == "POST" && permittedPOST) || memberRoute,
              let base = URL(string: root + path),
              var parts = URLComponents(url: base, resolvingAgainstBaseURL: false) else {
            throw CloudAPIError(status: 0, message: "未授权的客户端请求")
        }
        parts.queryItems = query.isEmpty ? nil : query
        guard let url = parts.url, url.scheme == "https", url.host == "sync.830888.xyz" else {
            throw CloudAPIError(status: 0, message: "服务器地址校验失败")
        }
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token { req.setValue("Bearer " + token, forHTTPHeaderField: "Authorization") }
        if let body {
            req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONEncoder().encode(body)
        } else if let jsonBody {
            req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
            req.httpBody = jsonBody
        }
        let (data, response) = try await session.data(for: req)
        guard let http = response as? HTTPURLResponse else {
            throw CloudAPIError(status: 0, message: "服务器响应无效")
        }
        guard (200...299).contains(http.statusCode) else {
            let detail = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
            let message = detail?["detail"] as? String ?? ""
            throw CloudAPIError(status: http.statusCode, message: String(message.prefix(180)))
        }
        return data
    }

    private func decode<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        let decoder = JSONDecoder()
        return try decoder.decode(type, from: data)
    }

    static func scopedDeviceID(_ account: String) throws -> String {
        let localID = try SecureStore.deviceIdentifier()
        let identifier = Data((localID + "|" + account.lowercased()).utf8)
        return SHA256.hash(data: identifier).map {
            String(format: "%02x", $0)
        }.joined()
    }

    func datedRuleSourceV69(token: String, scope: TXDatedRulesV69.Scope) async throws -> TXDatedRulesV69.Source {
        let value = try decode(TXDatedRulesV69.Source.self, from: await request("POST", "/api/v1/profit-rules-v69/test/source",
            token: token, jsonBody: JSONEncoder().encode(scope)))
        guard value.valid(book: scope.book_id) else { throw TXDatedRulesError.invalid }
        return value
    }
    func datedRuleSubmitV69(token: String, pending: TXDatedRulesV69.Pending, scope: TXDatedRulesV69.Scope) async throws {
        guard pending.valid(scope: scope) else { throw TXDatedRulesError.invalid }
        let path = pending.request.expected_schedule_digest == nil ? "/api/v1/profit-rules-v69/test/activate" : "/api/v1/profit-rules-v69/test/append"
        _ = try await request("POST", path, token: token, jsonBody: JSONEncoder().encode(pending.request))
    }
    func datedRuleLookupV69(token: String, pending: TXDatedRulesV69.Pending, scope: TXDatedRulesV69.Scope) async throws -> TXDatedRulesV69.Receipt? {
        guard pending.valid(scope: scope) else { throw TXDatedRulesError.invalid }
        do {
            let value = try decode(TXDatedRulesV69.Receipt.self, from: await request("POST", "/api/v1/profit-rules-v69/test/operations/lookup",
                token: token, jsonBody: JSONEncoder().encode(pending.request)))
            guard value.matches(pending) else { throw TXDatedRulesError.invalid }
            return value
        } catch let e as CloudAPIError where e.status == 404 { return nil }
    }

    func datedDailyPreviewV69(token: String, scope: TXDatedRulesV69.Scope, date: String) async throws -> TXV69DailyPreview {
        guard TXDatedRulesV69.day(date) else { throw TXDatedRulesError.invalid }
        let body = ["book_id": scope.book_id, "account": scope.account, "device_id": scope.device_id, "date": date]
        let preview = try decode(TXV69DailyPreview.self, from: await request("POST",
            "/api/v1/profit-rules-v69/test/daily/amount-preview",
            token: token, jsonBody: TXV69WorkflowProof.encode(body)))
        guard preview.book_id.lowercased() == scope.book_id.lowercased(), preview.date == date,
              let amounts = preview.amounts, amounts.valid(center: preview.center_partner_id) else {
            throw TXDatedRulesError.invalid
        }
        return preview
    }

    @MainActor private func datedWorkflowV69<T: Decodable>(token: String, kind: TXV69WorkflowKind,
            original: Data, context: TXV69WorkflowContext, lookup: Bool,
            daily: TXLedgerV33Proposal? = nil, receipt: T.Type) async throws -> T? {
        let journal = try TXV69WorkflowJournal.live()
        let proof: TXV69WorkflowProof
        if lookup {
            guard let saved = try journal.load(kind: kind, original: original, scope: context.scope) else {
                // A missing local proof is not proof of a never-sent request.
                // Do not fetch a current digest or fall back to a legacy GET.
                throw TXDatedRulesError.missing
            }
            proof = saved
        } else {
            proof = try TXV69WorkflowProof.make(kind: kind, original: original, context: context, daily: daily)
            try journal.reserve(proof)
        }
        do {
            let data = try await request("POST", lookup ? kind.lookupPath : kind.commitPath, token: token, jsonBody: proof.wire)
            guard proof.accepts(data, lookup: lookup) else { throw TXDatedRulesError.invalid }
            return try decode(receipt, from: data)
        } catch let e as CloudAPIError where lookup && e.status == 404 {
            return nil
        }
    }

    private func purchaseWire(_ proposal: PurchaseCommitProposal) throws -> Data {
        let original = try JSONEncoder().encode(proposal)
        guard var body = try JSONSerialization.jsonObject(with: original) as? [String: Any] else {
            throw PurchaseAtomicError.persistentStore
        }
        body["device_id"] = try Self.scopedDeviceID(proposal.account)
        return try JSONSerialization.data(withJSONObject: body, options: [.sortedKeys])
    }

    func purchaseCapabilities(token: String, bookID: String)
        async throws -> PurchaseCommitCapabilities {
        guard UUID(uuidString: bookID) != nil else {
            throw PurchaseAtomicError.scopeChanged
        }
        let data = try await request(
            "GET", "/api/v1/purchases/capabilities", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID)])
        return try decode(PurchaseCommitCapabilities.self, from: data)
    }

    func purchaseCommit(token: String, proposal: PurchaseCommitProposal, dated: TXV69WorkflowContext? = nil)
        async throws -> PurchaseCommitReceipt {
        // The server receives the same immutable proposal reserved in SQLite,
        // plus this exact registered account-scoped iPhone device ID.
        guard UUID(uuidString: proposal.draftID) != nil,
              UUID(uuidString: proposal.bookID) != nil else {
            throw PurchaseAtomicError.scopeChanged
        }
        let bytes = try purchaseWire(proposal)
        let receipt: PurchaseCommitReceipt
        if let dated {
            guard let value = try await datedWorkflowV69(token: token, kind: .purchase, original: bytes,
                context: dated, lookup: false, receipt: PurchaseCommitReceipt.self) else { throw TXDatedRulesError.missing }
            receipt = value
        } else {
            let data = try await request("POST", "/api/v1/purchases/commit", token: token, jsonBody: bytes)
            receipt = try decode(PurchaseCommitReceipt.self, from: data)
        }
        guard receipt.isFor(proposal) else {
            throw PurchaseAtomicError.invalidReceipt
        }
        return receipt
    }

    func purchaseOperation(token: String, proposal: PurchaseCommitProposal, dated: TXV69WorkflowContext? = nil)
        async throws -> PurchaseCommitReceipt? {
        guard let valid = UUID(uuidString: proposal.draftID),
              UUID(uuidString: proposal.bookID) != nil else {
            throw PurchaseAtomicError.scopeChanged
        }
        if let dated {
            guard let receipt = try await datedWorkflowV69(token: token, kind: .purchase, original: purchaseWire(proposal),
                context: dated, lookup: true, receipt: PurchaseCommitReceipt.self) else { return nil }
            guard receipt.isFor(proposal) else { throw PurchaseAtomicError.invalidReceipt }
            return receipt
        }
        do {
            let data = try await request(
                "GET", "/api/v1/purchases/operations/" + valid.uuidString.lowercased(),
                token: token,
                query: [URLQueryItem(name: "book_id", value: proposal.bookID)])
            let receipt = try decode(PurchaseCommitReceipt.self, from: data)
            guard receipt.isFor(proposal) else {
                throw PurchaseAtomicError.invalidReceipt
            }
            return receipt
        } catch let error as CloudAPIError where error.status == 404 {
            return nil
        }
    }

    func historyBillV4Capabilities(token:String,bookID:String) async throws -> TXHistoryBillV4Capabilities {
        guard UUID(uuidString:bookID) != nil else { throw BusinessAtomicError.scope }
        return try decode(TXHistoryBillV4Capabilities.self,from:await request("GET","/api/v1/business/v4/capabilities",
            token:token,query:[URLQueryItem(name:"book_id",value:bookID)]))
    }
    func historyBillV4Commit(token:String,immutable:TXHistoryBillV4Prepared,book:CloudBook,
                            account:Account,capabilities:TXHistoryBillV4Capabilities) async throws -> TXHistoryBillV4Receipt {
        guard immutable.permits(account,book),capabilities.allows(book:book) else { throw BusinessAtomicError.scope }
        let body = try immutable.body(deviceID:Self.scopedDeviceID(account.username))
        let receipt = try decode(TXHistoryBillV4Receipt.self,from:await request("POST", "/api/v1/business/v4/commit",
            token:token,jsonBody:body))
        guard receipt.matches(immutable) else { throw BusinessAtomicError.badReceipt }
        return receipt
    }
    func historyBillV4Operation(token:String,immutable:TXHistoryBillV4Prepared,book:CloudBook,account:Account) async throws -> TXHistoryBillV4Receipt? {
        guard immutable.permits(account,book) else { throw BusinessAtomicError.scope }
        try immutable.validate()
        let r = immutable.request
        do {
            let receipt = try decode(TXHistoryBillV4Receipt.self,from:await request("GET",
                "/api/v1/business/operations/"+r.operation_id,token:token,
                query:[URLQueryItem(name:"book_id",value:r.book_id)]))
            guard receipt.matches(immutable) else { throw BusinessAtomicError.badReceipt }
            return receipt
        } catch let error as CloudAPIError where error.status == 404 { return nil }
    }
    func billV3Capabilities(token: String, bookID: String) async throws -> TXBillV3Capabilities {
        guard UUID(uuidString: bookID) != nil else { throw BusinessAtomicError.scope }
        return try decode(TXBillV3Capabilities.self, from: await request("GET", "/api/v1/business/v3/capabilities",
            token: token, query: [URLQueryItem(name: "book_id", value: bookID)]))
    }

    func billV3Commit(token: String, immutable: TXBillV3Prepared, book: CloudBook,
                      account: Account, capabilities: TXBillV3Capabilities) async throws -> TXBillV3Receipt {
        guard immutable.base.scope.permits(account, book), capabilities.allows(book: book) else { throw BusinessAtomicError.scope }
        let body = try immutable.body(deviceID: Self.scopedDeviceID(account.username))
        let result = try decode(TXBillV3Receipt.self, from: await request("POST", "/api/v1/business/v3/commit",
            token: token, jsonBody: body))
        guard result.matches(immutable) else { throw BusinessAtomicError.badReceipt }
        return result
    }

    func billV3Operation(token: String, immutable: TXBillV3Prepared, book: CloudBook, account: Account) async throws -> TXBillV3Receipt? {
        guard book.name.hasPrefix("iOS_TEST_"), immutable.base.scope.permits(account, book) else { throw BusinessAtomicError.scope }
        try immutable.validate()
        let w = try immutable.base.validated()
        do {
            let result = try decode(TXBillV3Receipt.self, from: await request("GET",
                "/api/v1/business/operations/" + w.operation_id, token: token,
                query: [URLQueryItem(name: "book_id", value: w.book_id)]))
            guard result.matches(immutable) else { throw BusinessAtomicError.badReceipt }
            return result
        } catch let error as CloudAPIError where error.status == 404 { return nil }
    }

    func businessV2Capabilities(token: String, bookID: String) async throws -> TXBusinessV2Capabilities {
        guard UUID(uuidString: bookID) != nil else { throw BusinessAtomicError.scope }
        return try decode(TXBusinessV2Capabilities.self, from: await request("GET", "/api/v1/business/v2/capabilities",
            token: token, query: [URLQueryItem(name: "book_id", value: bookID)]))
    }

    func businessV2Commit(token: String, immutable: TXBusinessV2Immutable, book: CloudBook,
                          account: Account, capabilities: TXBusinessV2Capabilities, dated: TXV69WorkflowContext? = nil) async throws -> TXBusinessV2Receipt {
        guard immutable.scope.permits(account, book), capabilities.allows(book: book) else { throw BusinessAtomicError.scope }
        let body = try immutable.body(deviceID: Self.scopedDeviceID(account.username))
        let result: TXBusinessV2Receipt
        if let dated {
            guard let value = try await datedWorkflowV69(token: token, kind: .business, original: body,
                context: dated, lookup: false, receipt: TXBusinessV2Receipt.self) else { throw TXDatedRulesError.missing }
            result = value
        } else {
            result = try decode(TXBusinessV2Receipt.self, from: await request("POST", "/api/v1/business/v2/commit",
                token: token, jsonBody: body))
        }
        guard result.matches(immutable) else { throw BusinessAtomicError.badReceipt }
        return result
    }

    func businessV2Operation(token: String, immutable: TXBusinessV2Immutable, dated: TXV69WorkflowContext? = nil) async throws -> TXBusinessV2Receipt? {
        let w = try immutable.validated()
        if let dated {
            let bytes = try immutable.body(deviceID: Self.scopedDeviceID(immutable.scope.account))
            guard let result = try await datedWorkflowV69(token: token, kind: .business, original: bytes,
                context: dated, lookup: true, receipt: TXBusinessV2Receipt.self) else { return nil }
            guard result.matches(immutable) else { throw BusinessAtomicError.badReceipt }
            return result
        }
        do {
            let result = try decode(TXBusinessV2Receipt.self, from: await request("GET",
                "/api/v1/business/operations/" + w.operation_id, token: token,
                query: [URLQueryItem(name: "book_id", value: w.book_id)]))
            guard result.matches(immutable) else { throw BusinessAtomicError.badReceipt }
            return result
        } catch let error as CloudAPIError where error.status == 404 { return nil }
    }

    func businessCapabilities(token: String, bookID: String)
        async throws -> BusinessCommitCapabilities {
        guard UUID(uuidString: bookID) != nil else { throw BusinessAtomicError.scope }
        let data = try await request("GET", "/api/v1/business/capabilities",
            token: token, query: [URLQueryItem(name: "book_id", value: bookID)])
        return try decode(BusinessCommitCapabilities.self, from: data)
    }

    func businessCommit(token: String, proposal: BusinessCommitProposal)
        async throws -> BusinessCommitReceipt {
        guard UUID(uuidString: proposal.bookID) != nil,
              UUID(uuidString: proposal.operationID) != nil else {
            throw BusinessAtomicError.scope
        }
        let source = try JSONEncoder().encode(proposal)
        guard var object = try JSONSerialization.jsonObject(with: source)
                as? [String: Any] else { throw BusinessAtomicError.invalidDraft }
        object["device_id"] = try Self.scopedDeviceID(proposal.account)
        let body = try JSONSerialization.data(withJSONObject: object, options: [.sortedKeys])
        let data = try await request("POST", "/api/v1/business/commit",
            token: token, jsonBody: body)
        let receipt = try decode(BusinessCommitReceipt.self, from: data)
        guard receipt.matches(proposal) else { throw BusinessAtomicError.badReceipt }
        return receipt
    }

    func businessOperation(token: String, proposal: BusinessCommitProposal)
        async throws -> BusinessCommitReceipt? {
        guard let operationID = UUID(uuidString: proposal.operationID),
              UUID(uuidString: proposal.bookID) != nil else {
            throw BusinessAtomicError.scope
        }
        do {
            let data = try await request("GET",
                "/api/v1/business/operations/" + operationID.uuidString.lowercased(),
                token: token, query: [
                    URLQueryItem(name: "book_id", value: proposal.bookID)])
            let receipt = try decode(BusinessCommitReceipt.self, from: data)
            guard receipt.matches(proposal) else { throw BusinessAtomicError.badReceipt }
            return receipt
        } catch let error as CloudAPIError where error.status == 404 {
            return nil
        }
    }

    func v33Balance(token: String, bookID: String, date: String) async throws -> TXLedgerV33FundReport {
        let data = try await request("GET", "/api/v1/ledger-v33/funds/balance", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date)])
        return try decode(TXLedgerV33FundReport.self, from: data)
    }

    func v33Capabilities(token: String, bookID: String) async throws -> TXLedgerV33Capabilities {
        guard UUID(uuidString: bookID) != nil else { throw TXSettlementAtomicError.scope }
        return try decode(TXLedgerV33Capabilities.self, from: await request("GET",
            "/api/v1/ledger-v33/capabilities", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID)]))
    }

    func v45RestoreCandidates(token: String, bookID: String, date: String) async throws -> [TXBusinessRestoreCandidate] {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil else { throw TXSettlementAtomicError.scope }
        return try decode([TXBusinessRestoreCandidate].self, from: await request("GET",
            "/api/v1/ledger-v33/business/restore-candidates-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date)]))
    }

    func v47PurchasePlanDeletePreview(token: String, bookID: String, date: String, orderID: String) async throws -> TXPurchasePlanDeleteTarget {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil, !orderID.isEmpty else { throw TXSettlementAtomicError.scope }
        return try decode(TXPurchasePlanDeleteTarget.self, from: await request("GET",
            "/api/v1/ledger-v33/purchase/plan-delete-preview-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date),
                    URLQueryItem(name: "order_sync_id", value: orderID)]))
    }

    func v48LinkedDeletePreview(token: String, bookID: String, date: String, recordID: String, formal: Bool = false) async throws -> TXBusinessLinkedDeleteTarget {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil, !recordID.isEmpty else { throw TXSettlementAtomicError.scope }
        return try decode(TXBusinessLinkedDeleteTarget.self, from: await request("GET",
            formal ? "/api/v1/ledger-v33/business/linked-delete-preview-formal-v62" : "/api/v1/ledger-v33/business/linked-delete-preview-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date),
                    URLQueryItem(name: "record_sync_id", value: recordID)]))
    }

    func v50ReentryCandidates(token: String, bookID: String, date: String, formal: Bool = false) async throws -> [TXBusinessLinkedReentryTarget] {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil else { throw TXSettlementAtomicError.scope }
        return try decode([TXBusinessLinkedReentryTarget].self, from: await request("GET",
            formal ? "/api/v1/ledger-v33/business/linked-reentry-candidates-formal-v62" : "/api/v1/ledger-v33/business/linked-reentry-candidates-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date)]))
    }

    func v51PlanEditPreview(token: String, bookID: String, date: String, orderID: String) async throws -> TXPurchasePlanEditTarget {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil, !orderID.isEmpty else { throw TXSettlementAtomicError.scope }
        return try decode(TXPurchasePlanEditTarget.self, from: await request("GET",
            "/api/v1/ledger-v33/purchase/plan-edit-preview-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date),
                    URLQueryItem(name: "order_sync_id", value: orderID)]))
    }

    func v54MetadataPreview(token: String, bookID: String, date: String, recordID: String) async throws -> TXBusinessMetadataTarget {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil, !recordID.isEmpty else { throw TXSettlementAtomicError.scope }
        return try decode(TXBusinessMetadataTarget.self, from: await request("GET",
            "/api/v1/ledger-v33/business/metadata-preview-test", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date),
                    URLQueryItem(name: "record_sync_id", value: recordID)]))
    }

    func v60UnifiedEligibility(token: String, bookID: String, date: String,
                               recordID: String, version: Int64) async throws -> TXBusinessUnifiedEligibilityV60 {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil,
              !recordID.isEmpty, version > 0 else { throw TXSettlementAtomicError.scope }
        return try decode(TXBusinessUnifiedEligibilityV60.self, from: await request("GET",
            "/api/v1/ledger-v33/business/unified-eligibility-v60", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "day", value: date),
                    URLQueryItem(name: "record_sync_id", value: recordID),
                    URLQueryItem(name: "expected_row_version", value: String(version))]))
    }

    func v61LinkedEditPreview(token: String, bookID: String, date: String, recordID: String) async throws -> TXBusinessLinkedEditV61Preview {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil, !recordID.isEmpty else { throw TXSettlementAtomicError.scope }
        return try decode(TXBusinessLinkedEditV61Preview.self, from: await request("GET",
            "/api/v1/ledger-v33/business/linked-edit-preview-v61", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "day", value: date),
                    URLQueryItem(name: "record_sync_id", value: recordID)]))
    }

    func purchaseFinancePreviewV64(token: String, bookID: String, date: String,
                                  orderID: String, feature: String) async throws -> TXPurchaseFinanceV64Preview {
        guard UUID(uuidString: bookID) != nil, BusinessDates.parse(date) != nil,
              !orderID.isEmpty, let endpoint = TXPurchaseFinanceV64Proof.endpoint(feature)
        else { throw TXSettlementAtomicError.scope }
        let result = try decode(TXPurchaseFinanceV64Preview.self, from: await request("GET",
            "/api/v1/ledger-v33/" + endpoint + "-finance-preview-v64", token: token,
            query: [URLQueryItem(name: "book_id", value: bookID), URLQueryItem(name: "date", value: date),
                    URLQueryItem(name: "order_sync_id", value: orderID)]))
        guard result.orderID == orderID, result.finance_proof.valid else { throw TXSettlementAtomicError.invalidReceipt }
        return result
    }

    func v33Commit(token: String, proposal: TXLedgerV33Proposal, formalRules: Bool = false, dated: TXV69WorkflowContext? = nil) async throws -> TXLedgerV33Receipt {
        guard proposal.matchesFeature else { throw TXSettlementAtomicError.scope }
        if let dated {
            guard let value = try await datedLedgerV69(token: token, proposal: proposal, context: dated, lookup: false) else {
                throw TXDatedRulesError.missing
            }
            return value
        }
        let endpoints = ["purchase_pending_v63": "purchase/pending-formal-v63", "purchase_items_v62": "purchase/items-formal-v62", "business_linked_delete_v62": "business/linked-delete-formal-v62", "business_linked_reentry_v62": "business/linked-reentry-formal-v62", "business_linked_edit_v61": "business/linked-edit-formal-v61", "business_unified_v59": "business/unified-formal-v59", "business_details_v58": "business/details-formal-v58", "business_counts_v57": "business/counts-formal-v57", "business_metadata": "business/metadata-test", "purchase_inventory_items": "purchase/inventory-items-test", "purchase_items": "purchase/items-test", "purchase_plan_edit": "purchase/plan-edit-test", "business_linked_reentry": "business/linked-reentry-test", "business_linked_delete": "business/linked-delete-test", "purchase_plan_delete": "purchase/plan-delete-test", "business_restore": "business/restore-test", "business_history": "business/history-test", "purchase_history": "purchase/history-test", "partner_create": "basic/partner-create-test", "rule_set": "basic/profit-rule-set-test", "basic_delete": "basic/delete-test", "profit_rules": "basic/profit-rules-test", "basic_partner": "basic/partner-test", "basic_create": "basic/create-test", "basic": "basic/commit", "inventory": "inventory/commit", "daily": "daily/generate",
                         "profit": "profit/save", "cutoff": "funds/cutoff", "undo": "funds/undo"]
        guard !formalRules || proposal.feature == "profit_rules",
              let endpoint = proposal.body.partner_version != nil ? "basic/partner-exit-formal-v63" :
                  (formalRules ? "basic/profit-rules-formal-v56" : endpoints[proposal.feature]) else { throw TXSettlementAtomicError.scope }
        let selectedEndpoint: String
        if proposal.body.finance_proof != nil {
            guard let base = TXPurchaseFinanceV64Proof.endpoint(proposal.feature), !formalRules else {
                throw TXSettlementAtomicError.scope
            }
            selectedEndpoint = base + "-finance-v64"
        } else { selectedEndpoint = endpoint }
        let path = "/api/v1/ledger-v33/" + selectedEndpoint
        let data = try await request("POST", path, token: token, jsonBody: JSONEncoder().encode(proposal.body))
        let receipt = try decode(TXLedgerV33Receipt.self, from: data)
        guard receipt.matches(proposal) else { throw TXSettlementAtomicError.invalidReceipt }
        return receipt
    }

    private func datedLedgerV69(token: String, proposal: TXLedgerV33Proposal, context: TXV69WorkflowContext,
                                lookup: Bool) async throws -> TXLedgerV33Receipt? {
        guard proposal.matchesFeature, proposal.body.finance_proof == nil else { throw TXDatedRulesError.invalid }
        let kind: TXV69WorkflowKind
        switch proposal.feature {
        case "daily": kind = .daily
        case "purchase_pending_v63":
            guard proposal.body.pending_lines?.allSatisfy({ $0.action == "create" }) == true else { throw TXDatedRulesError.invalid }
            kind = .pending
        default: throw TXDatedRulesError.invalid
        }
        guard var value = try await datedWorkflowV69(token: token, kind: kind,
            original: TXV69WorkflowProof.encode(proposal.body), context: context, lookup: lookup,
            daily: kind == .daily ? proposal : nil, receipt: TXLedgerV33Receipt.self) else { return nil }
        // The exact V69 feature was validated in the immutable-wire receipt
        // header. Reuse existing row-manifest and snapshot readback validators
        // via a local-only feature adapter, never accept this alias on legacy HTTP.
        guard value.feature == kind.ledgerFeature else { throw TXDatedRulesError.invalid }
        value.feature = proposal.feature
        guard value.matches(proposal) else { throw TXSettlementAtomicError.invalidReceipt }
        return value
    }

    func v33Operation(token: String, proposal: TXLedgerV33Proposal, dated: TXV69WorkflowContext? = nil) async throws -> TXLedgerV33Receipt? {
        if let dated {
            return try await datedLedgerV69(token: token, proposal: proposal, context: dated, lookup: true)
        }
        guard let operation = UUID(uuidString: proposal.body.operation_id),
              UUID(uuidString: proposal.body.book_id) != nil else { throw TXSettlementAtomicError.scope }
        do {
            let data = try await request("GET", "/api/v1/ledger-v33/operations/" +
                operation.uuidString.lowercased(), token: token,
                query: [URLQueryItem(name: "book_id", value: proposal.body.book_id)])
            let receipt = try decode(TXLedgerV33Receipt.self, from: data)
            guard receipt.matches(proposal) else { throw TXSettlementAtomicError.invalidReceipt }
            return receipt
        } catch let error as CloudAPIError where error.status == 404 { return nil }
    }

    func settlementCapabilities(token: String, bookID: String)
        async throws -> TXSettlementCommitCapabilities {
        guard UUID(uuidString: bookID) != nil else { throw TXSettlementAtomicError.scope }
        let data = try await request("GET", "/api/v1/settlements/capabilities",
                                     token: token, query: [
            URLQueryItem(name: "book_id", value: bookID)])
        return try decode(TXSettlementCommitCapabilities.self, from: data)
    }

    func settlementCommit(token: String, prepared: TXSettlementLocalPreparation, dated: TXV69WorkflowContext? = nil)
        async throws -> TXSettlementCommitReceipt {
        let body = try TXSettlementCommitBody(
            prepared, deviceID: Self.scopedDeviceID(prepared.account))
        let receipt: TXSettlementCommitReceipt
        if let dated {
            guard let value = try await datedWorkflowV69(token: token, kind: .transfer,
                original: TXV69WorkflowProof.encode(body), context: dated, lookup: false,
                receipt: TXSettlementCommitReceipt.self) else { throw TXDatedRulesError.missing }
            receipt = value
        } else {
            let encoded = try JSONEncoder().encode(body)
            let data = try await request("POST", "/api/v1/settlements/commit", token: token, jsonBody: encoded)
            receipt = try decode(TXSettlementCommitReceipt.self, from: data)
        }
        guard receipt.matches(prepared) else { throw TXSettlementAtomicError.invalidReceipt }
        return receipt
    }

    func settlementOperation(token: String, prepared: TXSettlementLocalPreparation, dated: TXV69WorkflowContext? = nil)
        async throws -> TXSettlementCommitReceipt? {
        guard let operation = UUID(uuidString: prepared.id),
              UUID(uuidString: prepared.bookID) != nil else {
            throw TXSettlementAtomicError.scope
        }
        if let dated {
            let body = try TXSettlementCommitBody(prepared, deviceID: Self.scopedDeviceID(prepared.account))
            guard let receipt = try await datedWorkflowV69(token: token, kind: .transfer,
                original: TXV69WorkflowProof.encode(body), context: dated, lookup: true,
                receipt: TXSettlementCommitReceipt.self) else { return nil }
            guard receipt.matches(prepared) else { throw TXSettlementAtomicError.invalidReceipt }
            return receipt
        }
        do {
            let data = try await request("GET",
                "/api/v1/settlements/operations/" + operation.uuidString.lowercased(),
                token: token, query: [
                    URLQueryItem(name: "book_id", value: prepared.bookID)])
            let receipt = try decode(TXSettlementCommitReceipt.self, from: data)
            guard receipt.matches(prepared) else {
                throw TXSettlementAtomicError.invalidReceipt
            }
            return receipt
        } catch let error as CloudAPIError where error.status == 404 {
            return nil
        }
    }

    func account(token: String) async throws -> Account {
        let data = try await request("GET", "/api/v1/auth/me", token: token)
        return try decode(Account.self, from: data)
    }

    func books(token: String) async throws -> [CloudBook] {
        let data = try await request("GET", "/api/v1/books", token: token)
        let list = try decode([CloudBook].self, from: data)
        return list.filter(\.isAvailable)
    }

    func memberManagementCapability(token: String, bookID: String) async throws -> TXMemberManagementCapability {
        guard let id = UUID(uuidString: bookID) else { throw TXSettlementAtomicError.scope }
        let data = try await request("GET", "/api/v1/books/" + id.uuidString.lowercased() + "/members/management-capabilities", token: token)
        return try decode(TXMemberManagementCapability.self, from: data)
    }

    func manageBookMember(token: String, bookID: String, change: TXMemberManagementChange) async throws {
        guard let book = UUID(uuidString: bookID), change.valid else { throw TXSettlementAtomicError.scope }
        let base = "/api/v1/books/" + book.uuidString.lowercased() + "/members"
        switch change {
        case .invite(let username, let permissions):
            let payload = TXMemberManagementPayload(username: username, permission_template: "CUSTOM", permissions: permissions.sorted(), expected_revision: nil)
            _ = try await request("POST", base, token: token, jsonBody: JSONEncoder().encode(payload))
        case .update(let member, let permissions):
            _ = try await request("PATCH", base + "/" + member.id + "/permissions", token: token,
                jsonBody: JSONEncoder().encode(TXMemberManagementPayload(username: nil, permission_template: "CUSTOM", permissions: permissions.sorted(), expected_revision: member.member_revision)))
        case .remove(let member):
            guard let revision = member.member_revision else { throw TXSettlementAtomicError.stale }
            _ = try await request("DELETE", base + "/" + member.id, token: token,
                jsonBody: JSONEncoder().encode(TXMemberRemovalPayload(expected_revision: revision)))
        }
    }

    func bookMembers(token: String, bookID: String) async throws -> [TXBookMember] {
        guard let id = UUID(uuidString: bookID) else { throw TXSettlementAtomicError.scope }
        let data = try await request("GET", "/api/v1/books/" + id.uuidString.lowercased() + "/members", token: token)
        return try decode([TXBookMember].self, from: data)
    }

    func signIn(username: String, password: String) async throws -> (String, Account) {
        let trimmed = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty && !password.isEmpty else {
            throw CloudAPIError(status: 0, message: "请输入账号和密码")
        }
        let scopedID = try Self.scopedDeviceID(trimmed)
        let deviceName = "天鲜账本 iPhone"
        let loginData = try await request(
            "POST", "/api/v1/auth/login", body: [
                "username": trimmed, "password": password,
                "device_id": scopedID, "device_name": deviceName,
                "platform": "ios", "app_version": Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "unknown"
            ])
        let auth: LoginResponse = try decode(LoginResponse.self, from: loginData)
        let me = try await account(token: auth.accessToken)
        // Registration creates only the server-side device entry; it never mutates ledger rows.
        _ = try await request("POST", "/api/v1/devices/register",
                              token: auth.accessToken, body: [
            "device_id": scopedID, "name": deviceName,
            "platform": "ios", "app_version": Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "unknown"
        ])
        return (auth.accessToken, me)
    }

    func pull(token: String, bookID: String, since: Int64) async throws -> SyncPage {
        guard since >= 0 else { throw CloudAPIError(status: 0, message: "同步游标非法") }
        let params = [
            URLQueryItem(name: "book_id", value: bookID),
            URLQueryItem(name: "since", value: String(since)),
            URLQueryItem(name: "limit", value: "200")
        ]
        let data = try await request(
            "GET", "/api/v1/sync/pull", token: token, query: params)
        return try decode(SyncPage.self, from: data)
    }
    private func customerEndpoint(_ bookID: String) throws -> String {
        guard !bookID.isEmpty,
              let safeID = bookID.addingPercentEncoding(withAllowedCharacters: .alphanumerics)
        else { throw CloudAPIError(status: 0, message: "账本 ID 无效") }
        return "/api/v1/books/\(safeID)/customer-analytics"
    }

    func customerCapabilities(token: String, bookID: String) async throws -> CustomerCapabilities {
        let data = try await request("GET", customerEndpoint(bookID) + "/capabilities", token: token)
        let capabilities = try decode(CustomerCapabilities.self, from: data)
        guard capabilities.supported, capabilities.version == 1,
              capabilities.offers("receipt_pull") else {
            throw CloudAPIError(status: 0, message: "服务器不支持客户账单读取；未修改已缓存数据")
        }
        return capabilities
    }

    func customerChanges(token: String, bookID: String, since: Int64,
                         capabilities: CustomerCapabilities) async throws -> CustomerChangePage {
        guard since >= 0 else {
            throw CloudAPIError(status: 0, message: "客户同步游标无效")
        }
        var query = [
            URLQueryItem(name: "cursor", value: String(since)),
            URLQueryItem(name: "limit", value: "200"),
            URLQueryItem(name: "include_assignments", value: "true")
        ]
        for (feature, flag) in [
            ("bill_collector", "include_collectors"),
            ("receipt_analysis_state", "include_analysis"),
            ("analysis_settings", "include_settings"),
            ("bill_source_links", "include_source_links"),
            ("overnight_rollover", "include_overnight")
        ] where capabilities.offers(feature) {
            query.append(URLQueryItem(name: flag, value: "true"))
        }
        let data = try await request("GET", customerEndpoint(bookID) + "/changes",
                                     token: token, query: query)
        return try decode(CustomerChangePage.self, from: data)
    }

    /// Same existing read-only weather overview endpoint as Android.
    /// We never store forecasts in the cloud or send coordinates to third parties.
    func weatherForecast(token: String, bookID: String,
                         latitude: Double, longitude: Double,
                         date: String) async throws -> WeatherForecastResponse {
        guard !bookID.isEmpty, BusinessDates.parse(date) != nil,
              latitude.isFinite && longitude.isFinite,
              (-90...90).contains(latitude), (-180...180).contains(longitude),
              latitude != 0, longitude != 0 else {
            throw CloudAPIError(status: 0, message: "天气位置坐标或日期无效")
        }
        let data = try await request("GET", "/api/v1/weather/overview",
                                     token: token, query: [
            URLQueryItem(name: "book_id", value: bookID),
            URLQueryItem(name: "lat", value: String(latitude)),
            URLQueryItem(name: "lon", value: String(longitude)),
            URLQueryItem(name: "date", value: date),
            URLQueryItem(name: "hours", value: "120")
        ])
        return try decode(WeatherForecastResponse.self, from: data)
    }

}
