import XCTest
@testable import TianXianFruit

final class TXLedgerV33Tests: XCTestCase {
    func testRejectedHistoryArchivePreservesRequestAndNeverArchivesUncertain() throws {
        let account = "test", book = UUID().uuidString
        var body = TXLedgerV33Body(protocol_version: 1, book_id: book, account: account,
            operation_id: UUID().uuidString, device_id: "device-test-01", date: "2026-11-25",
            expected_cursor: 1, lines: nil, allocations: nil)
        body.business_counts_v57 = .init(record_sync_id: "record", expected_row_version: 1,
            new_customer: 1, old_customer: 2)
        var p = TXLedgerV33Proposal(feature: "business_counts_v57", body: body, stockDrafts: [], priceDrafts: [])
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".json")
        defer { try? FileManager.default.removeItem(at: file) }
        p.localDispatchState = "ready"
        XCTAssertThrowsError(try TXRejectedHistoryArchive.append(p, file: file))
        p.localDispatchState = "sending"
        XCTAssertThrowsError(try TXRejectedHistoryArchive.append(p, file: file))
        p.localDispatchState = "rejected"; p.localRejectionReason = "409: original reason"
        XCTAssertTrue(p.canArchiveRejectedHistory)
        try TXRejectedHistoryArchive.append(p, file: file)
        try TXRejectedHistoryArchive.append(p, file: file)
        let rows = try TXRejectedHistoryArchive.load(account, book, file: file)
        XCTAssertEqual(rows.count, 1)
        XCTAssertEqual(rows.first?.proposal.localRejectionReason, p.localRejectionReason)
        XCTAssertFalse(rows[0].acknowledged)
        XCTAssertThrowsError(try TXRejectedHistoryArchive.load("other", book, file: file))
        try TXRejectedHistoryArchive.acknowledge(account, book, file: file)
        XCTAssertTrue(try TXRejectedHistoryArchive.load(account, book, file: file)[0].acknowledged)
        // Replaying an interrupted archive does not overwrite acknowledgement.
        try TXRejectedHistoryArchive.append(p, file: file)
        XCTAssertTrue(try TXRejectedHistoryArchive.load(account, book, file: file)[0].acknowledged)
    }

    func testV65CreationQueueFIFOAndCrashPromotion() throws {
        let book = UUID().uuidString, account = "tester"
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("queue.json")
        func create(_ name: String, cursor: Int64 = 1) -> TXLedgerV33Proposal {
            var body = TXLedgerV33Body(protocol_version: 1, book_id: book, account: account,
                operation_id: UUID().uuidString, device_id: "device-test-01", date: "2026-11-25",
                expected_cursor: cursor, lines: nil, allocations: nil)
            body.basic_edit = TXBasicEdit(table: "fruit", sync_id: UUID().uuidString.lowercased(),
                expected_row_version: 0, name: name, default_unit: "件", enabled: 1)
            var p = TXLedgerV33Proposal(feature: "basic_create", body: body, stockDrafts: [], priceDrafts: [])
            p.localDispatchState = "ready"
            return p
        }
        let first = create("苹果"), second = create("香蕉")
        try TXMasterCreationQueue.append(first, file: file)
        try TXMasterCreationQueue.append(second, file: file)
        XCTAssertThrowsError(try TXMasterCreationQueue.append(first, file: file))
        XCTAssertEqual(try TXMasterCreationQueue.load(account, book, file: file).map { $0.body.operation_id },
                       [first.body.operation_id, second.body.operation_id])
        XCTAssertThrowsError(try TXMasterCreationQueue.load("other", book, file: file))
        XCTAssertThrowsError(try TXMasterCreationQueue.acknowledgePromotion(second, file: file))
        var sending = first; sending.localDispatchState = "sending"
        try TXMasterCreationQueue.acknowledgePromotion(sending, file: file)
        try TXMasterCreationQueue.acknowledgePromotion(sending, file: file)
        XCTAssertEqual(try TXMasterCreationQueue.load(account, book, file: file).map { $0.body.operation_id },
                       [second.body.operation_id])
        try TXMasterCreationQueue.cancelWaiting(second, file: file)
        XCTAssertThrowsError(try TXMasterCreationQueue.cancelWaiting(second, file: file))
        XCTAssertTrue(try TXMasterCreationQueue.load(account, book, file: file).isEmpty)
    }

    func testV65PendingMasterLookupIsScopedAndNeverResurrectsTombstones() throws {
        let book = UUID().uuidString
        let id = UUID().uuidString.lowercased()
        var body = TXLedgerV33Body(protocol_version: 1, book_id: book,
            account: "tester", operation_id: UUID().uuidString, device_id: "device-test-01",
            date: "2026-11-25", expected_cursor: 4, lines: nil, allocations: nil)
        body.basic_edit = TXBasicEdit(table: "fruit", sync_id: id, expected_row_version: 0,
            name: "苹果", default_unit: "件", enabled: 1)
        var p = TXLedgerV33Proposal(feature: "basic_create", body: body, stockDrafts: [], priceDrafts: [])
        var snapshot = ReadOnlySnapshot()
        p.localDispatchState = "ready"
        XCTAssertEqual(p.pendingCreationLookup(table: "fruit", snapshot: snapshot, account: "tester", book: book),
            TestLookup(id: id, name: "苹果", localID: ""))
        XCTAssertTrue(snapshot.records.isEmpty)
        XCTAssertNil(p.pendingCreationLookup(table: "fruit", snapshot: snapshot, account: "other", book: book))
        XCTAssertNil(p.pendingCreationLookup(table: "fruit", snapshot: snapshot, account: "tester", book: "other"))
        XCTAssertNil(p.pendingCreationLookup(table: "store", snapshot: snapshot, account: "tester", book: book))
        p.localDispatchState = "rejected"
        XCTAssertNil(p.pendingCreationLookup(table: "fruit", snapshot: snapshot, account: "tester", book: book))
        p.localDispatchState = "sending"
        snapshot.apply([SyncEvent(tableName: "fruit", syncId: id, rowVersion: 1, operation: "DELETE", payload: [:])])
        XCTAssertNil(p.pendingCreationLookup(table: "fruit", snapshot: snapshot, account: "tester", book: book))
    }

    func testV65StoreStatusOnlyWhenExplicitlyChanged() {
        XCTAssertNil(TXBasicEdit.changedStoreStatus(original: 1, enabled: true, allowed: true))
        XCTAssertNil(TXBasicEdit.changedStoreStatus(original: 0, enabled: false, allowed: true))
        XCTAssertEqual(TXBasicEdit.changedStoreStatus(original: 1, enabled: false, allowed: true), 0)
        XCTAssertEqual(TXBasicEdit.changedStoreStatus(original: 0, enabled: true, allowed: true), 1)
        XCTAssertNil(TXBasicEdit.changedStoreStatus(original: nil, enabled: true, allowed: true))
        XCTAssertNil(TXBasicEdit.changedStoreStatus(original: 1, enabled: false, allowed: false))
    }

    func testV65LocalMasterQueueExcludesFinancialLifecycle() throws {
        var body = TXLedgerV33Body(protocol_version: 1, book_id: UUID().uuidString,
            account: "tester", operation_id: UUID().uuidString, device_id: "device-test-01",
            date: "2026-11-25", expected_cursor: 4, lines: nil, allocations: nil)
        body.basic_edit = TXBasicEdit(table: "fruit", sync_id: UUID().uuidString,
            expected_row_version: 0, name: "苹果", default_unit: "件", enabled: 1)
        var p = TXLedgerV33Proposal(feature: "basic_create", body: body, stockDrafts: [], priceDrafts: [])
        XCTAssertTrue(p.localHistoryEligible)
        p.localDispatchState = "ready"
        XCTAssertTrue(p.matchesFeature)
        let decoded = try JSONDecoder().decode(TXLedgerV33Proposal.self, from: JSONEncoder().encode(p))
        XCTAssertTrue(decoded.matchesFeature)
        XCTAssertEqual(decoded.body.basic_edit, body.basic_edit)
        body.basic_edit = TXBasicEdit(table: "partner", sync_id: "partner", expected_row_version: 1, name: "姓名")
        XCTAssertFalse(TXLedgerV33Proposal(feature: "basic_partner", body: body, stockDrafts: [], priceDrafts: []).localHistoryEligible)
        body.basic_edit = TXBasicEdit(table: "store", sync_id: "store", expected_row_version: 1,
            name: "位置", enabled: 0, address: "", latitude: "", longitude: "",
            default_start_time: "16:00", default_end_time: "23:59")
        XCTAssertFalse(TXLedgerV33Proposal(feature: "basic", body: body, stockDrafts: [], priceDrafts: []).localHistoryEligible)
        body.basic_edit = nil
        let partnerID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        body.partner_create = TXManagementPartnerCreate(sync_id: partnerID.uppercased(), name: "新合伙人")
        XCTAssertFalse(TXLedgerV33Proposal(feature: "partner_create", body: body, stockDrafts: [], priceDrafts: []).localHistoryEligible)
        body.partner_create = TXManagementPartnerCreate(sync_id: partnerID, name: "新合伙人")
        XCTAssertTrue(TXLedgerV33Proposal(feature: "partner_create", body: body, stockDrafts: [], priceDrafts: []).localHistoryEligible)
    }

    func testV65LinkedManualEditQueuesExactSourcesOnly() throws {
        let partner = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        let store = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        let source = TXBusinessLinkedDeleteTarget(record_sync_id: "sale", expected_row_version: 5,
            store_sync_id: store, expected_customer_cursor: 9,
            sources: [.init(partner_sync_id: partner, natural_revision: 3, previous_revision: 2, following_revision: 4)])
        let natural = TXBusinessV2Natural(partnerSyncID: partner, wechat: "120", alipay: "0", cash: "0",
            deductWechat: true, deductAlipay: true, deductCash: true, previousRevision: 2,
            followingRevision: 4, following: nil)
        var body = TXLedgerV33Body(protocol_version: 1, book_id: UUID().uuidString,
            account: "tester", operation_id: UUID().uuidString, device_id: "device-test-01",
            date: "2026-11-25", expected_cursor: 4, lines: nil, allocations: nil)
        body.business_linked_edit_v61 = .init(source: source, natural: [natural],
            collectors: [.init(partner_sync_id: partner, wechat: "130", alipay: "0", cash: "0")])
        var proposal = TXLedgerV33Proposal(feature: "business_linked_edit_v61", body: body,
            stockDrafts: [], priceDrafts: [])
        XCTAssertTrue(proposal.localHistoryEligible)
        proposal.localDispatchState = "ready"
        XCTAssertTrue(proposal.matchesFeature)
        let decoded = try JSONDecoder().decode(TXLedgerV33Proposal.self, from: JSONEncoder().encode(proposal))
        XCTAssertTrue(try TXLedgerV33Store.sameRequest(proposal, decoded))
        XCTAssertEqual(decoded.body.business_linked_edit_v61?.source, source)
        XCTAssertEqual(decoded.body.business_linked_edit_v61?.natural, [natural])
        XCTAssertFalse(TXLedgerV33Proposal(feature: "business_linked_delete_v62", body: body,
            stockDrafts: [], priceDrafts: []).localHistoryEligible)
        XCTAssertFalse(TXLedgerV33Proposal(feature: "business_linked_reentry_v62", body: body,
            stockDrafts: [], priceDrafts: []).localHistoryEligible)
    }

    func testLocalHistoryDispatchRejectsFinanceAndInventoryAndPreservesRequest() throws {
        var body = TXLedgerV33Body(protocol_version: 1, book_id: UUID().uuidString,
            account: "tester", operation_id: UUID().uuidString, device_id: "device-test-01",
            date: "2026-11-25", expected_cursor: 4, lines: nil, allocations: nil)
        body.business_counts_v57 = .init(record_sync_id: "record", expected_row_version: 1,
            new_customer: 2, old_customer: 3)
        var history = TXLedgerV33Proposal(feature: "business_counts_v57", body: body,
            stockDrafts: [], priceDrafts: [])
        XCTAssertTrue(history.localHistoryEligible)
        XCTAssertTrue(history.matchesFeature)
        history.localDispatchState = "ready"
        XCTAssertTrue(history.matchesFeature)
        var sending = history
        sending.localDispatchState = "sending"
        XCTAssertTrue(try TXLedgerV33Store.sameRequest(history, sending))
        let encoded = try JSONEncoder().encode(sending)
        let decoded = try JSONDecoder().decode(TXLedgerV33Proposal.self, from: encoded)
        XCTAssertEqual(decoded.localDispatchState, "sending")
        XCTAssertTrue(try TXLedgerV33Store.sameRequest(history, decoded))
        sending.localDispatchState = "invalid"
        XCTAssertFalse(sending.localDispatchValid)
        for feature in ["daily", "profit", "inventory", "business_linked_edit_v61", "purchase_pending_v63"] {
            var p = TXLedgerV33Proposal(feature: feature, body: body, stockDrafts: [], priceDrafts: [])
            p.localDispatchState = "ready"
            XCTAssertFalse(p.localDispatchValid)
        }
    }

    func testCapabilitiesFailClosed() throws {
        let json = """
        {"version":1,"scope":"iOS_TEST_","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":true,"daily_generate":false}
        """
        let c = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(json.utf8))
        XCTAssertTrue(c.allows("inventory"))
        XCTAssertFalse(c.allows("daily"))
        XCTAssertFalse(c.allows("formal"))
    }
    func testInventoryQuantityTextKeepsZeroAndDecimalDigits() {
        XCTAssertEqual(TXLedgerV33AutosavePolicy.quantityText(0), "0")
        XCTAssertEqual(TXLedgerV33AutosavePolicy.quantityText(10), "10")
        XCTAssertEqual(TXLedgerV33AutosavePolicy.quantityText(1.25), "1.25")
        XCTAssertEqual(TXLedgerV33AutosavePolicy.quantityText(0.005), "0.005")
    }

    func testAutosaveRequiresExplicitServerGateAndInventoryPermission() throws {
        for (inventory, auto, expected) in [(true, false, false), (false, true, false), (true, true, true)] {
            let json = """
            {"version":1,"scope":"iOS_TEST_","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":\(inventory),"inventory_autosave":\(auto),"daily_generate":false}
            """
            let c = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(json.utf8))
            XCTAssertEqual(c.allows("inventory_auto"), expected)
        }
        let legacy = """
        {"version":1,"scope":"iOS_TEST_","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":true,"daily_generate":false}
        """
        let c = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(legacy.utf8))
        XCTAssertFalse(c.allows("inventory_auto"))
    }

    func testAutosaveDoesNotUploadRestoredDraftsOrChangedScope() {
        func maySend(fresh: Bool = true, scope: String = "test|book|day",
                     revision: String = "r1", busy: Bool = false, pending: Bool = false) -> Bool {
            TXLedgerV33AutosavePolicy.canSubmit(enabled: true, fresh: fresh,
                originalScope: "test|book|day", currentScope: scope,
                originalRevision: "r1", currentRevision: revision,
                editable: true, busy: busy, pending: pending)
        }
        XCTAssertTrue(maySend())
        XCTAssertFalse(maySend(fresh: false))
        XCTAssertFalse(maySend(scope: "test|other|day"))
        XCTAssertFalse(maySend(revision: "r2"))
        XCTAssertFalse(maySend(busy: true))
        XCTAssertFalse(maySend(pending: true))
    }

    func testReceiptRequiresExactScopeAndReadback() throws {
        let body = TXLedgerV33Body(protocol_version: 1,
            book_id: "11111111-2222-4333-8444-555555555555", account: "tester",
            operation_id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            device_id: "device-test-01", date: "2026-11-25", expected_cursor: 4,
            lines: [.init(kind: "stock", fruit_sync_id: "fruit", fruit_row_version: 1,
                unit: "件", expected_sync_id: "stock", expected_row_version: 2,
                amount: "2", loss: "0.5")], allocations: nil)
        let p = TXLedgerV33Proposal(feature: "inventory", body: body, stockDrafts: [], priceDrafts: [])
        let receipt = TXLedgerV33Receipt(status: "committed", feature: "inventory",
            book_id: body.book_id, operation_id: body.operation_id, date: body.date,
            sync_cursor: 5, changes: [.init(table_name: "inventory_snapshot", sync_id: "stock",
                row_version: 3, operation: "UPSERT")], request_hash: String(repeating: "a", count: 64))
        XCTAssertTrue(receipt.matches(p))
        XCTAssertFalse(receipt.readback(p, snapshot: ReadOnlySnapshot(), cursor: 5))
        var snap = ReadOnlySnapshot()
        snap.apply([SyncEvent(tableName: "fruit", syncId: "fruit", rowVersion: 1, operation: "UPSERT",
            payload: ["id": .number(1)]),
            SyncEvent(tableName: "inventory_snapshot", syncId: "stock", rowVersion: 3, operation: "UPSERT",
                payload: ["date": .string(body.date), "fruit_id": .number(1), "unit": .string("件"),
                    "remaining_quantity": .number(2), "loss_quantity": .number(0.5)])])
        XCTAssertTrue(receipt.readback(p, snapshot: snap, cursor: 5))
        XCTAssertFalse(receipt.readback(p, snapshot: snap, cursor: 4))
        snap.apply([SyncEvent(tableName: "inventory_snapshot", syncId: "stock", rowVersion: 4,
            operation: "UPSERT", payload: ["remaining_quantity": .number(9)])])
        XCTAssertFalse(receipt.readback(p, snapshot: snap, cursor: 6))
    }
}
