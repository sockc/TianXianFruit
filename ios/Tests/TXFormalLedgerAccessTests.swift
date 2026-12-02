import XCTest
@testable import TianXianFruit

final class TXFormalLedgerAccessTests: XCTestCase {
    private let formal = CloudBook(id: "11111111-2222-4333-8444-555555555555",
        name: "正式账本", role: "EDITOR", deleted: false, purged: false)
    private let test = CloudBook(id: "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
        name: "iOS_TEST_账本", role: "OWNER", deleted: false, purged: false)
    private let account = Account(username: "tester", displayName: "测试", systemRole: "USER")
    func testV62FormalLinkedLifecycleRequiresSeparateOwnerFlags() throws {
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        var raw: [String: Any] = ["version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false]
        for feature in ["business_linked_delete_v62", "business_linked_reentry_v62"] {
            let field = "formal_" + feature
            let old = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
            XCTAssertFalse(old.allows(feature, book: owner))
            raw[field] = true
            let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
            XCTAssertTrue(cap.allows(feature, book: owner))
            XCTAssertFalse(cap.allows(feature, book: formal))
            XCTAssertFalse(cap.allows(feature, book: test))
            XCTAssertFalse(cap.allows(feature, book: nil))
            raw["scope"] = "iOS_TEST_"
            let wrongScope = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
            XCTAssertFalse(wrongScope.allows(feature, book: test))
            raw["scope"] = "formal"
            raw.removeValue(forKey: field)
        }
    }
    func testV62FormalPurchaseItemsRequiresSeparateCapability() throws {
        var raw: [String: Any] = ["version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"purchase_items":true,"purchase_inventory_items":true]
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
        let old = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertFalse(old.allows("purchase_items_v62", book: owner))
        raw["formal_purchase_items_v62"] = true
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertTrue(cap.allows("purchase_items_v62", book: owner))
        XCTAssertTrue(cap.allows("purchase_items_v62", book: formal))
        XCTAssertFalse(cap.allows("purchase_items_v62", book: viewer))
        XCTAssertFalse(cap.allows("purchase_items_v62", book: test))
        XCTAssertFalse(cap.allows("purchase_items_v62", book: nil))
        XCTAssertFalse(cap.allows("purchase_items", book: owner))
        XCTAssertFalse(cap.allows("purchase_inventory_items", book: owner))
    }
    func testV62HistoryRulesOnlyOwnerAndExplicitFlag() throws {
        var raw: [String: Any] = ["version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"profit_rules":true]
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        let old = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertFalse(old.allows("profit_rules_history_v62", book: owner))
        XCTAssertFalse(old.allows("profit_rules", book: owner))
        raw["formal_profit_rules_history_v62"] = true
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertTrue(cap.allows("profit_rules_history_v62", book: owner))
        XCTAssertTrue(cap.allows("profit_rules", book: owner))
        XCTAssertFalse(cap.allows("profit_rules_history_v62", book: formal))
        XCTAssertFalse(cap.allows("profit_rules", book: formal))
        XCTAssertFalse(cap.allows("profit_rules_history_v62", book: test))
        XCTAssertFalse(cap.allows("profit_rules_history_v62", book: nil))
        XCTAssertFalse(cap.allows("rule_set", book: owner))
        XCTAssertFalse(cap.allows("basic_delete", book: owner))
    }
    func testV62MasterLifecycleCapabilitiesAreSeparate() throws {
        var raw: [String: Any] = ["version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"basic":true,"formal_basic_v62":true]
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        let old = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertFalse(old.allows("basic_delete_unused_v62", book: owner))
        XCTAssertFalse(old.allows("store_status_v62", book: owner))
        raw["formal_basic_delete_unused_v62"] = true; raw["formal_store_status_v62"] = true
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: JSONSerialization.data(withJSONObject: raw))
        XCTAssertTrue(cap.allows("basic_delete_unused_v62", book: owner))
        XCTAssertFalse(cap.allows("basic_delete_unused_v62", book: formal))
        XCTAssertFalse(cap.allows("basic_delete", book: owner))
        XCTAssertFalse(cap.allows("basic_partner", book: owner))
        XCTAssertTrue(cap.allows("store_status_v62", book: owner))
        XCTAssertTrue(cap.allows("store_status_v62", book: formal))
        XCTAssertFalse(cap.allows("store_status_v62", book: test))
        XCTAssertFalse(cap.allows("basic_delete_unused_v62", book: nil))
    }
    func testScopeMustMatchSelectedBook() {
        XCTAssertTrue(TXFormalLedgerAccess.scopeMatches("formal", book: formal))
        XCTAssertFalse(TXFormalLedgerAccess.scopeMatches("iOS_TEST_", book: formal))
        XCTAssertTrue(TXFormalLedgerAccess.scopeMatches("iOS_TEST_", book: test))
        XCTAssertFalse(TXFormalLedgerAccess.scopeMatches("formal", book: test))
        XCTAssertFalse(TXFormalLedgerAccess.scopeMatches("formal", book: nil))
        XCTAssertFalse(TXFormalLedgerAccess.scopeMatches("none", book: formal))
    }
    func testLocalCandidateDoesNotGrantCloudWrites() throws {
        XCTAssertTrue(TXFormalLedgerAccess.localCandidate(formal, account: account, offline: false))
        XCTAssertFalse(TXFormalLedgerAccess.localCandidate(formal, account: account, offline: true))
        let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
        XCTAssertFalse(TXFormalLedgerAccess.localCandidate(viewer, account: account, offline: false))
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":true,"inventory_autosave":false,"daily_generate":false,"profit_save":false,"cutoff":false,"authoritative_balance":false}
        """
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        XCTAssertTrue(cap.allows("inventory", book: formal))
        XCTAssertFalse(cap.allows("inventory", book: test))
        XCTAssertFalse(cap.allows("inventory", book: nil))
        XCTAssertFalse(cap.allows("inventory_auto", book: formal))
        XCTAssertFalse(cap.allows("daily", book: formal))
    }
    func testExperimentalHistoryAndManagementNeverGrantedByFormalCapability() throws {
        let features = ["basic_delete","profit_rules","partner_create","rule_set",
                        "purchase_history","purchase_plan_delete","purchase_plan_edit","purchase_items","purchase_inventory_items",
                        "business_history","business_restore","business_linked_delete","business_linked_reentry","business_metadata"]
        var raw: [String: Any] = ["version":1,"scope":"formal","atomic":true,
            "idempotency":true,"operation_lookup":true,"inventory":true,"daily_generate":false]
        for feature in features { raw[feature] = true }
        let formalCaps = try JSONDecoder().decode(TXLedgerV33Capabilities.self,
            from: JSONSerialization.data(withJSONObject: raw))
        for role in ["OWNER","EDITOR","VIEWER","SUPERADMIN"] {
            let book = CloudBook(id: formal.id, name: formal.name, role: role, deleted: false, purged: false)
            for feature in features { XCTAssertFalse(formalCaps.allows(feature, book: book), feature + "/" + role) }
        }
        raw["scope"] = "iOS_TEST_"
        let testCaps = try JSONDecoder().decode(TXLedgerV33Capabilities.self,
            from: JSONSerialization.data(withJSONObject: raw))
        for feature in features {
            XCTAssertTrue(testCaps.allows(feature, book: test), feature)
            XCTAssertFalse(testCaps.allows(feature, book: nil), feature)
            XCTAssertFalse(testCaps.allows(feature, book: formal), feature)
        }
        for role in ["EDITOR","VIEWER","SUPERADMIN"] {
            let book = CloudBook(id: test.id, name: test.name, role: role, deleted: false, purged: false)
            for feature in features { XCTAssertFalse(testCaps.allows(feature, book: book), feature + "/" + role) }
        }
        for feature in features { raw.removeValue(forKey: feature) }
        let missingCaps = try JSONDecoder().decode(TXLedgerV33Capabilities.self,
            from: JSONSerialization.data(withJSONObject: raw))
        for feature in features { XCTAssertFalse(missingCaps.allows(feature, book: test), feature) }
    }
    func testV56FormalRuleCapabilityIsIndependentAndOwnerOnly() throws {
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"formal_profit_rules_v56":true,"profit_rules":false,"basic_delete":true,"rule_set":true,"partner_create":true}
        """
        let caps = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        XCTAssertTrue(caps.allows("profit_rules", book: owner))
        XCTAssertFalse(caps.allows("profit_rules", book: formal))
        XCTAssertFalse(caps.allows("profit_rules", book: test))
        XCTAssertFalse(caps.allows("profit_rules", book: nil))
        for role in ["VIEWER", "SUPERADMIN"] {
            XCTAssertFalse(caps.allows("profit_rules", book: CloudBook(id: owner.id, name: owner.name, role: role, deleted: false, purged: false)))
        }
        for feature in ["basic_delete", "rule_set", "partner_create"] { XCTAssertFalse(caps.allows(feature, book: owner)) }
        let disabled = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_profit_rules_v56\":true", with: "\"formal_profit_rules_v56\":false").utf8))
        XCTAssertFalse(disabled.allows("profit_rules", book: owner))
    }
    func testV62FormalOperationsRequireExplicitRoleAndActionFlags() throws {
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"formal_operations_v62":true,"business_counts_v57":true,"business_details_v58":true,"business_unified_v59":true,"business_linked_edit_v61":true,"purchase_history":true,"formal_purchase_history_v62":true,"formal_purchase_delete_v62":false}
        """
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        for feature in ["business_counts_v57","business_details_v58","business_unified_v59","business_linked_edit_v61","purchase_history"] {
            XCTAssertTrue(cap.allows(feature, book: formal))
            XCTAssertFalse(cap.allows(feature, book: test))
            XCTAssertFalse(cap.allows(feature, book: nil))
            let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
            XCTAssertFalse(cap.allows(feature, book: viewer))
        }
        XCTAssertFalse(cap.allows("purchase_history_delete", book: formal))
        let deletion = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_purchase_delete_v62\":false", with: "\"formal_purchase_delete_v62\":true").utf8))
        XCTAssertTrue(deletion.allows("purchase_history_delete", book: formal))
        let old = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_operations_v62\":true", with: "\"formal_operations_v62\":false").utf8))
        XCTAssertFalse(old.allows("business_counts_v57", book: formal))
        for feature in ["business_history","purchase_plan_delete","basic_delete","profit_rules"] {
            XCTAssertFalse(cap.allows(feature, book: formal))
        }
    }
    func testV62PlannedPurchaseRequiresIndependentExplicitFlags() throws {
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"purchase_plan_edit":true,"purchase_plan_delete":true,"formal_purchase_plan_edit_v62":true,"formal_purchase_plan_delete_v62":false}
        """
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        XCTAssertTrue(cap.allows("purchase_plan_edit", book: formal))
        XCTAssertFalse(cap.allows("purchase_plan_delete", book: formal))
        XCTAssertFalse(cap.allows("purchase_plan_edit", book: test))
        XCTAssertFalse(cap.allows("purchase_plan_edit", book: nil))
        let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
        XCTAssertFalse(cap.allows("purchase_plan_edit", book: viewer))
        let both = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_purchase_plan_delete_v62\":false", with: "\"formal_purchase_plan_delete_v62\":true").utf8))
        XCTAssertTrue(both.allows("purchase_plan_delete", book: formal))
        let legacy = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_purchase_plan_edit_v62\":true", with: "\"formal_purchase_plan_edit_v62\":false").utf8))
        XCTAssertFalse(legacy.allows("purchase_plan_edit", book: formal))
    }
    func testV62FormalMasterEditsKeepIdentityCreationClosed() throws {
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"basic":true,"basic_create":true,"basic_partner":true,"basic_delete":true,"partner_create":true,"rule_set":true,"formal_basic_v62":true,"formal_basic_partner_v62":true,"formal_basic_delete_v62":true,"formal_profit_rules_v62":true}
        """
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        XCTAssertTrue(cap.allows("basic", book: formal))
        XCTAssertTrue(cap.allows("basic", book: owner))
        for feature in ["basic_partner","basic_delete","profit_rules"] {
            XCTAssertTrue(cap.allows(feature, book: owner))
            XCTAssertFalse(cap.allows(feature, book: formal))
            XCTAssertFalse(cap.allows(feature, book: test))
            XCTAssertFalse(cap.allows(feature, book: nil))
        }
        for feature in ["basic_create","partner_create","rule_set"] {
            XCTAssertFalse(cap.allows(feature, book: owner))
        }
        let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
        XCTAssertFalse(cap.allows("basic", book: viewer))
        XCTAssertFalse(cap.allows("basic_delete", book: viewer))
    }
    func testV62FormalCreationNeedsIndependentReadinessFlags() throws {
        let raw = """
        {"version":1,"scope":"formal","atomic":true,"idempotency":true,"operation_lookup":true,"inventory":false,"daily_generate":false,"basic_create":false,"partner_create":false,"formal_basic_create_v62":true,"formal_partner_create_v62":true}
        """
        let cap = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.utf8))
        let owner = CloudBook(id: formal.id, name: formal.name, role: "OWNER", deleted: false, purged: false)
        XCTAssertTrue(cap.allows("basic_create", book: formal))
        XCTAssertTrue(cap.allows("basic_create", book: owner))
        XCTAssertTrue(cap.allows("partner_create", book: owner))
        XCTAssertFalse(cap.allows("partner_create", book: formal))
        XCTAssertFalse(cap.allows("rule_set", book: owner))
        XCTAssertFalse(cap.allows("basic_create", book: nil))
        XCTAssertFalse(cap.allows("basic_create", book: test))
        let viewer = CloudBook(id: formal.id, name: formal.name, role: "VIEWER", deleted: false, purged: false)
        XCTAssertFalse(cap.allows("basic_create", book: viewer))
        let closed = try JSONDecoder().decode(TXLedgerV33Capabilities.self, from: Data(raw.replacingOccurrences(of: "\"formal_basic_create_v62\":true", with: "\"formal_basic_create_v62\":false").utf8))
        XCTAssertFalse(closed.allows("basic_create", book: owner))
    }
    func testV63PartnerExitKeepsRulePrecisionCompatible() {
        for (number, text) in [(0.0, "0.000"), (33.333, "33.333"), (100.0, "100.000")] {
            XCTAssertEqual(TXPartnerExitSourceV63.percentText(number), text)
            let row = TXManagementRuleChange(sync_id: "rule", expected_row_version: 1,
                partner_sync_id: "partner", percent: text, center: false, remove: true)
            XCTAssertNotNil(row.value)
        }
        for number in [33.3333, -1.0, 100.001, Double.nan, Double.infinity] {
            XCTAssertNil(TXPartnerExitSourceV63.percentText(number))
        }
        let rows = [
            TXManagementRuleChange(sync_id: "exit", expected_row_version: 1, partner_sync_id: "p1",
                percent: "33.333", center: false, remove: true),
            TXManagementRuleChange(sync_id: "keep", expected_row_version: 1, partner_sync_id: "p2",
                percent: "100.000", center: true, remove: false)
        ]
        XCTAssertTrue(TXManagementRuleChange.valid(rows))
    }

    func testFormalTransferRequiresMatchingExplicitCapability() throws {
        let raw = """
        {"version":1,"scope":"formal","feature":"settlement_transfer_atomic_v1","enabled":true,"atomic":true,"idempotency":true,"operation_lookup":true,"actions":["PARTIAL","FULL","RESET"]}
        """
        let cap = try JSONDecoder().decode(TXSettlementCommitCapabilities.self, from: Data(raw.utf8))
        XCTAssertTrue(cap.allows(book: formal))
        XCTAssertFalse(cap.allows(book: test))
        XCTAssertFalse(cap.allows(book: nil))
    }
}
